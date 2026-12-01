package io.github.rnpmat08.minigames.client.music;

import java.util.Locale;
import java.util.OptionalLong;
import java.util.regex.Pattern;

/** Track timestamps such as 1:05, 1:05.250 or 1:02:03. */
public final class TrackTime {
    private static final Pattern TIME = Pattern.compile(
            "(?:(?:([0-9]{1,2}):)?([0-9]{1,3}):)?([0-9]{1,5})(?:[.]([0-9]{1,3}))?");

    private TrackTime() {}

    /** Milliseconds, or empty when the text is not a timestamp. */
    public static OptionalLong parse(String text) {
        var match = TIME.matcher(text.strip());
        if (!match.matches()) return OptionalLong.empty();
        long hours = match.group(1) == null ? 0 : Long.parseLong(match.group(1));
        long minutes = match.group(2) == null ? 0 : Long.parseLong(match.group(2));
        long seconds = Long.parseLong(match.group(3));
        if (match.group(1) != null && minutes > 59 || match.group(2) != null && seconds > 59) return OptionalLong.empty();
        long millis = match.group(4) == null ? 0 : Long.parseLong((match.group(4) + "00").substring(0, 3));
        return OptionalLong.of(((hours * 60 + minutes) * 60 + seconds) * 1000 + millis);
    }

    /** Exact text that parses back to the same value. Milliseconds appear only when needed. */
    public static String format(long millis) {
        long value = Math.max(0, millis);
        long seconds = value / 1000;
        String text = seconds >= 3600
                ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
        return value % 1000 == 0 ? text : text + String.format(Locale.ROOT, ".%03d", value % 1000);
    }
}
