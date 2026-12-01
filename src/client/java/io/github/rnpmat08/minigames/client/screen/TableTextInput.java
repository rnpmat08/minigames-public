package io.github.rnpmat08.minigames.client.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.KeyEvent;

final class TableTextInput {
    private TableTextInput() { }

    static boolean handle(Minecraft client, GuiEventListener focused, KeyEvent event) {
        if (!(focused instanceof EditBox field) || !field.visible || !field.active) return false;
        return field.keyPressed(event) || client.options.keyInventory.matches(event);
    }
}
