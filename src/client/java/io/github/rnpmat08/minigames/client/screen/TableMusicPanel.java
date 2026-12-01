package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.client.music.ClientMusic;
import io.github.rnpmat08.minigames.client.music.LocalAudioTransport.State;
import io.github.rnpmat08.minigames.client.music.MusicPlayer;
import io.github.rnpmat08.minigames.client.music.MusicPlayer.View;
import io.github.rnpmat08.minigames.client.music.MusicPreferences.Repeat;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Playlist;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Song;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.DoubleConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Embedded controls. The actual container screen and its menu stay active. */
final class TableMusicPanel extends Screen {
    static final int WIDTH = 180;
    private static final int HEIGHT = 196;
    /** Leaves Color Relay's top row, with CATCH!, reachable above the panel. */
    private static final int TABLE_HEADER = 26;
    private static final int ROW = 12;
    private static final int ROWS = 5;
    private static final int INK = 0xffffffff;
    private static final int MUTED = 0xffb8b8b8;
    private static final int DIM = 0xff707070;
    private static final int ACCENT = 0xff7fd4a0;
    private static final int WARNING = 0xffffc266;

    private enum Mode { SONGS, UP_NEXT, PLAYLISTS }

    /** One list line. {@code queued} is set only in Up next. */
    private record Row(UUID id, long queued, String text, boolean current) {}

    private final Runnable close;
    private Mode mode = Mode.SONGS;
    private int dockX;
    private int tableTop;
    private int x;
    private int y;
    private Button playlist;
    private IconButton previous;
    private IconButton play;
    private IconButton next;
    private IconButton shuffle;
    private IconButton repeat;
    private IconButton mute;
    private Button songsTab;
    private Button upNextTab;
    private Button clear;
    private Bar seek;
    private Bar volume;
    private TrackList list;
    private List<Row> rows = List.of();
    private int scroll;
    private int selected = -1;
    private UUID shownSong;
    private Component feedback;
    private long feedbackUntil;

    // Inputs of the cached rows. A catalog snapshot is replaced, never changed.
    private MusicCatalog.Snapshot rowsCatalog;
    private Mode rowsMode;
    private UUID rowsPlaylist;
    private UUID rowsSong;
    private boolean rowsFromUpNext;
    private List<MusicPlayer.Queued> rowsUpNext;

    TableMusicPanel(Runnable close) {
        super(label("title"));
        this.close = close;
    }

    void place(int width, int height, int tableRight, int tableTop, boolean allowDock) {
        dockX = allowDock && width - tableRight >= WIDTH + 12 ? tableRight + 6 : -1;
        this.tableTop = tableTop;
        setDragging(false);
        init(width, height);
    }

    boolean docked() {
        return dockX >= 0;
    }

    @Override
    protected void init() {
        x = docked() ? dockX : (width - WIDTH) / 2;
        int top = docked() ? tableTop : Math.max((height - HEIGHT) / 2, tableTop + TABLE_HEADER);
        y = Math.clamp(top, 0, Math.max(0, height - HEIGHT - 2));
        playlist = button("all", 8, 6, 140, 16, () -> show(mode == Mode.PLAYLISTS ? Mode.SONGS : Mode.PLAYLISTS));
        playlist.setTooltip(Tooltip.create(label("choose_playlist")));
        var closeButton = icon(MusicIcon.CLOSE, 152, 6, 20, 16, close);
        closeButton.describe(label("back"));
        seek = addRenderableWidget(new Bar(x + 8, y + 38, 164, "seek", true, fraction -> {
            var player = player();
            player.seek(Math.round(player.view().durationMillis() * fraction));
        }));
        shuffle = icon(MusicIcon.SHUFFLE, 8, 62, 24, 18, () -> player().setShuffle(!player().view().preferences().shuffle()));
        previous = icon(MusicIcon.PREVIOUS, 38, 62, 28, 18, () -> player().previous());
        play = icon(MusicIcon.PLAY, 72, 62, 36, 18, () -> {
            if (running(player().view())) player().pause();
            else player().play();
        });
        next = icon(MusicIcon.NEXT, 114, 62, 28, 18, () -> player().next());
        repeat = icon(MusicIcon.REPEAT, 148, 62, 24, 18, () -> player().setRepeat(switch (player().view().preferences().repeat()) {
            case OFF -> Repeat.ALL;
            case ALL -> Repeat.ONE;
            case ONE -> Repeat.OFF;
        }));
        mute = icon(MusicIcon.VOLUME, 8, 84, 24, 16, () -> player().setMuted(!player().view().preferences().muted()));
        volume = addRenderableWidget(new Bar(x + 38, y + 87, 104, "volume", false, fraction -> player().setVolume((float) fraction)));
        songsTab = button("songs", 8, 104, 80, 14, () -> show(Mode.SONGS));
        upNextTab = button("up_next", 92, 104, 80, 14, () -> show(Mode.UP_NEXT));
        list = addRenderableWidget(new TrackList());
        clear = button("clear", 132, 181, 40, 13, () -> player().clearUpNext());
        refresh(player().view());
        setInitialFocus(closeButton);
    }

