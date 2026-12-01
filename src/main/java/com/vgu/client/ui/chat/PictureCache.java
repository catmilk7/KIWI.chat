package com.vgu.client.ui.chat;

import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Loads each picture once, at the size the chat screen needs, and hands out the same {@link Image} again.
 * Decoding a picture is slow and takes a lot of memory, so it must not happen once per message.
 */
final class PictureCache {

    /** Pixels per side: enough for the largest avatar on the screen (75) on a high resolution display. */
    private static final int SIDE = 160;

    private final Map<String, Image> fromResources = new HashMap<>();
    /** A ByteBuffer is equal to another with the same bytes (a plain byte[] is not). */
    private final Map<ByteBuffer, Image> fromBytes = new HashMap<>();

    /** A picture shipped with the app, or null if there is no such file. */
    Image resource(String path) {
        return fromResources.computeIfAbsent(path, this::load);
    }

    /** A person's or group's own picture. Check {@link Image#isError()} before showing it. */
    Image bytes(byte[] picture) {
        return fromBytes.computeIfAbsent(ByteBuffer.wrap(picture),
                key -> new Image(new ByteArrayInputStream(picture), SIDE, SIDE, true, true));
    }

    private Image load(String path) {
        InputStream stream = getClass().getResourceAsStream(path);
        return stream == null ? null : new Image(stream, SIDE, SIDE, true, true);
    }
}
