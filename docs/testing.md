# Testing

The tests use JUnit. They need no real server and no network after the libraries have been
downloaded: `FakeKiwiServer` is a small server inside the test program that stands in for
KIWI.Server.

## Run the tests

| Task | Command (on Windows use `.\gradlew.bat`) |
|---|---|
| All tests | `./gradlew test` |
| One test class | `./gradlew test --tests '*CryptoAndKeyStoreTest'` |
| Run everything again, even if nothing changed | `./gradlew clean test` |

`BUILD SUCCESSFUL` means every test passed. A full run takes a few minutes, mostly because
many RSA-3072 keys are generated. The report is in `build/reports/tests/test/index.html`.

## What is covered

| Test class | Covers |
|---|---|
| `CryptoAndKeyStoreTest` | Encrypt and decrypt, new nonce each time, tampering, wrong key, signatures, keystore |
| `AccountPasswordTest` | Password normalisation and non-ASCII passwords |
| `ChatDatabaseTest` | Encrypted local database, message order, paging, cleanup, upgrades |
| `AuthServiceTest` | Registration, login (also offline), password and username rules |
| `DirectMessagingTest` | Direct chats, tampering, removing a contact |
| `MessagingTest` | Group messages, sender keys, leaving and kicking, offline retry, rename, avatars |
| `FilesAndGroupsTest` | Encrypted files, creating and joining groups, invite codes |
| `AvatarImageTest` | Resizing and checking profile pictures |

## Manual checklist

The automatic tests do not click through the screens. Before a release, check by hand with two
accounts on two computers:

- [ ] Register and log in
- [ ] Find the other user and send messages both ways
- [ ] Type Vietnamese
- [ ] Send a file and save it on the other side
- [ ] Change a profile picture
- [ ] Create a group, join it with the invite code, then revoke the code
- [ ] Rename the group, leave it, delete it
- [ ] Open a long chat and use **Load older messages**
- [ ] Install the package on a computer without Java
