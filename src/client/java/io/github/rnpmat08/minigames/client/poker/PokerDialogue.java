package io.github.rnpmat08.minigames.client.poker;

import io.github.rnpmat08.minigames.Minigames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import net.minecraft.client.Minecraft;

public final class PokerDialogue {
    private static boolean enabled;
    private static boolean loaded;
    private PokerDialogue() { }

    public static boolean enabled(Minecraft client) {
        if (!loaded) {
            loaded = true;
            try {
                var path = preference(client);
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                        enabled = "on".equals(new String(input.readNBytes(8), java.nio.charset.StandardCharsets.US_ASCII).strip());
                    }
                }
            } catch (IOException inaccessible) {
                Minigames.LOGGER.warn("Could not read poker dialogue preference", inaccessible);
            }
        }
        return enabled;
    }

    public static void toggle(Minecraft client) {
        enabled = !enabled(client);
        try {
            Files.writeString(preference(client), enabled ? "on\n" : "off\n", LinkOption.NOFOLLOW_LINKS,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        } catch (IOException inaccessible) {
            Minigames.LOGGER.warn("Could not save poker dialogue preference", inaccessible);
        }
    }

    private static Path preference(Minecraft client) {
        return client.gameDirectory.toPath().resolve("minigames-poker-dialogue.txt");
    }

}
