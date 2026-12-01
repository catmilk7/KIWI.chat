package com.vgu.client.model.service;

import com.vgu.client.model.data.AttachmentContent;
import com.vgu.client.model.data.ConversationItem;
import com.vgu.client.model.data.DirectConversationItem;
import com.vgu.client.model.data.FileAttachment;
import com.vgu.client.model.data.GroupConversationItem;
import com.vgu.client.model.data.Message;
import com.vgu.client.model.data.MessageContent;
import com.vgu.client.model.data.TextContent;
import com.vgu.client.FakeKiwiServer;
import com.vgu.client.enums.DeliveryStatus;
import com.vgu.client.enums.MessageType;
import com.vgu.client.model.crypto.AESCryptoService;
import com.vgu.client.model.crypto.RsaPssSignatureService;
import com.vgu.client.model.network.ApiClient;
import com.vgu.client.model.network.ApiException;
import com.vgu.client.model.network.Dto;
import com.vgu.client.model.network.RealtimeClient;
import com.vgu.client.model.network.ServerEvent;
import com.vgu.client.model.network.ServerApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Two real client stacks (separate keystores and databases) talking through the fake server. */
class MessagingTest {

    @TempDir Path dir;
    FakeKiwiServer server;
    Session alice;
    Session bob;
    long group;

    private Session account(String name) throws Exception {
        AuthService auth = new AuthService(dir, new AESCryptoService(), new RsaPssSignatureService(),
                new ServerApi(new ApiClient(server.url())));
        auth.register(name, "password1".toCharArray());
        return auth.login(name, "password1".toCharArray());
    }

    @BeforeEach
    void setUp() throws Exception {
        server = new FakeKiwiServer();
        alice = account("alice");
        bob = account("bobby");
        group = alice.groups().createGroup("Team");
        bob.groups().join(alice.groups().mintInvite(group).getCode());
    }

    @AfterEach
    void tearDown() {
        alice.close();
        bob.close();
        server.close();
    }

    private Message say(Session who, String text) throws Exception {
        Message message = who.messages().insertOutgoing(group, MessageType.TEXT, text);
        who.messaging().transmit(message);
        return message;
    }

    @Test
    void aMessageTravelsEncryptedFromOneAccountToTheOther() throws Exception {
        say(alice, "hello team, the secret is 42");

        assertFalse(server.allStoredCiphertext().contains("hello"));
        bob.messaging().syncAll();

        List<Message> seen = bob.messages().list(group);
        assertEquals(1, seen.size());
        assertEquals("hello team, the secret is 42", seen.get(0).getContent());
        assertEquals("alice", seen.get(0).getSenderUsername()); // learned from the signed key package
        assertEquals("Team", bob.conversations().list("").get(0).title()); // so was the group name
        assertEquals(1, bob.conversations().list("").get(0).unreadCount());
    }

    @Test
    void theOtherAccountCanAnswerAndTheSenderMarksItsOwnMessageSent() throws Exception {
        Message sent = say(alice, "ping");
        assertEquals(DeliveryStatus.SENT, alice.messages().list(group).get(0).getStatus());
        assertNotNull(alice.messages().list(group).get(0).getServerMsgId());

        bob.messaging().syncAll();
        say(bob, "pong");
        alice.messaging().syncAll();

        List<Message> inAlicesDb = alice.messages().list(group);
        assertEquals(2, inAlicesDb.size());
        assertEquals("pong", inAlicesDb.get(1).getContent());
        assertEquals("bobby", inAlicesDb.get(1).getSenderUsername());
        assertEquals(sent.getClientMsgId(), inAlicesDb.get(0).getClientMsgId()); // own message not duplicated by the echo
    }

    @Test
    void theSenderKeyIsHandedOutOncePerEpochNotPerMessage() throws Exception {
        say(alice, "one");
        say(alice, "two");
        say(alice, "three");
        assertEquals(1, server.countMessages("SENDER_KEY"));

        // a new member bumps the epoch: the next message needs a fresh key, sent to everyone
        Session carol = account("carol");
        carol.groups().join(alice.groups().mintInvite(group).getCode());
        say(alice, "four");
        assertEquals(1 + 2, server.countMessages("SENDER_KEY"));

        carol.messaging().syncAll();
        // the server hides messages from before she joined, and she holds only the new key
        assertEquals(List.of("four"), carol.messages().list(group).stream().map(m -> m.getContent()).toList());
        carol.close();
    }

