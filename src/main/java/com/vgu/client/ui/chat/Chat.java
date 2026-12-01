package com.vgu.client.ui.chat;

import com.vgu.client.ui.settings.Handling;
import com.vgu.client.ui.settings.Settings_group;
import com.vgu.client.ui.settings.Warning;
import com.vgu.client.model.service.AuthException;
import com.vgu.client.model.service.AuthService;
import com.vgu.client.model.service.Session;
import com.vgu.client.model.storage.AccountDao;
import com.vgu.client.ui.SceneNavigator;
import com.vgu.client.enums.ConversationType;
import com.vgu.client.model.data.ConversationItem;
import com.vgu.client.model.data.MessageContent;
import com.vgu.client.model.data.TextContent;
import com.vgu.client.model.data.Message;

import com.vgu.client.enums.MessageType;
import com.vgu.client.model.data.FileAttachment;
import com.vgu.client.model.network.ApiException;
import com.vgu.client.model.network.Dto;
import com.vgu.client.model.service.FileService;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.AnchorPane;
import javafx.animation.FadeTransition;
import javafx.util.Duration;
import javafx.scene.control.*;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.kordamp.ikonli.javafx.FontIcon;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

public class Chat {

    // Left panel
    @FXML private TextField searchField;
    @FXML private VBox contactListContainer;
    @FXML private Label currentUserNameLabel;

    // Right panel header
    @FXML private HBox chatHeader;
    @FXML private HBox inputBar;
    @FXML private ImageView activeChatAvatar;
    @FXML private ImageView ownAvatar;
    @FXML private ImageView profileAvatar;
    @FXML private Button groupSettingsBtn;
    @FXML private Button leaveMenuBtn;
    @FXML private Label activeChatUser;
    @FXML private Circle activeChatStatus;
    @FXML private Label activeChatStatusText;

    // Messages and input
    @FXML private ListView<Message> messagesList;
    @FXML private Button olderMessagesBtn;
    @FXML private TextArea messageInput;
    @FXML private Button attachmentsBtn;

    // Floating menus
    @FXML private VBox usersAccounts;
    @FXML private VBox attachmentsMenu;
    @FXML private VBox usersMenu;
    @FXML private VBox messagesMenu;
    @FXML private VBox groupsMenu;
    @FXML private VBox usersProfile;

    // Floating profile fields
    @FXML private Label profileHandle;
    @FXML private Button profileMessageBtn;
    private long profileUserId;
    private String profileUsername;

    // Group notification

    @FXML
    private AnchorPane rootPane;
    @FXML
    private SplitPane mainSplitPane;
    private Parent currentOverlay;

    private final Session session = Session.current();
    private ConversationItem activeConversation;
    // Result of the last username search (shown at the top of the list); at most one of the two is set.
    private Dto.UserSummary searchHit;
    private String searchMiss;
    private final DateTimeFormatter timeFormatter = DateTimeFormatter.ofPattern("hh:mm a");
    private final PictureCache pictures = new PictureCache();

    /** How many messages are shown at first, and how many more each "Load older messages" adds. */
    private static final int PAGE_SIZE = 50;
    private int shownLimit = PAGE_SIZE;
    private long newestShownId; // when a newer message appears, the list scrolls down to it
    private static final double SCROLLBAR_WIDTH = 16.0;

