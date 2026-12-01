# KIWI.chat

Desktop client for **KIWI**, a small end-to-end encrypted (E2EE) messenger built for
the "OOP with Java" course at the Vietnamese-German University. The client does all
the cryptography; the [KIWI.Server](https://github.com/CallMeQan/KIWI.Server) only relays
and stores ciphertext and public keys. This is a learning project, not a production app.

**Features:** direct and group chat, file sharing, profile pictures, finding people by
username, group invite codes, and several accounts on one computer.

**Built with:** Java 25, JavaFX, SQLite (SQLCipher) through JDBC, Gradle.

## 1. Download the source code

```bash
git clone https://github.com/catmilk7/KIWI.chat.git
cd KIWI.chat
```

Without Git: on GitHub choose **Code → Download ZIP**, unzip it and open a terminal in that folder.

## 2. Install what you need

- **JDK 25.** On Ubuntu: `sudo apt install openjdk-25-jdk`
- **Internet** for the first build. Gradle and the libraries (including JavaFX) are downloaded
  automatically.

## 3. Build and run from source

| Task | Linux / macOS | Windows |
|---|---|---|
| Start the app | `./gradlew run` | `.\gradlew.bat run` |
| Build and test | `./gradlew build` | `.\gradlew.bat build` |

If Linux or macOS says "permission denied", run `chmod +x gradlew release.sh` once.

## 4. Package the app

*Running from source* needs Java and the source code. A *package* is the finished app with Java
inside, which you can give to someone who has neither. A *release* is a version you publish for
users, normally one or more packages with a version number. Nothing here publishes anything:
both commands below only create package files on your computer.

A package must be built on the system it is for (Linux packages on Linux, Windows on Windows).

| Command | Run it on | Creates | Choose it for |
|---|---|---|---|
| `./release.sh` | Ubuntu / Debian | `dist/kiwi-chat_1.0_amd64.deb` and `dist/kiwi-linux.tar.gz` | An installable Linux app with a menu icon |
| `.\gradlew.bat packageApp` | Windows | a `.zip` in `build/dist/` | A Windows app |
| `./gradlew packageApp` | Linux | a `.tar.gz` in `build/dist/` | A simple portable Linux folder |

On Linux, first install the packaging tools: `sudo apt install openjdk-25-jdk binutils fakeroot`

## 5. Run a package

Java does not need to be installed.

**Ubuntu installer (`.deb`)**

```bash
sudo apt install ./dist/kiwi-chat_1.0_amd64.deb   # keep the ./
```

Open **kiwi** from the app menu, or run `/opt/kiwi-chat/bin/kiwi`. To remove it:
`sudo apt remove kiwi-chat`. A notice that the download is "performed unsandboxed" is harmless.

**Portable Linux folder from `release.sh`**

```bash
tar -xzf kiwi-linux.tar.gz
cd kiwi
./kiwi
```

**Packages from `packageApp`:** unpack the file, then start `KIWI.chat/bin/KIWI.chat` (Linux)
or `KIWI.chat\KIWI.chat.exe` (Windows).

## Using the app

1. **Register** a username (3-100 letters, digits or `_`) and a password (8-72 characters).
2. **Log in**, then search for another user by their exact username, or create or join a group.

Good to know:

- Your keys and chats are stored in the `.kiwi` folder of your home directory. An account works
  only on the computer that has these files, and a forgotten password cannot be recovered.
- Only one KIWI window can be open on a computer.

## Choosing the server

The app connects to `https://kiwi.vgushare.org`. To use another server, for example your own,
set `KIWI_SERVER` when you start it:

```bash
KIWI_SERVER=http://localhost:8081 ./gradlew run
```

```powershell
$env:KIWI_SERVER = "http://localhost:8081"; .\gradlew.bat run
```

Accounts belong to one server. How to run a server is described in
[KIWI.Server](https://github.com/CallMeQan/KIWI.Server).

## More documentation

| Document | Contents |
|---|---|
| [Cryptography](docs/cryptography.md) | Keys, algorithms, how messages and files are protected, limits |
| [Testing](docs/testing.md) | Running the tests, what they cover, manual checklist |
| [Project layout](docs/project-layout.md) | Folders and the MVC structure |