    @Test
    void aTamperedMessageIsShownAsUnreadableNotAsGarbage() throws Exception {
        say(alice, "do not touch");
        server.corruptLast("TEXT");
        bob.messaging().syncAll();

        assertEquals(MessagingService.UNREADABLE, bob.messages().list(group).get(0).getContent());
    }

    @Test
    void aSenderIsNeverNamelessEvenWhenTheMessageCannotBeRead() throws Exception {
        say(alice, "unreadable for bobby");
        server.corruptLast("SENDER_KEY");
        bob.messaging().syncAll();

        Message shown = bob.messages().list(group).get(0);
        assertEquals(MessagingService.UNREADABLE, shown.getContent());
        assertNotNull(shown.getSenderUsername()); // shown as "@user#id", never "Unknown"
    }

    @Test
    void aMemberWhoLeavesLosesTheGroupLocallyAndTheOthersSeeTheNewRoster() throws Exception {
        say(alice, "welcome");
        bob.messaging().syncAll();
        assertEquals(1, bob.conversations().list("").size());

        bob.groups().leave(group);

        assertTrue(bob.conversations().list("").isEmpty());
        assertTrue(bob.messages().list(group).isEmpty()); // its messages went with it
        alice.groups().refreshConversations();
        assertTrue(alice.contacts().listMembers(group, alice.userId()).isEmpty()); // bobby is gone from her roster
    }

    @Test
    void anOwnerCannotLeaveWhileOthersRemainButCanDeleteTheGroup() throws Exception {
        ApiException refused = assertThrows(ApiException.class, () -> alice.groups().leave(group));
        assertEquals(403, refused.status());
        assertEquals(1, alice.conversations().list("").size()); // a refused leave changes nothing locally

        alice.groups().delete(group);
        assertTrue(alice.conversations().list("").isEmpty());
        bob.messaging().syncAll(); // reconciles: the group no longer exists for him either
        assertTrue(bob.conversations().list("").isEmpty());
    }

    @Test
    void aKickedMemberLosesTheGroupWhenTheyNextSyncAndTheInviteStopsWorking() throws Exception {
        String code = alice.groups().mintInvite(group).getCode();
        alice.groups().kick(group, bob.userId());

        assertTrue(alice.contacts().listMembers(group, alice.userId()).isEmpty());
        assertNull(alice.conversations().activeInvite(group)); // the server revoked the code, so did we

        bob.messaging().syncAll(); // he was offline when it happened
        assertTrue(bob.conversations().list("").isEmpty());
        assertEquals(404, assertThrows(ApiException.class, () -> bob.groups().join(code)).status());
    }

    @Test
    void sendingToAGroupWeWereKickedFromRemovesItLocally() throws Exception {
        alice.groups().kick(group, bob.userId());
        assertEquals(1, bob.conversations().list("").size()); // bob has not noticed yet

        Message late = bob.messages().insertOutgoing(group, MessageType.TEXT, "anyone there?");
        assertEquals(403, assertThrows(ApiException.class, () -> bob.messaging().transmit(late)).status());

        assertTrue(bob.conversations().list("").isEmpty()); // the server's refusal is proof enough
        assertTrue(bob.messages().list(group).isEmpty());
    }

    @Test
    void syncResumesFromTheCursorAndNeverDuplicates() throws Exception {
        say(alice, "first");
        bob.messaging().syncAll();
        say(alice, "second");
        bob.messaging().syncAll();
        bob.messaging().syncAll();

        assertEquals(List.of("first", "second"), bob.messages().list(group).stream().map(m -> m.getContent()).toList());
    }

