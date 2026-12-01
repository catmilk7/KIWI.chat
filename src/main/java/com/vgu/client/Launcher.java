package com.vgu.client;

/**
 * Entry point of the packaged app. It does not extend {@code Application}, so JavaFX can be loaded
 * from the classpath; starting {@link Main} directly would fail with "JavaFX runtime components are missing".
 */
public class Launcher {
    public static void main(String[] args) {
        Main.main(args);
    }
}
