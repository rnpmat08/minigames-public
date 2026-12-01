package io.github.rnpmat08.minigames.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

final class PokerSkinActionButton extends Button {
    private static final String[] PENCIL = {
            ".......##.", "......####", ".....##.##", "....##.##.", "...##.##..",
            "..##.##...", ".##.##....", "#####.....", "####......", "##........"
    };
    private static final String[] TRASH = {
            "...####...", "..######..", "##########", ".########.", ".##.##.##.",
            ".##.##.##.", ".##.##.##.", ".##.##.##.", ".########.", "..######.."
    };
    private final String[] icon;

    PokerSkinActionButton(int x, int y, boolean delete, OnPress action) {
        super(x, y, 18, 18, Component.literal(delete ? "Delete skin" : "Edit skin details"), action, DEFAULT_NARRATION);
        icon = delete ? TRASH : PENCIL;
        setTooltip(Tooltip.create(getMessage()));
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        extractDefaultSprite(graphics);
        int x = getX() + 4, y = getY() + 4;
        int color = active ? 0xfff5f1e4 : 0xff989898;
        for (int row = 0; row < icon.length; row++) {
            for (int column = 0; column < icon[row].length(); column++) {
                if (icon[row].charAt(column) == '#') {
                    graphics.fill(x + column, y + row, x + column + 1, y + row + 1, color);
                }
            }
        }
    }
}