    @Test
    void anOfflineSendStaysQueuedAndIsRetriedLater() throws Exception {
        Message queued = alice.messages().insertOutgoing(group, MessageType.TEXT, "sent while offline");
        server.close();
        ApiException e = assertThrows(ApiException.class, () -> alice.messaging().transmit(queued));
        assertTrue(e.isNetworkError());
        assertEquals(DeliveryStatus.SENDING, alice.messages().list(group).get(0).getStatus());
        assertEquals(1, alice.messages().pendingOutgoing().size());
    }

    /** Gives the account an avatar, shares it, and waits until the new key packages are on the server. */
    private byte[] shareAvatar(Session who, byte[] picture) throws Exception {
        byte[] avatar = AvatarImage.shrink(picture);
        long before = server.countMessages("SENDER_KEY");
        FileService.FileRef ref = who.files().upload(avatar);
        who.account().saveAvatar(avatar, ref.getFileId(), ref.getKeyBase64());
        who.avatarChanged();
        awaitTrue(() -> server.countMessages("SENDER_KEY") > before);
        return avatar;
    }

    @Test
    void aMembersAvatarReachesTheOtherMembersEncryptedAndShrunk() throws Exception {
        byte[] sent = shareAvatar(alice, AvatarImageTest.image(1600, 900, java.awt.image.BufferedImage.TYPE_INT_RGB, "png"));
        assertNull(bob.contacts().avatarImage(alice.userId())); // nothing yet: bobby has not synced

        bob.messaging().syncAll();

        assertArrayEquals(sent, bob.contacts().avatarImage(alice.userId()));
        assertEquals(AvatarImage.SIZE, AvatarImageTest.decode(bob.contacts().avatarImage(alice.userId())).getWidth());
        assertFalse(new String(server.storedFile(alice.account().avatar().getFileId()), java.nio.charset.StandardCharsets.ISO_8859_1)
                .contains("JFIF")); // the server only holds ciphertext
        assertEquals(1, bob.contacts().listMembers(group, bob.userId()).size());
        assertNotNull(bob.contacts().listMembers(group, bob.userId()).get(0).getAvatarImage()); // the member list shows it
    }

    @Test
    void changingTheAvatarReplacesThePictureTheOthersHave() throws Exception {
        shareAvatar(alice, AvatarImageTest.image(400, 400, java.awt.image.BufferedImage.TYPE_INT_RGB, "png"));
        bob.messaging().syncAll();
        byte[] first = bob.contacts().avatarImage(alice.userId());
        assertNotNull(first);

        byte[] second = shareAvatar(alice, AvatarImageTest.image(300, 500, java.awt.image.BufferedImage.TYPE_INT_RGB, "png", java.awt.Color.BLUE));
        bob.messaging().syncAll();

        assertArrayEquals(second, bob.contacts().avatarImage(alice.userId()));
        assertFalse(java.util.Arrays.equals(first, second));
    }

    @Test
    void anAvatarGoesOnlyToPeopleWeShareAConversationWith() throws Exception {
        Session stranger = account("stranger");
        try {
            shareAvatar(alice, AvatarImageTest.image(300, 300, java.awt.image.BufferedImage.TYPE_INT_RGB, "png"));
            stranger.messaging().syncAll();

            assertNull(stranger.contacts().avatarImage(alice.userId()));
            assertTrue(stranger.contacts().missingAvatars().isEmpty());
            assertNull(stranger.contacts().keys(alice.userId())); // not even a contact: anonymous until contact
        } finally {
            stranger.close();
        }
    }

    @Test
    void somethingThatIsNotAPictureIsNotKept() throws Exception {
        long before = server.countMessages("SENDER_KEY");
        FileService.FileRef ref = alice.files().upload("<script>not an image</script>".getBytes());
        alice.account().saveAvatar(new byte[]{1}, ref.getFileId(), ref.getKeyBase64());
        alice.avatarChanged();
        awaitTrue(() -> server.countMessages("SENDER_KEY") > before);

        bob.messaging().syncAll();

        assertNull(bob.contacts().avatarImage(alice.userId()));
        assertTrue(bob.contacts().missingAvatars().isEmpty()); // forgotten, not retried forever
    }

