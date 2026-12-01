package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.game.relay.ColorRelay;

record RelayLayout(int width, int height, boolean setup) {
    RelayLayout(int width, int height) { this(width, height, false); }
    static final int CARD_WIDTH = 31;
    static final int CARD_STEP = 35;
    static final int PROMPT_WIDTH = 62;

    record Hit(int x, int y, int width, int height) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseY >= y && mouseX < x + width && mouseY < y + height;
        }
    }

    int y(int row) { return setup ? row : row * height / 216; }
    int footerTop() { return height - 80; }
    int handTop() { return y(144); }
    int selectionStatusY() { return y(192) - 10; }
    int handCardHeight() { return selectionStatusY() - 3 - handTop(); }
    int handCapacity() { return Math.max(1, (width - 64) / CARD_STEP); }
    int firstCardX(int visible) { return (width - (visible - 1) * CARD_STEP - CARD_WIDTH) / 2; }
    int bayX() { return width - 158; }
    Hit prompt(int position) {
        int column = position % ColorRelay.PROMPT_COLUMNS;
        int row = position / ColorRelay.PROMPT_COLUMNS;
        int x = 4 + column / 16 * 74 + column % 16 * 8 / 15;
        int y = 76 + row / 16 * 19 + row % 16 * 3 / 15;
        return new Hit(bayX() + x, y(y), PROMPT_WIDTH, y(13));
    }
}
