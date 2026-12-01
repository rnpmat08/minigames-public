package io.github.rnpmat08.minigames.client.screen;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.lwjgl.glfw.GLFW;

/** Clicks the embedded table music panel through its host screen, as the mouse would. */
public final class MusicPanelFixture {
    private static final int ROW = 12;

    private MusicPanelFixture() { }

    private static TableMusicPanel panel(Minecraft client) {
        if (client.screen instanceof MusicTableScreen<?> host && host.musicPanel() != null) return host.musicPanel();
        throw new AssertionError("The music panel is not open: " + client.screen);
    }

    /** The widget whose message starts with {@code label}. Symbol buttons carry theirs as a tooltip. */
    public static AbstractWidget widget(Minecraft client, String label) {
        return panel(client).children().stream().filter(child -> child instanceof AbstractWidget widget && widget.visible
                        && widget != panel(client).trackList() && widget.getMessage().getString().startsWith(label))
                .map(child -> (AbstractWidget) child).findFirst()
                .orElseThrow(() -> new AssertionError("No music control: " + label));
    }

    public static void press(Minecraft client, String label) {
        press(client, label, 0.5);
    }

    public static void press(Minecraft client, String label, double fraction) {
        var widget = widget(client, label);
        if (!widget.active) throw new AssertionError("Music control is disabled: " + label);
        click(client, widget.getX() + widget.getWidth() * fraction, widget.getY() + widget.getHeight() / 2.0);
    }

    /** Clicks a visible row. {@code symbol} 0 is its rightmost symbol and -1 is the row itself. */
    public static void row(Minecraft client, int index, int symbol) {
        var list = panel(client).trackList();
        double x = symbol < 0 ? list.getX() + 20 : list.getRight() - 9 - symbol * 13;
        click(client, x, list.getY() + index * ROW + ROW / 2.0);
    }

    public static void focusList(Minecraft client) {
        panel(client).setFocused(panel(client).trackList());
    }

    public static List<String> rows(Minecraft client) {
        return panel(client).rowTexts();
    }

    private static void click(Minecraft client, double x, double y) {
        var event = new MouseButtonEvent(x, y, new MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_LEFT, 0));
        client.screen.mouseClicked(event, false);
        client.screen.mouseReleased(event);
    }
}