    /** For client tests. */
    AbstractWidget trackList() {
        return list;
    }

    /** For client tests. */
    List<String> rowTexts() {
        return rows.stream().map(Row::text).toList();
    }

    private MusicPlayer player() {
        return ClientMusic.player(minecraft);
    }

    private Button button(String key, int left, int top, int buttonWidth, int buttonHeight, Runnable action) {
        return addRenderableWidget(Button.builder(label(key), ignored -> action.run())
                .bounds(x + left, y + top, buttonWidth, buttonHeight).build());
    }

    private IconButton icon(MusicIcon icon, int left, int top, int buttonWidth, int buttonHeight, Runnable action) {
        return addRenderableWidget(new IconButton(x + left, y + top, buttonWidth, buttonHeight, icon, action));
    }

    @Override
    public void onClose() {
        close.run();
    }

    private void show(Mode target) {
        mode = target;
        scroll = 0;
        selected = -1;
        refresh(player().view());
        if (target == Mode.SONGS) revealCurrent();
    }

    // ---- State ------------------------------------------------------------------------------------------

    private void refresh(View view) {
        refreshRows(view);
        var catalog = view.catalog();
        Playlist chosen = catalog == null ? null : selectedPlaylist(view);
        playlist.setMessage(Component.literal(fit(chosen == null ? label("all").getString() : name(chosen), 118)));
        playlist.active = catalog != null;
        songsTab.active = mode != Mode.SONGS;
        upNextTab.active = mode != Mode.UP_NEXT;
        upNextTab.setMessage(view.upNext().isEmpty() ? label("up_next") : label("up_next_count", view.upNext().size()));
        clear.visible = mode == Mode.UP_NEXT && !view.upNext().isEmpty();

        boolean running = running(view);
        play.icon = running ? MusicIcon.PAUSE : MusicIcon.PLAY;
        play.describe(label(running ? "pause" : "play"));
        play.active = running || view.canPlay();
        previous.describe(label("previous"));
        next.describe(label("next"));
        previous.active = next.active = view.canNavigate();
        var preferences = view.preferences();
        shuffle.describe(label(preferences.shuffle() ? "shuffle_on" : "shuffle_off"));
        shuffle.on = preferences.shuffle();
        repeat.icon = preferences.repeat() == Repeat.ONE ? MusicIcon.REPEAT_ONE : MusicIcon.REPEAT;
        repeat.describe(label("repeat_" + preferences.repeat().name().toLowerCase(Locale.ROOT)));
        repeat.on = preferences.repeat() != Repeat.OFF;
        mute.icon = preferences.muted() ? MusicIcon.MUTED : MusicIcon.VOLUME;
        mute.describe(label(preferences.muted() ? "unmute" : "mute"));
        volume.active = shuffle.active = repeat.active = mute.active = !view.loading();
        volume.reflect(preferences.volume());
        volume.setMessage(label("volume_value", Math.round(100 * preferences.volume())));
        seek.active = view.canSeek() && view.durationMillis() > 0;
        seek.reflect(view.durationMillis() > 0 ? (double) view.positionMillis() / view.durationMillis() : 0);
        seek.setMessage(label("seek_value", time(elapsed(view)), time(view.durationMillis())));
    }

    /** A dragged seek bar shows where it would land. */
    private long elapsed(View view) {
        return seek.dragging ? Math.round(seek.fraction() * view.durationMillis()) : view.positionMillis();
    }

