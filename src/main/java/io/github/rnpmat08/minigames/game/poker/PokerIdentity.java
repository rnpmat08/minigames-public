package io.github.rnpmat08.minigames.game.poker;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** A cosmetic seat label and a content digest, independent of the engine's seat index. */
public record PokerIdentity(String name, String skin, boolean slim) {
    public static final int NAME_LIMIT = 16;
    public static final int SKIN_KEY_LENGTH = 64;
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N} _'\\-]*");
    private static final Pattern NON_NAME = Pattern.compile("[^\\p{L}\\p{N} _'\\-]+");
    private static final Pattern SKIN_KEY = Pattern.compile("[a-f0-9]{64}");

    public PokerIdentity {
        name = name.strip();
        if (!validName(name)) name = "";
        if (!SKIN_KEY.matcher(skin).matches()) skin = "";
        if (skin.isEmpty()) slim = false;
    }

    public static boolean validName(String name) {
        return name.length() <= NAME_LIMIT && NAME.matcher(name).matches();
    }

    public static List<String> setupNames(List<String> edited, List<String> skinLabels) {
        var used = new HashSet<String>();
        used.add("you");
        for (String name : edited) if (!name.isBlank()) used.add(name.strip().toLowerCase(Locale.ROOT));
        var names = new ArrayList<String>(edited.size());
        for (int seat = 0; seat < edited.size(); seat++) {
            String name = edited.get(seat);
            if (name.isBlank()) {
                String base = NON_NAME.matcher(skinLabels.get(seat)).replaceAll(" ").strip();
                if (base.isEmpty()) base = "Bot " + (seat + 1);
                name = trimName(base, NAME_LIMIT);
                for (int index = 2; !used.add(name.toLowerCase(Locale.ROOT)); index++) {
                    String suffix = " " + index;
                    name = trimName(base, NAME_LIMIT - suffix.length()) + suffix;
                }
            }
            names.add(name);
        }
        return List.copyOf(names);
    }

    private static String trimName(String name, int limit) {
        int end = Math.min(name.length(), limit);
        if (end < name.length() && Character.isHighSurrogate(name.charAt(end - 1))) end--;
        return name.substring(0, end).stripTrailing();
    }

    public static List<PokerIdentity> seats(int count, List<PokerIdentity> choices) {
        if (count < 1 || count > 3) throw new IllegalArgumentException("Invalid bot count");
        var result = new ArrayList<PokerIdentity>(count);
        var used = new HashSet<String>();
        used.add("you");
        for (int i = 0; i < count; i++) {
            PokerIdentity choice = i < choices.size() ? choices.get(i) : new PokerIdentity("", "", false);
            String name = choice.name;
            if (name.isEmpty() || !used.add(name.toLowerCase(Locale.ROOT))) {
                String fallback = "Bot " + (i + 1);
                name = fallback;
                for (int suffix = 2; !used.add(name.toLowerCase(Locale.ROOT)); suffix++) {
                    name = fallback + "-" + suffix;
                }
            }
            result.add(new PokerIdentity(name, choice.skin, choice.slim));
        }
        return List.copyOf(result);
    }
}