    @Test
    void aPictureThatCannotBeFetchedYetIsRetriedAtTheNextSync() throws Exception {
        byte[] avatar = shareAvatar(alice, AvatarImageTest.image(300, 300, java.awt.image.BufferedImage.TYPE_INT_RGB, "png"));
        // bobby learns where the picture is, but the download fails (the file is not there yet)
        long unknownFile = 9_999;
        bob.contacts().saveAvatarRef(alice.userId(), unknownFile, java.util.Base64.getEncoder().encodeToString(new byte[32]));
        assertEquals(1, bob.contacts().missingAvatars().size());

        bob.messaging().syncAll(); // the real package arrives with the right location and key

        assertArrayEquals(avatar, bob.contacts().avatarImage(alice.userId()));
        assertTrue(bob.contacts().missingAvatars().isEmpty());
    }

    @Test
    void aNewMemberLearnsTheGroupNameAndTheMembersWithoutAnyoneTyping() throws Exception {
        // right after joining, bobby only knows "Group #id" and "user#1"
        assertEquals("Group #" + group, bob.conversations().list("").get(0).title());

        alice.messaging().refreshAndAnnounce(); // alice (owner) notices the new member and hands out her key
        bob.messaging().syncAll();              // bobby receives it, and announces his own in return
        alice.messaging().syncAll();

        assertEquals("Team", bob.conversations().list("").get(0).title());
        assertEquals(List.of("alice"), bob.contacts().listMembers(group, bob.userId()).stream().map(m -> m.getUsername()).toList());
        assertEquals(List.of("bobby"), alice.contacts().listMembers(group, alice.userId()).stream().map(m -> m.getUsername()).toList());
    }

    @Test
    void theOwnerCanRenameTheGroupAndMembersSeeItWithoutTheOwnerOnline() throws Exception {
        alice.messaging().refreshAndAnnounce(); // alice hands bobby her keys, among them the one that seals the name
        bob.messaging().syncAll();
        assertEquals("Team", bob.conversations().list("").get(0).title());

        alice.groups().rename(group, "  Renamed team  ");

        assertEquals("Renamed team", alice.conversations().list("").get(0).title()); // trimmed, applied locally at once
        assertFalse(server.storedGroupMeta(group).contains("Renamed")); // the server only ever holds the sealed name
        // bobby refreshes (a push event, a poll, or a login): no message from alice is needed any more
        bob.groups().refreshConversations();
        assertEquals("Renamed team", bob.conversations().list("").get(0).title());
    }

    @Test
    void onlyTheOwnerCanRenameAndNothingChangesWhenItIsRefused() throws Exception {
        alice.messaging().refreshAndAnnounce();
        bob.messaging().syncAll();

        ApiException refused = assertThrows(ApiException.class, () -> bob.groups().rename(group, "Hijacked"));
        assertEquals(403, refused.status());
        assertEquals("Team", bob.conversations().list("").get(0).title());

        assertEquals(400, assertThrows(ApiException.class, () -> alice.groups().rename(group, "   ")).status());
        assertEquals(400, assertThrows(ApiException.class,
                () -> alice.groups().rename(group, "x".repeat(GroupService.MAX_NAME_LENGTH + 1))).status());
        assertEquals("Team", alice.conversations().list("").get(0).title());
    }

    @Test
    void aMemberWhoJoinsAfterARenameReadsTheCurrentName() throws Exception {
        alice.groups().rename(group, "Brand new name");
        Session carol = account("carol");
        try {
            carol.groups().join(alice.groups().mintInvite(group).getCode());
            alice.messaging().refreshAndAnnounce(); // the newcomer is handed the meta key
            carol.messaging().syncAll();

            assertEquals("Brand new name", carol.conversations().list("").get(0).title());
        } finally {
            carol.close();
        }
    }

    @Test
    void aMetaKeyThatDoesNotOpenTheGroupsNameIsIgnored() throws Exception {
        alice.messaging().refreshAndAnnounce();
        bob.messaging().syncAll();
        // a member (or the server) offers a wrong key: the real one stays and the title is untouched
        bob.groups().acceptMetaKey(group, java.util.Base64.getEncoder().encodeToString(new byte[32]));
        bob.groups().refreshConversations();
        assertEquals("Team", bob.conversations().list("").get(0).title());
    }