    private void refreshRows(View view) {
        UUID song = view.song() == null ? null : view.song().id();
        UUID chosen = view.preferences().playlistId();
        if (rowsCatalog == view.catalog() && rowsMode == mode && chosen.equals(rowsPlaylist) && Objects.equals(song, rowsSong)
                && rowsFromUpNext == view.fromUpNext() && view.upNext().equals(rowsUpNext)) return;
        rowsCatalog = view.catalog();
        rowsMode = mode;
        rowsPlaylist = chosen;
        rowsSong = song;
        rowsFromUpNext = view.fromUpNext();
        rowsUpNext = view.upNext();
        var updated = new ArrayList<Row>();
        if (rowsCatalog != null) {
            Map<UUID, Song> songs = rowsCatalog.songs().stream().collect(Collectors.toMap(Song::id, Function.identity()));
            switch (mode) {
                case SONGS -> selectedPlaylist(view).songs().forEach(id -> updated.add(new Row(id, 0,
                        songs.get(id).metadata().title(), id.equals(song) && !view.fromUpNext())));
                case UP_NEXT -> view.upNext().forEach(entry -> updated.add(new Row(entry.song(), entry.id(),
                        songs.get(entry.song()).metadata().title(), false)));
                case PLAYLISTS -> {
                    updated.add(new Row(MusicCatalog.ALL_SONGS, 0, label("all").getString(), chosen.equals(MusicCatalog.ALL_SONGS)));
                    rowsCatalog.playlists().forEach(entry -> updated.add(new Row(entry.id(), 0, entry.name(), entry.id().equals(chosen))));
                }
            }
        }
        rows = List.copyOf(updated);
        selected = Math.min(selected, rows.size() - 1);
        scrollTo(scroll);
        if (song != null && !song.equals(shownSong) && mode == Mode.SONGS) revealCurrent();
        shownSong = song;
    }

    private static Playlist selectedPlaylist(View view) {
        return view.catalog().playlists().stream().filter(entry -> entry.id().equals(view.preferences().playlistId()))
                .findFirst().orElseGet(() -> view.catalog().allSongs());
    }

    private static String name(Playlist playlist) {
        return playlist.id().equals(MusicCatalog.ALL_SONGS) ? label("all").getString() : playlist.name();
    }

    private void scrollTo(int target) {
        scroll = Math.clamp(target, 0, Math.max(0, rows.size() - ROWS));
    }

    private void reveal(int index) {
        if (index < scroll) scrollTo(index);
        else if (index >= scroll + ROWS) scrollTo(index - ROWS + 1);
    }

