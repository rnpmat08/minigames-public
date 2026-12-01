package io.github.rnpmat08.minigames.client.poker;

import java.nio.file.Path;
import java.util.function.Supplier;

/** Supplies the result of the OS prompt without opening it in unattended tests. */
public final class SkinPickerFixture {
    private SkinPickerFixture() { }

    public static void select(Path path, Runnable click) {
        try {
            var selection = SkinFilePicker.class.getDeclaredField("selection");
            selection.setAccessible(true);
            Object original = selection.get(null);
            selection.set(null, (Supplier<Path>) () -> path);
            try {
                click.run();
            } finally {
                selection.set(null, original);
            }
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Could not install a native picker fixture", error);
        }
    }
}
