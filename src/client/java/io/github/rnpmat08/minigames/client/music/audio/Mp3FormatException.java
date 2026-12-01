package io.github.rnpmat08.minigames.client.music.audio;

import java.io.IOException;

/** The file is readable but is not an MP3 this backend accepts. Messages are safe to show to the player. */
public final class Mp3FormatException extends IOException {
    public Mp3FormatException(String message) {
        super(message);
    }
}
