# Project layout

The client follows **MVC**: the *model* holds the data and logic, the *views* describe the
screens, and the *controllers* react to what the user does.

```
src/main/java/com/vgu/client/
  Main.java                    JavaFX entry point (loads fonts, theme, login screen)
  Launcher.java                entry point of the packaged app (calls Main)
  ui/                          the "C" of MVC: the screen controllers
    auth/                      login and register screen
    chat/                      main chat screen and its picture cache
    settings/                  user and group settings, confirm/error dialogs
    SceneNavigator, QuoteRotator
  model/                       the "M" of MVC: everything that is not a screen
    data/                      Message, MessageContent, ConversationItem and their subclasses
    service/                   AuthService, Session, MessagingService, GroupService, FileService, MessageCrypto
    crypto/                    encryption, signatures, identity keys
    network/                   REST client (ServerApi), realtime client, DTOs
    storage/                   PKCS#12 keystore; SQLite local database and DAOs
  enums/                       ConversationType, MessageType, DeliveryStatus
src/main/resources/com/vgu/client/
  db/schema.sql                local database schema
  ui/views/                    the "V" of MVC: FXML screens (auth, chat, settings)
  ui/assets/                   part of the view: CSS, fonts, icons, images
src/test/java/                 JUnit tests (includes a fake KIWI server)
packaging/                     icons used for packaging
release.sh                     builds the Linux packages
build.gradle.kts               libraries and build tasks
```

How a sent message travels: **view** (the button) → **controller** (`Chat`) → **model**
(`Session` stores it, `MessagingService` and `MessageCrypto` encrypt it, `ServerApi` sends it)
→ server.