    @Test
    void aMemberNamedLikeAPlaceholderCanStillJoin() throws Exception {
        // alice has server id 1, so a contact we know nothing about yet used to be stored as "user1".
        // An account literally called "user1" then collided with it (usernames are unique) and the join failed.
        Session user1 = account("user1");
        try {
            long joined = user1.groups().join(alice.groups().mintInvite(group).getCode());
            assertEquals(group, joined);
            assertEquals(1, user1.conversations().list("").size());
            var others = user1.contacts().listMembers(group, user1.userId()).stream().map(m -> m.getUsername()).toList();
            assertEquals(2, others.size()); // alice and bobby, whose names this account does not know yet
            assertTrue(others.contains("user#1"), others.toString()); // alice, under a placeholder that cannot collide
            assertFalse(others.contains("user1"));
        } finally {
            user1.close();
        }
    }

    @Test
    void creatingAndJoiningGroupsSurvivesAConcurrentRefresh() throws Exception {
        // The server pushes CONVERSATION_CHANGED the moment someone joins, and the client also re-syncs
        // every 30 s. Those refreshes run beside the user's own create/join and must not undo them.
        java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        Runnable hammer = () -> {
            while (!stop.get()) {
                try {
                    bob.groups().refreshConversations();
                } catch (Throwable e) {
                    failure.compareAndSet(null, e);
                }
            }
        };
        Thread refresher = new Thread(hammer);
        refresher.start();
        try {
            for (int i = 0; i < 25; i++) {
                long id = alice.groups().createGroup("extra " + i);
                String code = alice.groups().mintInvite(id).getCode();
                long joined = bob.groups().join(code);
                assertEquals(id, joined);
                assertTrue(bob.conversations().exists(id), "joined group " + id + " vanished");
                assertEquals("MEMBER", bob.conversations().myRole(id));
            }
        } finally {
            stop.set(true);
            refresher.join();
        }
        assertNull(failure.get(), () -> "refresh failed: " + failure.get());
    }

    @Test
    void sessionSendIsAsynchronousAndEventuallySent() throws Exception {
        Message shown = alice.send(group, new TextContent("async hello"));
        assertEquals(DeliveryStatus.SENDING, shown.getStatus()); // visible immediately
        awaitTrue(() -> alice.messages().list(group).get(0).getStatus() == DeliveryStatus.SENT);
    }

    @Test
    void contentKindsAnswerForThemselves() {
        MessageContent text = new TextContent("hello\nthere");
        MessageContent file = new AttachmentContent(new FileAttachment(5, "a2V5", "cv.pdf", 2048));
        List<MessageContent> all = List.of(text, file); // one list, two kinds: polymorphism

        assertEquals(List.of("hello there", "\uD83D\uDCCE Attachment"), all.stream().map(MessageContent::preview).toList());
        assertEquals(List.of(MessageType.TEXT, MessageType.FILE_KEY), all.stream().map(MessageContent::type).toList());
        assertTrue(text.attachment().isEmpty());
        assertEquals("cv.pdf", file.attachment().orElseThrow().getName());

        // what is stored comes back as the same kind
        assertEquals(file.toStorage(), MessageContent.parse(MessageType.FILE_KEY, file.toStorage()).toStorage());
        assertInstanceOf(AttachmentContent.class, MessageContent.parse(MessageType.FILE_KEY, file.toStorage()));
        assertInstanceOf(TextContent.class, MessageContent.parse(MessageType.FILE_KEY, "not json")); // safe fallback
    }

