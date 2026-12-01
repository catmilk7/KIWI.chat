package com.vgu.client.model.service;

import com.vgu.client.model.network.ApiException;
import com.vgu.client.model.network.Dto;
import com.vgu.client.model.network.ServerApi;
import com.vgu.client.model.crypto.CryptoService;
import com.vgu.client.model.crypto.Sealed;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;

/**
 * Uploads and downloads files the way the server expects: the server only ever sees an
 * encrypted blob. The blob is {@code 12-byte nonce || AES-256-GCM ciphertext}, encrypted with a
 * fresh random key. The file id and the key are the secret you must hand to the recipient (inside
 * an encrypted FILE_KEY message) or keep yourself (your own avatar).
 */
public final class FileService {

    /** What it takes to fetch and read a file again. Treat as a secret. */
    public static final class FileRef {
        private final long fileId;
        private final String keyBase64;

        public FileRef(long fileId, String keyBase64) {
            this.fileId = fileId;
            this.keyBase64 = keyBase64;
        }

        public long getFileId() {
            return fileId;
        }

        public String getKeyBase64() {
            return keyBase64;
        }
    }

    private static final int NONCE_BYTES = 12;

    private final ServerApi api;
    private final CryptoService crypto;

    public FileService(ServerApi api, CryptoService crypto) {
        this.api = api;
        this.crypto = crypto;
    }

    public FileRef upload(byte[] plaintext) throws ApiException {
        SecretKey key = crypto.generateAesKey();
        Sealed sealed = crypto.encrypt(key, plaintext, null);

        byte[] blob = new byte[sealed.getIv().length + sealed.getCiphertext().length];
        System.arraycopy(sealed.getIv(), 0, blob, 0, sealed.getIv().length);
        System.arraycopy(sealed.getCiphertext(), 0, blob, sealed.getIv().length, sealed.getCiphertext().length);

        Dto.DeliveryToken token = api.mintUploadToken();
        Dto.FileUpload uploaded = api.uploadFile(token.getToken(), blob);
        return new FileRef(uploaded.getFileId(), Base64.getEncoder().encodeToString(key.getEncoded()));
    }

    public byte[] download(FileRef ref) throws ApiException {
        byte[] blob = api.downloadFile(ref.getFileId());
        if (blob.length <= NONCE_BYTES) {
            throw new ApiException(200, "The downloaded file is too short to be valid");
        }
        byte[] iv = java.util.Arrays.copyOfRange(blob, 0, NONCE_BYTES);
        byte[] ciphertext = java.util.Arrays.copyOfRange(blob, NONCE_BYTES, blob.length);
        SecretKey key = new SecretKeySpec(Base64.getDecoder().decode(ref.getKeyBase64()), "AES");
        return crypto.decrypt(key, new Sealed(iv, ciphertext), null);
    }
}
