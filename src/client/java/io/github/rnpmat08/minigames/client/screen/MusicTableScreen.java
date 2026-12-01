package io.github.rnpmat08.minigames.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

/** Hosts a music panel without replacing the live minigame screen. */
abstract class MusicTableScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> {
    private TableMusicPanel music;
    private Button musicButton;
    private AbstractWidget previousFocus;

    protected MusicTableScreen(T menu, Inventory inventory, Component title, int width, int height) {
        super(menu, inventory, title, width, height);
    }

    protected final Button mountMusic(int x, int y, int tableRight, int tableTop, boolean allowDock) {
        musicButton = addRenderableWidget(Button.builder(TableMusicPanel.label("title"), ignored -> {
            previousFocus = getFocused() instanceof AbstractWidget widget ? widget : null;
            music = new TableMusicPanel(this::closeMusic);
            music.place(width, height, tableRight, tableTop, allowDock);
        }).bounds(x, y, 44, 18).build());
        if (music != null) music.place(width, height, tableRight, tableTop, allowDock);
        return musicButton;
    }

    protected final boolean musicOpen() {
        return music != null;
    }

    /** For client tests. */
    final TableMusicPanel musicPanel() {
        return music;
    }

    protected final void closeMusic() {
        if (music == null) return;
        music = null;
        setDragging(false);
        if (previousFocus != null && previousFocus.active && previousFocus.visible && children().contains(previousFocus)) {
            setInitialFocus(previousFocus);
        } else if (musicButton != null && musicButton.active && musicButton.visible) {
            setInitialFocus(musicButton);
        }
        previousFocus = null;
    }

    protected boolean showTableBehindMusic() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (music == null) {
            super.extractRenderState(graphics, mouseX, mouseY, delta);
        } else {
            if (music.docked() || showTableBehindMusic()) super.extractRenderState(graphics, -1, -1, delta);
            else extractBackground(graphics, -1, -1, delta);
            graphics.nextStratum();
            music.extractRenderState(graphics, mouseX, mouseY, delta);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (music == null) return super.keyPressed(event);
        music.keyPressed(event);
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (music == null) return super.charTyped(event);
        music.charTyped(event);
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (music == null) return super.mouseClicked(event, doubleClick);
        music.mouseClicked(event, doubleClick);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (music == null) return super.mouseReleased(event);
        if (event.button() == 0) setDragging(false);
        music.mouseReleased(event);
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double x, double y) {
        if (music == null) return super.mouseDragged(event, x, y);
        music.mouseDragged(event, x, y);
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (music == null) return super.mouseScrolled(x, y, horizontal, vertical);
        music.mouseScrolled(x, y, horizontal, vertical);
        return true;
    }
}