    @Test
    void conversationKindsDecideTheirOwnLookAndRules() {
        var last = new ConversationItem.LastMessage(new TextContent("hi"), false, "bobby");
        ConversationItem group = ConversationItem.of(com.vgu.client.enums.ConversationType.GROUP, 1, "Team", 0, java.time.Instant.now(), last);
        ConversationItem direct = ConversationItem.of(com.vgu.client.enums.ConversationType.DIRECT, 2, "@bobby", 0, java.time.Instant.now(), last);

        assertInstanceOf(GroupConversationItem.class, group);
        assertInstanceOf(DirectConversationItem.class, direct);
        assertEquals("@bobby: hi", group.lastPreview());      // the group overrides how a preview names the sender
        assertEquals("hi", direct.lastPreview());              // the direct chat keeps the default
        assertTrue(group.hasSettings());
        assertFalse(direct.hasSettings());
        assertEquals("Delete group", group.leaveLabel(true));
        assertEquals("Leave group", group.leaveLabel(false));
        assertNull(direct.leaveLabel(false));
        assertNotEquals(group.avatarResource(), direct.avatarResource());
        assertEquals("No messages yet", ConversationItem.of(com.vgu.client.enums.ConversationType.GROUP, 3, "x", 0, java.time.Instant.now(), null).lastPreview());
    }

    @Test
    void everyClassCanBeBuiltEmptyAndWithItsParts() {
        // no-argument constructors give a usable blank object ...
        assertEquals("", new TextContent().bubbleText());
        assertEquals(MessageType.FILE_KEY, new AttachmentContent().type());
        assertEquals("No messages yet", new GroupConversationItem().lastPreview());
        assertEquals("", new DirectConversationItem().title());
        assertEquals(0L, new GroupConversationItem().id());
        assertEquals(DeliveryStatus.SENDING, new Message().getStatus());
        assertEquals(0L, new FileAttachment().getFileId());
        assertEquals("", new com.vgu.client.model.storage.ContactDao.Member().getUsername());

        // ... and overloaded constructors build the same thing from more or fewer parts
        FileAttachment file = new FileAttachment(7, "a2V5", "cv.pdf", 10);
        assertEquals(file, new AttachmentContent(7, "a2V5", "cv.pdf", 10).attachment().orElseThrow());
        assertEquals("Team", new GroupConversationItem(5, "Team").title());
        Message fresh = new Message(1, "client-1", 9, 2, new TextContent("hi"));
        assertEquals("hi", fresh.getContent());
        assertNull(fresh.getServerMsgId());
        assertEquals("", new TextContent(null).toStorage()); // null is turned into an empty text
        assertEquals(new ApiClient().getClass(), ApiClient.class);
        assertNotNull(new ServerApi().client());
    }

    @Test
    void realtimePushEnvelopesAreTranslated() {
        List<Dto.SyncMessage> got = new ArrayList<>();
        List<String> events = new ArrayList<>();
        ServerEvent.Sink sink = new ServerEvent.Sink() {
            public void messageArrived(Dto.SyncMessage message) { got.add(message); }
            public void conversationsChanged() { events.add("changed"); }
            public void conversationRemoved(long id) { events.add("removed:" + id); }
        };
        RealtimeClient client = new RealtimeClient(new ApiClient("http://127.0.0.1:1"), new RealtimeClient.Listener() {
            public void onConnected() { }
            public void onDisconnected() { }
            public void onEvent(ServerEvent event) { event.deliverTo(sink); } // each kind picks its own reaction
        });
        client.dispatch("{\"type\":\"MESSAGE\",\"conversationId\":12,\"messageId\":88,\"sequence\":88,\"senderId\":1,"
                + "\"epoch\":3,\"clientMsgId\":\"m1\",\"ciphertext\":\"c\",\"iv\":\"i\",\"messageType\":\"TEXT\","
                + "\"createdAt\":\"2026-11-02T03:52:13Z\"}");
        client.dispatch("{\"type\":\"CONVERSATION_CHANGED\",\"conversationId\":12,\"memberIds\":[1,2]}");
        client.dispatch("{\"type\":\"CONVERSATION_REMOVED\",\"conversationId\":13,\"reason\":\"KICKED\"}");
        client.dispatch("{\"type\":\"PONG\"}");
        client.dispatch("not json");

        assertEquals(1, got.size());
        assertEquals("TEXT", got.get(0).getType());
        assertEquals(3L, got.get(0).getEpoch());
        assertNull(got.get(0).getRecipientId());
        assertEquals(List.of("changed", "removed:13"), events);
        client.close();
    }

    private static void awaitTrue(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(50);
        }
        fail("condition not reached within 5 s");
    }
}
