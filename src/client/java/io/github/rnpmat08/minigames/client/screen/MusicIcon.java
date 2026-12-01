package io.github.rnpmat08.minigames.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Pixel transport symbols, drawn directly so they match the GUI scale and need no font glyphs. */
enum MusicIcon {
    PLAY(
            "##.....",
            "####...",
            "######.",
            "#######",
            "######.",
            "####...",
            "##....."),
    PAUSE(
            "##...##",
            "##...##",
            "##...##",
            "##...##",
            "##...##",
            "##...##",
            "##...##"),
    PREVIOUS(
            "#.....##",
            "#...####",
            "#.######",
            "########",
            "#.######",
            "#...####",
            "#.....##"),
    NEXT(
            "##.....#",
            "####...#",
            "######.#",
            "########",
            "######.#",
            "####...#",
            "##.....#"),
    SHUFFLE(
            "........#..",
            "###....###.",
            "...#..#.#..",
            "....##.....",
            "...#..#.#..",
            "###....###.",
            "........#.."),
    REPEAT(
            "......#....",
            ".########..",
            "#.....#...#",
            "#.........#",
            "#...#.....#",
            "..########.",
            "....#......"),
    REPEAT_ONE(
            "......#..#.",
            ".#######.#.",
            "#.....#.##.",
            "#........#.",
            "#...#...###",
            "..#####....",
            "....#......"),
    VOLUME(
            "...#...#.",
            "..##....#",
            "####..#.#",
            "####..#.#",
            "####..#.#",
            "..##....#",
            "...#...#."),
    MUTED(
            "...#.....",
            "..##.....",
            "####.#.#.",
            "####..#..",
            "####.#.#.",
            "..##.....",
            "...#....."),
    CLOSE(
            "#...#",
            ".#.#.",
            "..#..",
            ".#.#.",
            "#...#"),
    ADD(
            "..#..",
            "..#..",
            "#####",
            "..#..",
            "..#.."),
    PLAY_NEXT(
            "#......",
            "###....",
            "#...###",
            ".......",
            "#######",
            ".......",
            "#######");

    private final String[] rows;

    MusicIcon(String... rows) {
        this.rows = rows;
    }

    void draw(GuiGraphicsExtractor graphics, int centerX, int centerY, int color) {
        int left = centerX - rows[0].length() / 2;
        int top = centerY - rows.length / 2;
        for (int y = 0; y < rows.length; y++) {
            for (int x = 0; x < rows[y].length(); x++) {
                if (rows[y].charAt(x) != '#') continue;
                int start = x;
                while (x + 1 < rows[y].length() && rows[y].charAt(x + 1) == '#') x++;
                graphics.fill(left + start, top + y, left + x + 1, top + y + 1, color);
            }
        }
    }
}
