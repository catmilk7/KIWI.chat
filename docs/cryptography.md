# Cryptography

All encryption happens in the client. The server stores ciphertext and public keys and never
receives message text, private keys or message keys.

## Keys

| Key | Type | Where it lives | Used for |
|---|---|---|---|
| Encryption key pair | RSA-3072 | keystore; public half also on the server | Receiving message keys |
| Signing key pair | RSA-3072 | keystore; public half also on the server | Proving who sent something |
| Database key | 256-bit random | keystore | Opening the local chat database |
| Message / sender / file keys | AES-256 | encrypted database or inside encrypted messages | Encrypting content |

The private halves never leave the user's computer.

## Algorithms

| Purpose | Algorithm |
|---|---|
| Content | AES-256-GCM, fresh random 96-bit nonce each time, 128-bit tag |
| Wrapping an AES key for a recipient | RSA-OAEP (SHA-256, MGF1-SHA-256) |
| Signatures | RSA-PSS (SHA-256, MGF1-SHA-256, 32-byte salt) |
| Keys on disk | PKCS#12 keystore protected by the account password |
| Local database | SQLite encrypted with SQLCipher |
| Non-ASCII passwords for the keystore | PBKDF2-HMAC-SHA256, 310,000 iterations |

## Direct messages

1. A new AES key is made for **every message**.
2. The sender's name and the text (and where to find the sender's avatar) are encrypted with it.
3. The AES key is wrapped twice with RSA-OAEP: for the recipient, and for the sender, who can
   then read their own history after a sync.
4. The sender signs the result.

## Group messages (sender keys)

1. Each member has their own AES **sender key** for the current *epoch*.
2. The first time, the sender key is sent to every other member in a *sender key package*:
   encrypted, wrapped for that one member and signed. The package also carries the sender's
   username, the group name, the group's meta key and the avatar reference.
3. Later messages are encrypted once with the sender key and signed.
4. When the membership changes, a new epoch starts and new sender keys are made.

The **group name** is encrypted with a *meta key* that members hold, so the server stores it
without being able to read it. Only the owner can rename a group.

## Tamper protection

The message type, conversation, sender, recipient, epoch and message id are bound to each message
as *additional authenticated data* (AAD) and are covered by the signature. A changed message, or
one copied into another place, fails verification and is shown as unreadable. Signed parts are
length-prefixed, so they cannot be split differently.

## Files and avatars

Each upload gets a new AES key. The server receives `nonce + ciphertext`. The file id and key
travel only inside encrypted messages, so only the people in the conversation can open the file.

## Passwords

- The password is normalised (Unicode NFC), so the same visible password matches on any keyboard.
- It is sent to the server over HTTPS to log in. The server stores only a hash.
- The same password protects the local keystore.

## Limitations

- **Public keys are trusted as the server delivers them.** There are no safety numbers to compare,
  so a dishonest server could swap a key the first time it is fetched.
- **No forward secrecy.** Message keys are wrapped with long-term RSA keys, so someone who steals
  a private key and has the stored ciphertext could read old messages.
- **Metadata is visible.** The server knows who talks to whom, when, and how large messages are.
- The server receives the password at login, and that password also protects the local keystore
  (the keystore file itself is never sent).

## Main classes (`com.vgu.client.model`)

| Class | Role |
|---|---|
| `crypto.CryptoService` / `AESCryptoService` | Make keys, encrypt, decrypt, wrap and unwrap keys |
| `crypto.SignatureService` / `RsaPssSignatureService` | Sign and verify |
| `crypto.IdentityKeyPair` | The user's two key pairs, saved to and loaded from the keystore |
| `crypto.KeyCodec` | RSA key generation and Base64 conversion |
| `crypto.Sealed` | Result of encryption: nonce and ciphertext |
| `service.MessageCrypto` | Builds and opens messages and sender key packages |
| `service.FileService` | Encrypted file upload and download |
| `storage.SecureKeyStore` / `Pkcs12KeyStore` | Store secret bytes in a `.p12` file |
| `storage.AccountPassword` | Password normalisation |

The rest of the app depends on the interfaces (`CryptoService`, `SignatureService`,
`SecureKeyStore`), so an implementation can be replaced without touching chat logic.