    @FXML
    public void initialize() {
        hideAllFloatingMenus();

        if (messagesList != null) {
            messagesList.setCellFactory(list -> new MessageCell());
        }
        showOwnAvatar();
        if (currentUserNameLabel != null) {
            currentUserNameLabel.setText(session.handle());
        }
        session.onChange(() -> Platform.runLater(() -> refreshFromDatabase()));

        List<ConversationItem> allConvs = session.conversations().list("");
        renderContactList(allConvs);

        if (!allConvs.isEmpty()) {
            selectConversation(allConvs.get(0));
        } else {
            showEmptyChatPanel();
        }

        if (searchField != null) {
            searchField.textProperty().addListener((obs, oldVal, newVal) -> {
                searchHit = null; // a result belongs to the text it was searched with
                searchMiss = null;
                renderContactList(session.conversations().list(newVal));
            });
            searchField.setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.ENTER) handleSearchUser();
            });
        }

        if (messageInput != null) {
            messageInput.setOnKeyPressed(event -> {
                if (event.getCode() == KeyCode.ENTER && !event.isShiftDown()) {
                    event.consume();
                    handleSendMessage();
                }
            });
        }

        if (messagesList != null) {
            messagesList.setOnMouseClicked(e -> hideAllFloatingMenus());
        }
    }

    /** Something changed in the background (a message arrived, was sent, the connection changed). */
    private void showOwnAvatar() {
        AccountDao.Avatar own = session.account().avatar();
        if (ownAvatar != null && own != null && own.getImage() != null) {
            Image image = pictures.bytes(own.getImage());
            if (!image.isError()) ownAvatar.setImage(image);
        }
    }

    private void refreshFromDatabase() {
        if (rootPane.getScene() == null) return; // this screen has already been replaced
        showOwnAvatar();
        if (activeConversation != null) {
            session.conversations().markRead(activeConversation.id());
        }
        if (activeConversation != null && !session.conversations().exists(activeConversation.id())) {
            clearActiveConversation(); // we left it, were kicked, or it was deleted
        }
        if (activeConversation != null) {
            long openId = activeConversation.id();
            session.conversations().list("").stream().filter(item -> item.id() == openId).findFirst()
                    .ifPresent(fresh -> { // the same conversation as it is now, e.g. after a rename
                        activeConversation = fresh;
                        if (activeChatUser != null) activeChatUser.setText(fresh.title());
                    });
        }
        renderContactList(session.conversations().list(searchField != null ? searchField.getText() : ""));
        if (activeConversation != null) {
            renderMessages(activeConversation);
        }
    }

    private void clearActiveConversation() {
        activeConversation = null;
        showEmptyChatPanel();
        closeOverlay(); // a settings window of the removed group may still be open
    }

    /** Nothing is open: hide the header (avatar, name, status, cog, menu) and the message box, say what to do. */
    private void showEmptyChatPanel() {
        setChatPanelShown(false);
        if (activeChatUser != null) activeChatUser.setText("");
        if (activeChatStatusText != null) activeChatStatusText.setText("");
        if (messagesList != null) {
            Label hint = new Label("Select a conversation, or create or join a group, to start chatting.");
            hint.setWrapText(true);
            hint.setStyle("-fx-text-fill: #64748b; -fx-font-size: 14px; -fx-background-color: -color-bg-default; -fx-background-radius: 8; -fx-padding: 12 16;");
            messagesList.getItems().clear();
            messagesList.setPlaceholder(hint); // shown by the list while it has no messages
            showOlderButton(false);
        }
    }

    private void setChatPanelShown(boolean shown) {
        for (Node part : new Node[]{chatHeader, inputBar}) {
            if (part != null) {
                part.setVisible(shown);
                part.setManaged(shown);
            }
        }
    }

    private void renderContactList(List<ConversationItem> conversations) {
        if (contactListContainer == null) return;

        Node createGroupBtn = contactListContainer.getChildren().isEmpty() ? null : contactListContainer.getChildren().get(0);
        contactListContainer.getChildren().clear();
        if (createGroupBtn != null) {
            contactListContainer.getChildren().add(createGroupBtn);
        }

        if (searchHit != null) {
            contactListContainer.getChildren().add(buildSearchHitRow(searchHit));
        } else if (searchMiss != null) {
            Label miss = new Label(searchMiss);
            miss.setWrapText(true);
            miss.setStyle("-fx-text-fill: #64748b; -fx-font-size: 12px; -fx-padding: 4 8;");
            contactListContainer.getChildren().add(miss);
        }

        for (ConversationItem conv : conversations) {
            HBox row = buildContactRow(conv);
            contactListContainer.getChildren().add(row);
        }
    }

    /** A user the server found by exact username. Clicking opens the chat, which is what makes them a contact. */
    private HBox buildSearchHitRow(Dto.UserSummary user) {
        HBox row = new HBox(12.0);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPrefHeight(60.0);
        row.setStyle("-fx-cursor: hand; -fx-padding: 5; -fx-background-radius: 8; -fx-border-color: -color-accent-emphasis; -fx-border-radius: 8;");

        ImageView avatar = createCircularAvatar("/com/vgu/client/ui/assets/default/anon_sender.png", 45.0);
        avatar.setSmooth(true);
        Label name = new Label("@" + user.getUsername());
        name.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");
        Label hint = new Label("You haven't chatted with this user yet. Click to say hi and get to know them.");
        hint.setWrapText(true);
        hint.setTextFill(Color.GRAY);
        hint.setStyle("-fx-font-size: 12px;");
        VBox textCol = new VBox(2.0, name, hint);
        textCol.setAlignment(Pos.CENTER_LEFT);

        row.getChildren().addAll(avatar, textCol);
        row.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) openDirect(user.getUserId(), user.getUsername());
        });
        return row;
    }

    /** Searches the server for the exact username in the search box (Enter or the magnifier button). */
    @FXML
    private void handleSearchUser() {
        if (searchField == null) return;
        String typed = searchField.getText() == null ? "" : searchField.getText().trim();
        if (typed.isEmpty()) return;
        String wanted = typed.startsWith("@") ? typed.substring(1) : typed;

        // Somebody we already chat with is opened straight from the local database: no server call, no duplicate row.
        for (ConversationItem item : session.conversations().list("")) {
            if (!item.isGroup() && item.title().equalsIgnoreCase("@" + wanted)) {
                searchField.clear(); // its listener redraws the full list
                selectConversation(item);
                return;
            }
        }

        if (!session.online()) {
            showErrorModal("You are offline", "Log in again once the server is reachable.");
            return;
        }
        Task<Dto.UserSummary> task = new Task<>() {
            @Override protected Dto.UserSummary call() throws Exception {
                return session.messaging().findUser(wanted);
            }
        };
        task.setOnSucceeded(e -> {
            if (!typed.equals(searchField.getText().trim())) return; // the text changed meanwhile
            Dto.UserSummary found = task.getValue();
            if (found.getUserId() == session.userId()) {
                searchHit = null;
                searchMiss = "That is your own account.";
            } else {
                searchHit = found;
                searchMiss = null;
            }
            renderContactList(session.conversations().list(searchField.getText()));
        });
        task.setOnFailed(e -> {
            Throwable error = task.getException();
            if (error instanceof ApiException api && api.status() == 404) {
                searchHit = null;
                searchMiss = "No user with the exact username @" + wanted + ".";
                renderContactList(session.conversations().list(searchField.getText()));
            } else {
                showErrorModal("Search failed", describe(error));
            }
        });
        startBackground(task, "search-user");
    }

    private HBox buildContactRow(ConversationItem conv) {
        HBox row = new HBox(12.0);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPrefHeight(60.0);
        boolean isSelected = activeConversation != null && activeConversation.id() == conv.id();
        row.setStyle("-fx-cursor: hand; -fx-padding: 5; -fx-background-radius: 8; -fx-background-color: "
                + (isSelected ? "-color-bg-subtle;" : "transparent;"));

        ImageView avatar = createCircularAvatar(conv.getAvatarImage(), conv.avatarResource(), 45.0);
        avatar.setSmooth(true);

        VBox textCol = new VBox(2.0);
        textCol.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(textCol, Priority.ALWAYS);

        Label titleLabel = new Label(conv.title());
        titleLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");

        Label previewLabel = new Label(conv.lastPreview());
        previewLabel.setTextFill(Color.GRAY);
        previewLabel.setStyle("-fx-font-size: 12px;");
        textCol.getChildren().addAll(titleLabel, previewLabel);

        VBox metaCol = new VBox(5.0);
        metaCol.setAlignment(Pos.TOP_RIGHT);
        Label timeLabel = new Label(formatListTime(conv));
        timeLabel.setTextFill(Color.GRAY);
        timeLabel.setStyle("-fx-font-size: 10px;");
        metaCol.getChildren().add(timeLabel);

        if (conv.unreadCount() > 0) {
            Label badge = new Label(String.valueOf(conv.unreadCount()));
            badge.setStyle("-fx-background-color: #ef4444; -fx-text-fill: white; -fx-font-size: 10px; -fx-font-weight: bold; -fx-padding: 1 6; -fx-background-radius: 10;");
            metaCol.getChildren().add(badge);
        }

        row.getChildren().addAll(avatar, textCol, metaCol);
        row.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                selectConversation(conv);
            }
        });

        if (conv.hasSettings()) {
            row.setOnContextMenuRequested(e -> {
                showMenuAtCursor(groupsMenu, e.getSceneX(), e.getSceneY());
                e.consume();
            });
        }
        return row;
    }

    private void selectConversation(ConversationItem conv) {
        session.conversations().markRead(conv.id());
        this.activeConversation = conv;
        hideAllFloatingMenus();
        setChatPanelShown(true);

        if (activeChatUser != null) {
            activeChatUser.setText(conv.title());
        }
        if (leaveMenuBtn != null && conv.leaveLabel(false) != null) {
            leaveMenuBtn.setText(conv.leaveLabel("OWNER".equals(session.conversations().myRole(conv.id()))));
        }
        if (groupSettingsBtn != null) {
            // Only conversations that have settings (members, invite code) show the cog.
            groupSettingsBtn.setVisible(conv.hasSettings());
            groupSettingsBtn.setManaged(conv.hasSettings());
        }
        if (activeChatAvatar != null) {
            Image picture = conv.getAvatarImage() == null ? null : pictures.bytes(conv.getAvatarImage());
            if (picture != null && !picture.isError()) activeChatAvatar.setImage(picture);
            else activeChatAvatar.setImage(pictures.resource(conv.avatarResource()));
        }

        if (activeChatStatusText != null && activeChatStatus != null) {
            activeChatStatus.setVisible(true);
            activeChatStatusText.setText(conv.statusText());
            activeChatStatus.setFill(Color.web(conv.isGroup() ? "#3b82f6" : "#2ecc71"));
        }

        renderContactList(session.conversations().list(searchField != null ? searchField.getText() : ""));
        shownLimit = PAGE_SIZE;
        newestShownId = 0;
        if (messagesList != null) messagesList.setPlaceholder(new Label()); // a new chat is simply empty
        renderMessages(conv);
    }

    /** Shows the newest messages of the conversation. The list only builds the rows that are on screen. */
    private void renderMessages(ConversationItem conv) {
        if (messagesList == null) return;
        // One more than we show tells us whether there is anything older.
        List<Message> newest = session.messages().latest(conv.id(), shownLimit + 1);
        boolean hasOlder = newest.size() > shownLimit;
        if (hasOlder) newest = newest.subList(1, newest.size());

        messagesList.getItems().setAll(newest);
        showOlderButton(hasOlder);

        long newestId = 0;
        for (Message msg : newest) {
            newestId = Math.max(newestId, msg.getLocalId());
        }
        // Scroll down only for something new, so a background refresh does not pull the reader away.
        if (newestId > newestShownId) {
            Platform.runLater(this::scrollToNewest);
        }
        newestShownId = newestId;
    }

    private void scrollToNewest() {
        rootPane.layout(); // the list may just have changed size (the "older" button appeared above it)
        messagesList.scrollTo(messagesList.getItems().size() - 1);
        messagesList.layout(); // builds the last rows, so their real height is known
        // scrollTo alone can leave the last message half hidden when rows have different heights.
        if (messagesList.lookup(".virtual-flow") instanceof VirtualFlow<?> flow) {
            flow.setPosition(1.0);
        }
    }

    private void showOlderButton(boolean shown) {
        if (olderMessagesBtn != null) {
            olderMessagesBtn.setVisible(shown);
            olderMessagesBtn.setManaged(shown);
        }
    }

    @FXML
    private void handleShowOlder() {
        if (activeConversation == null) return;
        int before = messagesList.getItems().size();
        shownLimit += PAGE_SIZE;
        renderMessages(activeConversation);
        // Keep the message that was at the top in view; the older ones are above it.
        messagesList.scrollTo(messagesList.getItems().size() - before);
    }

    /** One row of the message list: the bubble, with a date line above it when a new day starts. */
    private class MessageCell extends ListCell<Message> {

        MessageCell() {
            setPrefWidth(0); // take the list's width, so long messages wrap instead of scrolling sideways
        }

        @Override
        protected void updateItem(Message msg, boolean empty) {
            super.updateItem(msg, empty);
            if (empty || msg == null) {
                setGraphic(null);
                return;
            }
            VBox row = new VBox(20.0);
            LocalDate day = dayOf(msg);
            if (getIndex() == 0 || !day.equals(dayOf(getListView().getItems().get(getIndex() - 1)))) {
                row.getChildren().add(buildDateSeparator(formatDay(day)));
            }
            row.getChildren().add(buildMessageBubble(msg, msg.getSenderId() == session.userId()));
            setGraphic(row);
        }

        /**
         * The height of a row depends on its width, because a long message wraps onto several lines. A list
         * cell does not take that into account by itself and would cut the message off with "...".
         */
        @Override
        protected double computePrefHeight(double width) {
            Node row = getGraphic();
            if (row == null) return super.computePrefHeight(width);
            double available = getListView().getWidth() - snappedLeftInset() - snappedRightInset() - SCROLLBAR_WIDTH;
            return snappedTopInset() + row.prefHeight(available) + snappedBottomInset();
        }
    }

    private static LocalDate dayOf(Message msg) {
        return msg.getCreatedAt().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static String formatDay(LocalDate day) {
        LocalDate today = LocalDate.now();
        if (day.equals(today)) return "Today";
        if (day.equals(today.minusDays(1))) return "Yesterday";
        return day.format(DateTimeFormatter.ofPattern("dd MMM yyyy"));
    }

    private String formatListTime(ConversationItem conv) {
        java.time.ZonedDateTime time = conv.updatedAt().atZone(ZoneId.systemDefault());
        return time.toLocalDate().equals(LocalDate.now())
                ? time.format(timeFormatter)
                : time.format(DateTimeFormatter.ofPattern("dd MMM"));
    }

    private HBox buildMessageBubble(Message msg, boolean isMe) {
        HBox row = new HBox(10.0);
        row.setAlignment(isMe ? Pos.TOP_RIGHT : Pos.TOP_LEFT);

        String avatarPath = isMe
                ? "/com/vgu/client/ui/assets/default/anon_user.png"
                : "/com/vgu/client/ui/assets/default/anon_sender.png";

        ImageView avatar = createCircularAvatar(pictureOf(isMe ? session.userId() : msg.getSenderId()), avatarPath, 40.0);
        avatar.setSmooth(true);
        avatar.setStyle("-fx-cursor: hand;");
        avatar.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                showUserProfile(senderHandle(msg, isMe), isMe ? 0 : msg.getSenderId(), e.getSceneX(), e.getSceneY());
                e.consume();
            }
        });

        VBox contentBox = new VBox(5.0);
        contentBox.setAlignment(isMe ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
        contentBox.setMaxWidth(600.0);

        HBox metaRow = new HBox(8.0);
        metaRow.setAlignment(isMe ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        Label nameLbl = new Label(senderHandle(msg, isMe));
        nameLbl.setTextFill(Color.GRAY);
        nameLbl.setStyle("-fx-font-size: 11px;");

        Label timeLbl = new Label(msg.getCreatedAt().atZone(ZoneId.systemDefault()).format(timeFormatter));
        timeLbl.setTextFill(Color.web("#a1a1aa"));
        timeLbl.setStyle("-fx-font-size: 10px;");

        if (isMe && msg.getStatus() != com.vgu.client.enums.DeliveryStatus.SENT) {
            Label statusLbl = new Label(msg.getStatus() == com.vgu.client.enums.DeliveryStatus.FAILED
                    ? "Not sent" : "Sending...");
            statusLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: "
                    + (msg.getStatus() == com.vgu.client.enums.DeliveryStatus.FAILED ? "#ef4444" : "#9ca3af") + ";");
            metaRow.getChildren().add(statusLbl);
        }
        if (isMe) metaRow.getChildren().addAll(timeLbl, nameLbl);
        else metaRow.getChildren().addAll(nameLbl, timeLbl);

        MessageContent body = msg.body(); // text or attachment: the bubble does not care which
        Label bubble = new Label(body.bubbleText());
        bubble.setWrapText(true);
        body.attachment().ifPresent(file -> bubble.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) saveAttachment(file);
        }));
        String cursor = body.attachment().isPresent() ? "-fx-cursor: hand; " : "";
        if (isMe) {
            bubble.setStyle(cursor + "-fx-background-color: -color-accent-emphasis; -fx-text-fill: white; -fx-padding: 10 15; -fx-background-radius: 15 0 15 15; -fx-font-size: 14px;");
        } else {
            bubble.setStyle(cursor + "-fx-background-color: -color-bg-subtle; -fx-padding: 10 15; -fx-background-radius: 0 15 15 15; -fx-font-size: 14px;");
        }

        bubble.setOnContextMenuRequested(e -> {
            showMenuAtCursor(messagesMenu, e.getSceneX(), e.getSceneY());
            e.consume();
        });

        contentBox.getChildren().addAll(metaRow, bubble);
        if (isMe) row.getChildren().addAll(contentBox, avatar);
        else row.getChildren().addAll(avatar, contentBox);
        return row;
    }

    private HBox buildDateSeparator(String dateText) {
        HBox row = new HBox(10.0);
        row.setAlignment(Pos.CENTER);
        row.setPadding(new Insets(5.0, 0, 5.0, 0));

        Separator leftSep = new Separator();
        HBox.setHgrow(leftSep, Priority.ALWAYS);

        Label dateLbl = new Label(dateText);
        dateLbl.setTextFill(Color.web("#71717a"));
        dateLbl.setStyle("-fx-font-size: 12px; -fx-font-weight: bold;");

        Separator rightSep = new Separator();
        HBox.setHgrow(rightSep, Priority.ALWAYS);

        row.getChildren().addAll(leftSep, dateLbl, rightSep);
        return row;
    }

    private String senderHandle(Message msg, boolean isMe) {
        if (isMe) return session.handle();
        return "@" + (msg.getSenderUsername() != null ? msg.getSenderUsername() : "user#" + msg.getSenderId());
    }

    private void showUserProfile(String handle, long userId, double sceneX, double sceneY) {
        if (handle == null || usersProfile == null) return;
        if (profileHandle != null) profileHandle.setText(handle);
        profileUserId = userId;
        if (profileAvatar != null) {
            byte[] picture = pictureOf(userId == 0 ? session.userId() : userId);
            Image image = picture == null ? null : pictures.bytes(picture);
            if (image != null && !image.isError()) profileAvatar.setImage(image);
            else profileAvatar.setImage(pictures.resource(userId == 0
                    ? "/com/vgu/client/ui/assets/default/anon_user.png" : "/com/vgu/client/ui/assets/default/anon_sender.png"));
        }
        profileUsername = handle.startsWith("@") ? handle.substring(1) : handle;
        // Nobody writes to themselves, so our own profile has no "Message" button.
        setMenuState(profileMessageBtn, userId != 0);
        showMenuAtCursor(usersProfile, sceneX, sceneY);
    }

    private void renderAccountsMenu() {
        if (usersAccounts == null) return;
        usersAccounts.getChildren().clear();

        usersAccounts.getChildren().add(accountButton(session.handle(), true, null));
        for (String username : new AuthService().localAccounts()) {
            if (!username.equals(session.username())) {
                usersAccounts.getChildren().add(accountButton("@" + username, false, e -> switchAccount(username, e)));
            }
        }

        Button logout = new Button("Log out");
        logout.setGraphicTextGap(12.0);
        logout.setMaxWidth(Double.MAX_VALUE);
        logout.setAlignment(Pos.BASELINE_LEFT);
        logout.setGraphic(new FontIcon("fas-sign-out-alt"));
        logout.setStyle("-fx-padding: 10 15; -fx-cursor: hand; -fx-font-size: 13px; -fx-background-radius: 6; -fx-background-color: transparent;");
        logout.setOnAction(e -> {
            Session.end();
            SceneNavigator.goTo(e, SceneNavigator.LOGIN);
        });
        usersAccounts.getChildren().add(logout);
    }

    private Button accountButton(String text, boolean current, javafx.event.EventHandler<javafx.event.ActionEvent> onClick) {
        Button button = new Button(text);
        button.setGraphicTextGap(12.0);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.BASELINE_LEFT);
        button.setGraphic(new FontIcon(current ? "fas-user-check" : "fas-user"));
        String base = "-fx-padding: 10 15; -fx-font-size: 13px; -fx-background-radius: 6; ";
        if (current) {
            button.setStyle(base + "-fx-background-color: -color-bg-subtle; -fx-font-weight: bold;");
            button.setDisable(true);
        } else {
            button.setStyle(base + "-fx-cursor: hand; -fx-background-color: transparent;");
            button.setOnAction(onClick);
        }
        return button;
    }

    /**
     * Asks for the other account's password (it unlocks that account's keys) in a roomy dialog with
     * the app icon. A wrong password is shown inside the dialog, which stays open; success switches.
     */
    private void switchAccount(String username, javafx.event.ActionEvent event) {
        hideAllFloatingMenus();
        Dialog<Session> dialog = new Dialog<>();
        dialog.initOwner(rootPane.getScene().getWindow());
        dialog.setTitle("Switch account");
        dialog.setResizable(false);

        ImageView logo = new ImageView(new Image(getClass().getResourceAsStream("/com/vgu/client/ui/assets/icon/icon-128.png")));
        logo.setFitWidth(64);
        logo.setFitHeight(64);
        logo.setPreserveRatio(true);
        logo.setSmooth(true);

        Label title = new Label("Switch to @" + username);
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
        Label subtitle = new Label("Enter this account's password to unlock it. You will be logged out of @"
                + session.username() + ".");
        subtitle.setWrapText(true);
        subtitle.setStyle("-fx-font-size: 12px; -fx-text-fill: #64748b;");
        VBox heading = new VBox(4.0, title, subtitle);
        HBox.setHgrow(heading, Priority.ALWAYS);
        HBox header = new HBox(18.0, logo, heading);
        header.setAlignment(Pos.CENTER_LEFT);

        PasswordField password = new PasswordField();
        password.setPromptText("Password");
        password.setPrefHeight(40.0);
        password.setStyle("-fx-font-size: 14px;");
        Label error = new Label();
        error.setWrapText(true);
        error.setVisible(false);
        error.setManaged(false);
        error.setStyle("-fx-text-fill: #ef4444; -fx-font-size: 12px;");

        VBox content = new VBox(20.0, header, password, error);
        content.setPadding(new Insets(24.0, 28.0, 8.0, 28.0));
        content.setPrefWidth(520.0);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefWidth(520.0);
        dialog.getDialogPane().getStylesheets().add(getClass().getResource("/com/vgu/client/ui/assets/style.css").toExternalForm());

        ButtonType switchType = new ButtonType("Switch", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, switchType);
        Button switchButton = (Button) dialog.getDialogPane().lookupButton(switchType);
        switchButton.getStyleClass().add("accent");
        switchButton.setDisable(true);
        password.textProperty().addListener((obs, old, text) -> switchButton.setDisable(text.isEmpty()));

        // The app icon instead of the default window icon.
        dialog.setOnShown(e -> {
            Stage stage = (Stage) dialog.getDialogPane().getScene().getWindow();
            for (String size : new String[]{"32", "64", "128"}) {
                stage.getIcons().add(new Image(getClass().getResourceAsStream("/com/vgu/client/ui/assets/icon/icon-" + size + ".png")));
            }
            password.requestFocus();
        });

        // Log in without closing the dialog, so a wrong password can be corrected in place.
        switchButton.addEventFilter(javafx.event.ActionEvent.ACTION, click -> {
            click.consume();
            char[] chars = password.getText().toCharArray();
            switchButton.setDisable(true);
            password.setDisable(true);
            error.setVisible(false);
            error.setManaged(false);

            Task<Session> task = new Task<>() {
                @Override
                protected Session call() throws Exception {
                    try {
                        return new AuthService().login(username, chars);
                    } finally {
                        java.util.Arrays.fill(chars, '\0');
                    }
                }
            };
            task.setOnSucceeded(done -> {
                dialog.setResult(task.getValue());
                dialog.close();
            });
            task.setOnFailed(failed -> {
                Throwable cause = task.getException();
                error.setText(cause instanceof AuthException ? cause.getMessage() : "Something went wrong. Please try again.");
                error.setVisible(true);
                error.setManaged(true);
                password.setDisable(false);
                password.selectAll();
                password.requestFocus();
                switchButton.setDisable(password.getText().isEmpty());
            });
            startBackground(task, "switch-account");
        });

        dialog.showAndWait().ifPresent(next -> {
            Session.start(next); // closes (and logs out of) the previous account
            SceneNavigator.goTo(event, SceneNavigator.CHAT);
        });
    }

    private void showMenuAtCursor(Region targetMenu, double sceneX, double sceneY) {
        if (targetMenu == null || targetMenu.getParent() == null) return;

        hideAllFloatingMenus();

        Parent parent = targetMenu.getParent();
        Point2D localPoint = parent.sceneToLocal(sceneX, sceneY);

        double x = localPoint.getX();
        double y = localPoint.getY();

        double menuWidth = targetMenu.getPrefWidth() > 0 ? targetMenu.getPrefWidth() : 200.0;
        double menuHeight = targetMenu.prefHeight(-1) > 0 ? targetMenu.prefHeight(-1) : 180.0;

        double parentWidth = parent.getLayoutBounds().getWidth();
        double parentHeight = parent.getLayoutBounds().getHeight();

        if (x + menuWidth > parentWidth) {
            x = Math.max(10.0, parentWidth - menuWidth - 10.0);
        }
        if (y + menuHeight > parentHeight) {
            y = Math.max(10.0, parentHeight - menuHeight - 10.0);
        }

        AnchorPane.clearConstraints(targetMenu);
        targetMenu.setLayoutX(x);
        targetMenu.setLayoutY(y);

        setMenuState(targetMenu, true);
    }

    @FXML
    private void handleSendMessage() {
        if (activeConversation == null || messageInput == null) return;
        String text = messageInput.getText().trim();
        if (text.isEmpty()) return;

        session.send(activeConversation.id(), new TextContent(text));
        messageInput.clear();

        renderMessages(activeConversation);
        renderContactList(session.conversations().list(searchField != null ? searchField.getText() : ""));
    }

    private static final long MAX_ATTACHMENT_BYTES = 20L * 1024 * 1024; // the server's limit is 25 MiB

    /** Picks a file, uploads it encrypted, and adds an attachment message to the open conversation. */
    @FXML
    private void handleAttachFile() {
        hideAllFloatingMenus();
        if (activeConversation == null) {
            showErrorModal("No conversation selected", "Open a conversation before attaching a file.");
            return;
        }
        if (!session.online()) {
            showErrorModal("You are offline", "Log in again once the server is reachable.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Attach a file");
        File file = chooser.showOpenDialog(rootPane.getScene().getWindow());
        if (file == null) return;

        long conversationId = activeConversation.id();
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                if (file.length() > MAX_ATTACHMENT_BYTES) {
                    throw new IllegalArgumentException("Files can be at most 20 MB.");
                }
                byte[] bytes = Files.readAllBytes(file.toPath());
                FileService.FileRef ref = session.files().upload(bytes);
                session.sendFile(conversationId,
                        new FileAttachment(ref.getFileId(), ref.getKeyBase64(), file.getName(), bytes.length));
                return null;
            }
        };
        task.setOnSucceeded(e -> {
            if (activeConversation != null && activeConversation.id() == conversationId) renderMessages(activeConversation);
            renderContactList(session.conversations().list(searchField != null ? searchField.getText() : ""));
        });
        task.setOnFailed(e -> showErrorModal("Upload failed", describe(task.getException())));
        startBackground(task, "attach-upload");
    }

    /** Downloads an attachment, decrypts it and writes it where the user chooses. */
    private void saveAttachment(FileAttachment attachment) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save attachment");
        chooser.setInitialFileName(attachment.getName());
        File target = chooser.showSaveDialog(rootPane.getScene().getWindow());
        if (target == null) return;

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                byte[] bytes = session.files().download(new FileService.FileRef(attachment.getFileId(), attachment.getKey()));
                Files.write(target.toPath(), bytes);
                return null;
            }
        };
        task.setOnFailed(e -> showErrorModal("Download failed", describe(task.getException())));
        startBackground(task, "attach-download");
    }

    /** "Message" on a user's profile: opens (or reopens) the direct chat with them and shows it. */
    @FXML
    private void handleMessageUser() {
        long peer = profileUserId;
        String username = profileUsername;
        hideAllFloatingMenus();
        if (peer == 0) return;
        openDirect(peer, username);
    }

    /** Opens (creating and keeping, if new) the direct chat with {@code peer} and shows it. */
    private void openDirect(long peer, String username) {
        if (!session.online()) {
            showErrorModal("You are offline", "Log in again once the server is reachable.");
            return;
        }
        Task<Long> task = new Task<>() {
            @Override protected Long call() throws Exception {
                return session.messaging().startDirect(peer, username);
            }
        };
        task.setOnSucceeded(e -> {
            long id = task.getValue();
            searchHit = null;
            searchMiss = null;
            if (searchField != null && !searchField.getText().isEmpty()) {
                searchField.clear(); // its listener redraws the full list
            }
            List<ConversationItem> all = session.conversations().list("");
            renderContactList(all);
            for (ConversationItem item : all) {
                if (item.id() == id) {
                    selectConversation(item);
                    break;
                }
            }
        });
        task.setOnFailed(e -> showErrorModal("Could not start the chat", describe(task.getException())));
        startBackground(task, "start-direct");
    }

    private static String describe(Throwable error) {
        return error instanceof ApiException || error instanceof IllegalArgumentException
                ? error.getMessage() : "Something went wrong. Please try again.";
    }

    private static void startBackground(Task<?> task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    private void hideAllFloatingMenus() {
        setMenuState(usersAccounts, false);
        setMenuState(attachmentsMenu, false);
        setMenuState(usersMenu, false);
        setMenuState(messagesMenu, false);
        setMenuState(groupsMenu, false);
        setMenuState(usersProfile, false);
    }

    private void setMenuState(Node menu, boolean visible) {
        if (menu != null) {
            menu.setVisible(visible);
            menu.setManaged(visible);
        }
    }

    private void toggleMenuVisibility(Node targetMenu) {
        if (targetMenu == null) return;
        boolean currentlyVisible = targetMenu.isVisible();
        hideAllFloatingMenus();
        setMenuState(targetMenu, !currentlyVisible);
    }

    @FXML
    private void toggleAttachmentsMenu() {
        toggleMenuVisibility(attachmentsMenu);
    }

    @FXML
    private void toggleAccountsMenu() {
        renderAccountsMenu();
        toggleMenuVisibility(usersAccounts);
    }

    @FXML
    private void toggleHeaderMenu() {
        if (activeConversation != null && activeConversation.hasSettings()) {
            AnchorPane.clearConstraints(groupsMenu);
            AnchorPane.setTopAnchor(groupsMenu, 70.0);
            AnchorPane.setRightAnchor(groupsMenu, 20.0);
            toggleMenuVisibility(groupsMenu);
        } else {
            toggleMenuVisibility(usersMenu);
        }
    }

    /** "Remove user" in the "..." menu of a direct chat: deletes the chat from this device and the contact, after a confirmation. */
    @FXML
    private void handleRemoveUser() {
        hideAllFloatingMenus();
        if (activeConversation == null || activeConversation.isGroup()) return;
        long id = activeConversation.id();
        showConfirmModal("Remove " + activeConversation.title() + "?",
                "The chat and all its messages are deleted from this device and the person is removed from your contacts. "
                        + "You can find them again by searching their username.",
                () -> {
                    session.messaging().removeDirect(id);
                    refreshFromDatabase();
                });
    }

    /** The "..." menu: leave the open group (or delete it, for its owner), after a confirmation. */
    @FXML
    private void handleLeaveGroup() {
        hideAllFloatingMenus();
        if (activeConversation == null || activeConversation.leaveLabel(false) == null) return;
        long id = activeConversation.id();
        boolean owner = "OWNER".equals(session.conversations().myRole(id));
        showConfirmModal(owner ? "Delete this group?" : "Leave this group?",
                owner ? "The group and its messages will be removed for every member. This cannot be undone."
                        : "Its messages are deleted from this device and you need a new invite code to come back.",
                () -> {
                    if (!session.online()) {
                        showErrorModal("You are offline", "Log in again once the server is reachable.");
                        return;
                    }
                    Task<Void> task = new Task<>() {
                        @Override
                        protected Void call() throws Exception {
                            if (owner) session.groups().delete(id);
                            else session.groups().leave(id);
                            return null;
                        }
                    };
                    task.setOnSucceeded(e -> refreshFromDatabase());
                    task.setOnFailed(e -> showErrorModal(owner ? "Could not delete the group" : "Could not leave the group",
                            describe(task.getException())));
                    startBackground(task, "leave-group");
                });
    }

    /** A round avatar from the person's own picture when we have it, otherwise from the default image. */
    private ImageView createCircularAvatar(byte[] picture, String defaultResource, double size) {
        ImageView imageView = createCircularAvatar(defaultResource, size);
        if (picture != null) {
            Image image = pictures.bytes(picture);
            if (!image.isError()) {
                imageView.setImage(image);
            }
        }
        return imageView;
    }

    /** Somebody's picture: ours from the account, anybody else's from the contacts. */
    private byte[] pictureOf(long userId) {
        if (userId == session.userId()) {
            AccountDao.Avatar own = session.account().avatar();
            return own == null ? null : own.getImage();
        }
        return session.contacts().avatarImage(userId);
    }

    private ImageView createCircularAvatar(String resourcePath, double size) {
        ImageView imageView = new ImageView();
        imageView.setFitHeight(size);
        imageView.setFitWidth(size);
        imageView.setPickOnBounds(true);
        imageView.setPreserveRatio(true);
        imageView.setImage(pictures.resource(resourcePath));
        Circle clip = new Circle(size / 2.0, size / 2.0, size / 2.0);
        imageView.setClip(clip);
        return imageView;
    }

    @FXML
    private void openCreateGroupModal() {
        hideAllFloatingMenus();
        showModal("group_create.view.fxml");
    }

    @FXML
    private void openUserSettingsModal() {
        hideAllFloatingMenus();
        showModal("settings_user.view.fxml");
    }

    @FXML
    private void openGroupSettingsModal() {
        hideAllFloatingMenus();
        if (activeConversation != null && activeConversation.hasSettings()) {
            showGroupSettingsModal(activeConversation);
        } else {
            showModal("settings_group.view.fxml");
        }
    }

    public void showModal(String fxmlFileName) {
        try {
            String path = "/com/vgu/client/ui/views/settings/" + fxmlFileName;
            java.net.URL resourceUrl = getClass().getResource(path);
            if (resourceUrl == null) {
                System.err.println("The FXML file can't be found: " + path);
                return;
            }

            FXMLLoader loader = new FXMLLoader(resourceUrl);
            currentOverlay = loader.load();

            Object controller = loader.getController();
            if (controller instanceof Handling) {
                Handling baseController = (Handling) controller;
                baseController.setOnCloseCallback(() -> closeOverlay());
            }

            AnchorPane.setTopAnchor(currentOverlay, 0.0);
            AnchorPane.setBottomAnchor(currentOverlay, 0.0);
            AnchorPane.setLeftAnchor(currentOverlay, 0.0);
            AnchorPane.setRightAnchor(currentOverlay, 0.0);

            mainSplitPane.setEffect(new GaussianBlur(12.0));

            if (!rootPane.getChildren().contains(currentOverlay)) {
                currentOverlay.setOpacity(0);
                rootPane.getChildren().add(currentOverlay);

                FadeTransition fadeIn = new FadeTransition(Duration.millis(180), currentOverlay);
                fadeIn.setFromValue(0.0);
                fadeIn.setToValue(1.0);
                fadeIn.play();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void closeOverlay() {
        if (currentOverlay != null && rootPane.getChildren().contains(currentOverlay)) {
            FadeTransition fadeOut = new FadeTransition(Duration.millis(150), currentOverlay);
            fadeOut.setFromValue(1.0);
            fadeOut.setToValue(0.0);
            fadeOut.setOnFinished(e -> {
                rootPane.getChildren().remove(currentOverlay);
                mainSplitPane.setEffect(null);
                refreshFromDatabase(); // a group may have been created, joined or renamed in that window
            });
            fadeOut.play();
        }
    }

    private void showGroupSettingsModal(ConversationItem group) {
        try {
            String path = "/com/vgu/client/ui/views/settings/settings_group.view.fxml";
            java.net.URL resourceUrl = getClass().getResource(path);
            if (resourceUrl == null) return;

            FXMLLoader loader = new FXMLLoader(resourceUrl);
            currentOverlay = loader.load();

            Object controller = loader.getController();
            if (controller instanceof Handling) {
                Handling baseController = (Handling) controller;
                baseController.setOnCloseCallback(() -> closeOverlay());
            }
            if (controller instanceof Settings_group groupController) {
                groupController.setTargetGroup(group);
            }

            AnchorPane.setTopAnchor(currentOverlay, 0.0);
            AnchorPane.setBottomAnchor(currentOverlay, 0.0);
            AnchorPane.setLeftAnchor(currentOverlay, 0.0);
            AnchorPane.setRightAnchor(currentOverlay, 0.0);

            mainSplitPane.setEffect(new GaussianBlur(12.0));

            if (!rootPane.getChildren().contains(currentOverlay)) {
                currentOverlay.setOpacity(0);
                rootPane.getChildren().add(currentOverlay);

                FadeTransition fadeIn = new FadeTransition(Duration.millis(180), currentOverlay);
                fadeIn.setFromValue(0.0);
                fadeIn.setToValue(1.0);
                fadeIn.play();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void showConfirmModal(String message, String subtext, Runnable onConfirm) {
        hideAllFloatingMenus();
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/vgu/client/ui/views/settings/warning.view.fxml"));
            currentOverlay = loader.load();
            if (loader.getController() instanceof Warning) {
                Warning warning = (Warning) loader.getController();
                warning.setupAsConfirm(message, subtext, onConfirm);
                warning.setOnCloseCallback(() -> closeOverlay());
            }
            AnchorPane.setTopAnchor(currentOverlay, 0.0);
            AnchorPane.setBottomAnchor(currentOverlay, 0.0);
            AnchorPane.setLeftAnchor(currentOverlay, 0.0);
            AnchorPane.setRightAnchor(currentOverlay, 0.0);
            mainSplitPane.setEffect(new GaussianBlur(12.0));
            rootPane.getChildren().add(currentOverlay);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void showErrorModal(String errorMessage, String subtext) {
        hideAllFloatingMenus();
        try {
            String path = "/com/vgu/client/ui/views/settings/warning.view.fxml";
            FXMLLoader loader = new FXMLLoader(getClass().getResource(path));
            currentOverlay = loader.load();

            if (loader.getController() instanceof Warning) {
                Warning warningController = (Warning) loader.getController();
                warningController.setupAsError(errorMessage, subtext);
                warningController.setOnCloseCallback(() -> closeOverlay());
            }

            AnchorPane.setTopAnchor(currentOverlay, 0.0);
            AnchorPane.setBottomAnchor(currentOverlay, 0.0);
            AnchorPane.setLeftAnchor(currentOverlay, 0.0);
            AnchorPane.setRightAnchor(currentOverlay, 0.0);

            mainSplitPane.setEffect(new GaussianBlur(12.0));
            rootPane.getChildren().add(currentOverlay);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}