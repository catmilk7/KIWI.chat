package com.vgu.client.model.data;

import com.vgu.client.enums.ConversationType;

import java.time.Instant;

/**
 * One row of the conversation list. A direct chat and a group differ in how they look and what
 * they allow, and those differences live in the two subclasses instead of in isGroup() checks
 * spread over the screens: the screen asks {@link #avatarResource()}, {@link #hasSettings()},
 * {@link #leaveLabel(boolean)} and gets the right answer for whichever kind it holds.
 */
public abstract class ConversationItem {

    /** The newest message of a conversation, as the list needs it. */
    public static final class LastMessage {
        private final MessageContent content;
        private final boolean mine;
        private final String senderUsername;

        public LastMessage(MessageContent content, boolean mine, String senderUsername) {
            this.content = content;
            this.mine = mine;
            this.senderUsername = senderUsername;
        }

        public MessageContent getContent() {
            return content;
        }

        public boolean isMine() {
            return mine;
        }

        public String getSenderUsername() {
            return senderUsername;
        }
    }

    private final long id;
    private final String title;
    private final int unreadCount;
    private final Instant updatedAt;
    private final LastMessage last;
    private final byte[] avatarImage; // the other person's picture in a direct chat, when we have it

    /** An empty item: id 0, no title, nothing unread, no messages. */
    protected ConversationItem() {
        this(0, "", 0, Instant.EPOCH, null);
    }

    /** An item with only the facts every conversation has; nothing unread and no messages yet. */
    protected ConversationItem(long id, String title) {
        this(id, title, 0, Instant.EPOCH, null);
    }

    protected ConversationItem(long id, String title, int unreadCount, Instant updatedAt, LastMessage last) {
        this(id, title, unreadCount, updatedAt, last, null);
    }

    protected ConversationItem(long id, String title, int unreadCount, Instant updatedAt, LastMessage last,
                               byte[] avatarImage) {
        this.avatarImage = avatarImage;
        this.id = id;
        this.title = title;
        this.unreadCount = unreadCount;
        this.updatedAt = updatedAt;
        this.last = last;
    }

    /** Creates the subclass that matches {@code type}. */
    public static ConversationItem of(ConversationType type, long id, String title, int unreadCount, Instant updatedAt,
                                      LastMessage last) {
        return of(type, id, title, unreadCount, updatedAt, last, null);
    }

    /** Same, with the picture to show instead of the default avatar (null for none). */
    public static ConversationItem of(ConversationType type, long id, String title, int unreadCount, Instant updatedAt,
                                      LastMessage last, byte[] avatarImage) {
        if (type == ConversationType.DIRECT) {
            return new DirectConversationItem(id, title, unreadCount, updatedAt, last, avatarImage);
        }
        return new GroupConversationItem(id, title, unreadCount, updatedAt, last, avatarImage);
    }

    /** A picture to show instead of {@link #avatarResource()}, or null to use the default. */
    public byte[] getAvatarImage() {
        return avatarImage;
    }

    public long id() { return id; }
    public String title() { return title; }
    public int unreadCount() { return unreadCount; }
    public Instant updatedAt() { return updatedAt; }

    public boolean isGroup() {
        return type() == ConversationType.GROUP;
    }

    /** "You: hi", "@alice: hi" or "hi", depending on who wrote it and what kind of conversation this is. */
    public String lastPreview() {
        if (last == null) {
            return "No messages yet";
        }
        String text = last.getContent().preview();
        return last.isMine() ? "You: " + text : previewOf(text, last.getSenderUsername());
    }

    /** How somebody else's message reads in the list. Direct chats keep this default; groups name the sender. */
    protected String previewOf(String text, String senderUsername) {
        return text;
    }

    public abstract ConversationType type();

    /** Classpath location of the default avatar. */
    public abstract String avatarResource();

    /** The line under the name in the chat header. */
    public abstract String statusText();

    /** Whether there is a settings window (members, invite code) for this conversation. */
    public abstract boolean hasSettings();

    /** The text of the menu entry that ends the conversation, or null if it cannot be left. */
    public abstract String leaveLabel(boolean owner);

    @Override
    public String toString() {
        return type() + "#" + id + " " + title;
    }
}