    private void revealCurrent() {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).current()) reveal(i);
    }

    // ---- List actions -----------------------------------------------------------------------------------

    private void activate(int index) {
        if (index < 0 || index >= rows.size()) return;
        Row row = rows.get(index);
        selected = index;
        switch (mode) {
            case SONGS -> player().play(row.id());
            case PLAYLISTS -> {
                player().selectPlaylist(row.id());
                show(Mode.SONGS);
            }
            case UP_NEXT -> { }
        }
    }

    private void enqueue(int index, boolean first) {
        if (mode != Mode.SONGS || index < 0 || index >= rows.size()) return;
        boolean added = player().enqueue(rows.get(index).id(), first);
        say(label(!added ? "queue_full" : first ? "playing_next" : "queued"));
    }

    private void remove(int index) {
        if (mode == Mode.UP_NEXT && index >= 0 && index < rows.size()) player().removeQueued(rows.get(index).queued());
    }

    private void say(Component text) {
        feedback = text;
        feedbackUntil = System.nanoTime() + 2_000_000_000L;
    }

    // ---- Rendering --------------------------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        var view = player().view();
        refresh(view);
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, 0xff70543b);
        graphics.fill(x + 2, y + 2, x + WIDTH - 2, y + HEIGHT - 2, 0xff202020);
        String track = view.song() == null ? label(view.loading() ? "loading" : "idle").getString() : view.song().metadata().title();
        graphics.centeredText(font, Component.literal(fit(track, 164)), x + WIDTH / 2, y + 26, view.song() == null ? MUTED : INK);
        String total = time(view.durationMillis());
        graphics.text(font, time(elapsed(view)), x + 8, y + 51, MUTED);
        graphics.text(font, total, x + WIDTH - 8 - font.width(total), y + 51, MUTED);
        String percent = Math.round(100 * view.preferences().volume()) + "%";
        graphics.text(font, percent, x + WIDTH - 8 - font.width(percent), y + 88, view.preferences().muted() ? DIM : MUTED);
        drawFooter(graphics, view);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    private void drawFooter(GuiGraphicsExtractor graphics, View view) {
        boolean answered = feedback != null && System.nanoTime() - feedbackUntil < 0;
        String text = answered ? feedback.getString() : view.notice() != null ? view.notice()
                : mode == Mode.UP_NEXT ? label("up_next_hint").getString()
                : mode == Mode.PLAYLISTS ? label("choose_playlist").getString() : label("songs_hint").getString();
        graphics.text(font, fit(text, clear.visible ? 120 : 164), x + 8, y + 184,
                answered ? ACCENT : view.notice() != null ? WARNING : MUTED);
    }

    private String fit(String text, int pixels) {
        return font.width(text) <= pixels ? text : font.plainSubstrByWidth(text, pixels - font.width("…")) + "…";
    }

    private static boolean running(View view) {
        return view.state() == State.PLAYING || view.state() == State.PREPARING;
    }

    private static String time(long millis) {
        long seconds = Math.max(0, millis) / 1000;
        long remainder = seconds % 60;
        return (seconds / 60) + ":" + (remainder < 10 ? "0" : "") + remainder;
    }

    static Component label(String key, Object... arguments) {
        return Component.translatable("screen.minigames.table_music." + key, arguments);
    }

    // ---- Widgets ----------------------------------------------------------------------------------------

    /** A symbol button whose message is its tooltip and narration. */
    private static final class IconButton extends AbstractButton {
        private final Runnable action;
        private MusicIcon icon;
        private boolean on;

        IconButton(int x, int y, int width, int height, MusicIcon icon, Runnable action) {
            super(x, y, width, height, Component.empty());
            this.icon = icon;
            this.action = action;
        }

        void describe(Component text) {
            if (text.equals(getMessage())) return;
            setMessage(text);
            setTooltip(Tooltip.create(text));
        }

        @Override
        public void onPress(InputWithModifiers input) {
            action.run();
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            extractDefaultSprite(graphics);
            int centerX = getX() + width / 2;
            int centerY = getY() + height / 2;
            icon.draw(graphics, centerX, centerY, !active ? DIM : on ? ACCENT : INK);
            // The bar marks an enabled mode without relying on color.
            if (on) graphics.fill(centerX - 3, getBottom() - 4, centerX + 3, getBottom() - 3, ACCENT);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** A slim progress bar. Its value is in the message for narration. */
    private static final class Bar extends AbstractSliderButton {
        private final DoubleConsumer change;
        private final boolean deferDrag;
        private boolean dragging;

        Bar(int x, int y, int width, String label, boolean deferDrag, DoubleConsumer change) {
            super(x, y, width, 10, TableMusicPanel.label(label), 0);
            this.change = change;
            this.deferDrag = deferDrag;
        }

        double fraction() {
            return value;
        }

        void reflect(double fraction) {
            if (!dragging) value = Math.clamp(fraction, 0, 1);
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            int middle = getY() + height / 2;
            int knob = getX() + 4 + (int) Math.round(value * (width - 8));
            graphics.fill(getX(), middle - 2, getRight(), middle + 2, 0xff0e0e0e);
            graphics.fill(getX(), middle - 2, getRight(), middle + 1, 0xff4a4a4a);
            if (active) {
                graphics.fill(getX(), middle - 2, knob, middle + 1, isHoveredOrFocused() ? ACCENT : 0xff5fae80);
                graphics.fill(knob - 2, getY() + 1, knob + 2, getBottom() - 1, INK);
            }
            if (isFocused()) graphics.outline(getX() - 1, getY() - 1, width + 2, height + 2, canChangeValue ? ACCENT : INK);
            handleCursor(graphics);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            dragging = true;
            super.onClick(event, doubleClick);
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            if (dragging && deferDrag) change.accept(value);
            dragging = false;
            super.onRelease(event);
        }

        @Override
        protected void updateMessage() {}

        @Override
        protected void applyValue() {
            if (!deferDrag || !dragging) change.accept(value);
        }
    }

    /** Songs, Up next or playlists. Row symbols add or remove; the rest of a row plays or chooses it. */
    private final class TrackList extends AbstractWidget {
        private Component tip = Component.empty();

        TrackList() {
            super(TableMusicPanel.this.x + 8, TableMusicPanel.this.y + 120, 164, ROWS * ROW, label("songs"));
        }

        private int rowAt(double mouseY) {
            int index = scroll + (int) Math.floor((mouseY - getY()) / ROW);
            return mouseY >= getY() && mouseY < getBottom() && index < rows.size() ? index : -1;
        }

        /** The symbol under the pointer: 0 is the rightmost, -1 is the row itself. */
        private int symbolAt(double mouseX) {
            int count = mode == Mode.SONGS ? 2 : mode == Mode.UP_NEXT ? 1 : 0;
            int slot = (int) Math.floor((getRight() - 3 - mouseX) / 13);
            return slot >= 0 && slot < count ? slot : -1;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            graphics.fill(getX(), getY(), getRight(), getBottom(), 0xff141414);
            int hovered = isHovered() ? rowAt(mouseY) : -1;
            int symbol = hovered < 0 ? -1 : symbolAt(mouseX);
            if (rows.isEmpty() && rowsCatalog != null) {
                graphics.textWithWordWrap(font, label(mode == Mode.UP_NEXT ? "up_next_empty" : "songs_empty"),
                        getX() + 4, getY() + 4, width - 8, MUTED, false);
            }
            for (int i = scroll; i < Math.min(rows.size(), scroll + ROWS); i++) {
                Row row = rows.get(i);
                int top = getY() + (i - scroll) * ROW;
                if (i == selected && isFocused()) graphics.fill(getX(), top, getRight(), top + ROW, 0xff37506a);
                else if (i == hovered) graphics.fill(getX(), top, getRight(), top + ROW, 0xff303030);
                int symbols = mode == Mode.SONGS ? 2 : mode == Mode.UP_NEXT ? 1 : 0;
                int left = getX() + 3;
                if (row.current()) {
                    MusicIcon.PLAY.draw(graphics, left + 3, top + ROW / 2, ACCENT);
                    left += 11;
                }
                graphics.text(font, fit(row.text(), getRight() - 6 - symbols * 13 - left), left, top + 2,
                        row.current() ? ACCENT : INK, false);
                for (int slot = 0; slot < symbols; slot++) {
                    MusicIcon icon = mode == Mode.UP_NEXT ? MusicIcon.CLOSE : slot == 0 ? MusicIcon.ADD : MusicIcon.PLAY_NEXT;
                    icon.draw(graphics, getRight() - 9 - slot * 13, top + ROW / 2, i == hovered && slot == symbol ? ACCENT : MUTED);
                }
            }
            if (rows.size() > ROWS) {
                int thumb = Math.max(6, height * ROWS / rows.size());
                int top = getY() + (height - thumb) * scroll / (rows.size() - ROWS);
                graphics.fill(getRight() - 2, top, getRight(), top + thumb, 0xff70543b);
            }
            if (isFocused()) graphics.outline(getX() - 1, getY() - 1, width + 2, height + 2, INK);
            updateTip(hovered, symbol);
        }

        private void updateTip(int hovered, int symbol) {
            Component updated = hovered < 0 ? Component.empty() : symbol >= 0
                    ? label(mode == Mode.UP_NEXT ? "remove" : symbol == 0 ? "add_to_queue" : "play_next")
                    : Component.literal(rows.get(hovered).text());
            if (updated.equals(tip)) return;
            tip = updated;
            setTooltip(hovered < 0 ? null : Tooltip.create(tip));
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            int index = rowAt(event.y());
            if (index < 0) return;
            int symbol = symbolAt(event.x());
            selected = index;
            if (symbol < 0) activate(index);
            else if (mode == Mode.UP_NEXT) remove(index);
            else enqueue(index, symbol == 1);
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
            if (vertical == 0) return false;
            scrollTo(scroll + (vertical < 0 ? 1 : -1));
            return true;
        }

        @Override
        public void setFocused(boolean focused) {
            super.setFocused(focused);
            if (focused && selected < 0 && !rows.isEmpty()) {
                selected = 0;
                for (int i = 0; i < rows.size(); i++) if (rows.get(i).current()) selected = i;
                reveal(selected);
            }
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (!isFocused() || rows.isEmpty()) return false;
            int target = switch (event.key()) {
                case GLFW.GLFW_KEY_UP -> selected - 1;
                case GLFW.GLFW_KEY_DOWN -> selected + 1;
                case GLFW.GLFW_KEY_PAGE_UP -> selected - ROWS;
                case GLFW.GLFW_KEY_PAGE_DOWN -> selected + ROWS;
                case GLFW.GLFW_KEY_HOME -> 0;
                case GLFW.GLFW_KEY_END -> rows.size() - 1;
                default -> Integer.MIN_VALUE;
            };
            if (target != Integer.MIN_VALUE) {
                selected = Math.clamp(target, 0, rows.size() - 1);
                reveal(selected);
                return true;
            }
            switch (event.key()) {
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> activate(selected);
                case GLFW.GLFW_KEY_N -> enqueue(selected, true);
                case GLFW.GLFW_KEY_Q -> enqueue(selected, false);
                case GLFW.GLFW_KEY_DELETE -> remove(selected);
                default -> {
                    return false;
                }
            }
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            output.add(NarratedElementType.TITLE, selected >= 0 && selected < rows.size()
                    ? Component.literal(rows.get(selected).text()) : label("songs"));
            output.add(NarratedElementType.USAGE, label(mode == Mode.UP_NEXT ? "up_next_keys" : mode == Mode.SONGS ? "songs_keys" : "choose_playlist"));
        }
    }
}
