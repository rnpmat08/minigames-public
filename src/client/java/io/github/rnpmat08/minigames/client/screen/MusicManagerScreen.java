package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.client.music.ClientMusic;
import io.github.rnpmat08.minigames.client.music.LocalAudioTransport.State;
import io.github.rnpmat08.minigames.client.music.MusicFilePicker;
import io.github.rnpmat08.minigames.client.music.MusicPlayer;
import io.github.rnpmat08.minigames.client.music.TrackTime;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Playlist;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Range;
import io.github.rnpmat08.minigames.client.music.catalog.MusicCatalog.Song;
import io.github.rnpmat08.minigames.menu.MusicManagerMenu;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

/**
 * The Music Manager: import, browse, edit and preview local songs and maintain custom playlists.
 * Everything here is client-local. All catalog changes go through {@link MusicPlayer#editLibrary}, which
 * serializes them and publishes each committed catalog; this screen only renders the latest snapshot.
 * Asynchronous results are ignored once the manager menu has ended, so a late picker or edit cannot act on a
 * replaced screen.
 */
public final class MusicManagerScreen extends AbstractContainerScreen<MusicManagerMenu> {
    /** Narrow layouts show one region at a time. */
    public enum View { SONGS, PLAYLISTS, DETAILS }

    private enum Naming { NONE, CREATE, RENAME }

    private static final int ROW = 12;
    private static final int WIDE = 440;
    private static final int PANEL = 0xff1f2a33;
    private static final int BORDER = 0xff5a7184;
    private static final int INSET = 0xff151d24;
    private static final int SELECTED = 0xff35506a;
    private static final int INK = 0xffe8eef2;
    private static final int MUTED = 0xff9fb0bd;
    private static final int GOLD = 0xffffd46b;
    private static final int ERROR = 0xffff8a80;
    private static final int GOOD = 0xff9be59b;

    private record Rect(int x, int y, int w, int h) {
        int right() { return x + w; }
        int bottom() { return y + h; }
        boolean contains(double px, double py) { return px >= x && py >= y && px < x + w && py < y + h; }
    }

    private MusicPlayer music;
    private MusicCatalog.Snapshot shown;
    /** Songs by ID for the shown catalog, so per-frame row painting stays linear in visible songs. */
    private java.util.Map<UUID, Song> songIndex = java.util.Map.of();
    private MusicCatalog.Snapshot checked;
    private Set<UUID> missing = Set.of();
    private UUID playlistId = MusicCatalog.ALL_SONGS;
    private UUID songId;
    private UUID draftSong;
    private String titleDraft = "", artistDraft = "", tagsDraft = "", search = "", nameDraft = "";
    private View view = View.SONGS;
    private Naming naming = Naming.NONE;
    private boolean choosingPlaylist;
    private boolean trimming;
    /** Songs shows the library songs that are not yet in the selected playlist. */
    private boolean adding;
    private String trimStart = "", trimEnd = "";
    private int songScroll, playlistScroll, pickerScroll, busy;
    private CompletableFuture<Path> pick;
    private boolean importing;
    private Component message = Component.empty();
    private int messageColor = MUTED;

    // Layout, recomputed on each init.
    private int panelW, panelH;
    private boolean wide;
    private Rect playlistsRect, songsRect, detailsRect;
    private Rect playlistList, songList;
    private Button previewButton;
    private EditBox searchBox;

    public MusicManagerScreen(MusicManagerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 320, 228);
    }

    @Override
    protected void init() {
        super.init();
        // The superclass dimensions are final; this slot-free menu uses its own responsive panel.
        music = ClientMusic.player(minecraft);
        panelW = Math.min(width - 12, 540);
        panelH = Math.min(height - 12, 300);
        leftPos = (width - panelW) / 2;
        topPos = (height - panelH) / 2;
        wide = panelW >= WIDE;
        syncCatalog();
        if (customPlaylist() == null) adding = false;
        layoutRegions();
        previewButton = null;
        searchBox = null;
        if (!wide) {
            int tabW = (panelW - 24) / 3;
            tab(View.SONGS, "tab.songs", 8, tabW);
            tab(View.PLAYLISTS, "tab.playlists", 12 + tabW, tabW);
            tab(View.DETAILS, "tab.details", 16 + 2 * tabW, tabW);
        }
        if (wide || view == View.PLAYLISTS) buildPlaylists();
        if (wide || view == View.SONGS) buildSongs();
        if (wide || view == View.DETAILS) buildDetails();
        updateButtons();
    }

    /** Adding songs is type, Enter, repeat. Otherwise a rebuild after keyboard input would focus a tab. */
    @Override
    protected void setInitialFocus() {
        if (adding && searchBox != null) setInitialFocus(searchBox);
        else super.setInitialFocus();
    }

    private void layoutRegions() {
        int top = wide ? 20 : 42;
        int bottom = panelH - 16;
        if (wide) {
            int playlistsW = 116;
            int detailsW = 156;
            playlistsRect = new Rect(8, top, playlistsW, bottom - top);
            detailsRect = new Rect(panelW - 8 - detailsW, top, detailsW, bottom - top);
            songsRect = new Rect(playlistsRect.right() + 6, top, detailsRect.x() - 6 - playlistsRect.right() - 6, bottom - top);
        } else {
            var full = new Rect(8, top, panelW - 16, bottom - top);
            playlistsRect = full;
            songsRect = full;
            detailsRect = full;
        }
        playlistList = new Rect(playlistsRect.x(), playlistsRect.y() + 12, playlistsRect.w(),
                Math.max(ROW, playlistsRect.h() - 12 - 48));
        int buttonRows = customPlaylist() != null && !adding ? 2 : 1;
        songList = new Rect(songsRect.x(), songsRect.y() + 20, songsRect.w(),
                Math.max(ROW, songsRect.h() - 20 - 2 - buttonRows * 22));
    }

    // ---- Widgets ----------------------------------------------------------------------------------------

    private void tab(View target, String key, int x, int w) {
        var button = button(Component.translatable(key(key)), x, 20, w, () -> {
            view = target;
            adding = false;
            closeDetailPanels();
            rebuildWidgets();
        });
        button.active = view != target;
    }

    private void buildPlaylists() {
        Rect r = playlistsRect;
        int y = r.bottom() - 44;
        if (naming != Naming.NONE) {
            var field = field(Component.translatable(key("playlist_name")), r.x(), y, r.w(), 120, nameDraft,
                    value -> nameDraft = value);
            setInitialFocus(field);
            int half = (r.w() - 4) / 2;
            button(Component.translatable(key("save_name")), r.x(), y + 22, half, this::saveName);
            button(Component.translatable(key("cancel")), r.x() + half + 4, y + 22, half, () -> {
                naming = Naming.NONE;
                rebuildWidgets();
            });
            return;
        }
        button(Component.translatable(key("create_playlist")), r.x(), y, r.w(), () -> startNaming(Naming.CREATE));
        int half = (r.w() - 4) / 2;
        button(Component.translatable(key("rename_playlist")), r.x(), y + 22, half, () -> startNaming(Naming.RENAME))
                .active = customPlaylist() != null;
        button(Component.translatable(key("delete_playlist")), r.x() + half + 4, y + 22, half, this::confirmDeletePlaylist)
                .active = customPlaylist() != null;
    }

    private void buildSongs() {
        Rect r = songsRect;
        searchBox = field(Component.translatable(key("search")), r.x(), r.y(), r.w(), 80, search, value -> {
            search = value;
            songScroll = 0;
            keepSelectionVisible();
        });
        Playlist shownList = playlist();
        if (shownList != null) {
            // The hint names the playlist being browsed, which a narrow layout otherwise hides.
            String name = shownList.id().equals(MusicCatalog.ALL_SONGS)
                    ? Component.translatable(key("all_songs")).getString() : shownList.name();
            searchBox.setHint(Component.translatable(key(adding ? "add_to" : "search_in"), name));
        }
        int y = r.bottom() - 20;
        Component importLabel = Component.translatable(key(pick != null ? "choosing_file" : importing ? "importing" : "import"));
        if (adding) {
            button(Component.translatable(key("done")), r.x(), y, r.w(), this::stopAdding);
            return;
        }
        int importW = Math.min(88, r.w());
        if (customPlaylist() == null) {
            button(importLabel, r.x(), y, importW, this::startImport).active = pick == null && !importing && writable();
            return;
        }
        int top = y - 22;
        button(importLabel, r.x(), top, importW, this::startImport).active = pick == null && !importing && writable();
        int x = r.x() + importW + 4;
        button(Component.translatable(key("add_songs")), x, top, r.right() - x, this::startAdding);
        int each = (r.w() - 8) / 3;
        button(Component.translatable(key("remove")), r.x(), y, each, this::removeFromPlaylist);
        button(Component.translatable(key("move_up")), r.x() + each + 4, y, each, () -> moveInPlaylist(-1));
        button(Component.translatable(key("move_down")), r.x() + 2 * (each + 4), y, r.w() - 2 * (each + 4), () -> moveInPlaylist(1));
    }

    private void buildDetails() {
        Rect r = detailsRect;
        Song song = song(songId);
        if (song == null) return;
        if (choosingPlaylist) {
            var custom = customPlaylists();
            int rows = Math.max(1, (r.h() - 40) / 22);
            pickerScroll = Math.clamp(pickerScroll, 0, Math.max(0, custom.size() - rows));
            for (int i = 0; i < rows && pickerScroll + i < custom.size(); i++) {
                Playlist target = custom.get(pickerScroll + i);
                var button = button(Component.literal(target.name()), r.x(), r.y() + 14 + i * 22, r.w(),
                        () -> addToPlaylist(target.id(), song.id()));
                button.active = !target.songs().contains(song.id()) && writable();
            }
            button(Component.translatable(key("cancel")), r.x(), r.bottom() - 20, r.w(), () -> {
                choosingPlaylist = false;
                rebuildWidgets();
            });
            return;
        }
        if (trimming && entry() == null) trimming = false;
        if (trimming) {
            buildTrim(r);
            return;
        }
        if (!song.id().equals(draftSong)) resetDrafts(song);
        int y = r.y() + 10;
        field(Component.translatable(key("field.title")), r.x(), y, r.w(), 120, titleDraft, value -> titleDraft = value);
        field(Component.translatable(key("field.artist")), r.x(), y + 28, r.w(), 120, artistDraft, value -> artistDraft = value);
        field(Component.translatable(key("field.tags")), r.x(), y + 56, r.w(), 240, tagsDraft, value -> tagsDraft = value);
        int buttons = r.bottom() - 42;
        int half = (r.w() - 4) / 2;
        var trim = button(Component.translatable(key("trim")), r.x(), buttons - 22, r.w(), this::startTrim);
        if (entry() == null) trim.setTooltip(Tooltip.create(Component.translatable(key("trim_needs_playlist"))));
        previewButton = button(Component.translatable(key("preview")), r.x(), buttons, half, this::togglePreview);
        button(Component.translatable(key("save_details")), r.x() + half + 4, buttons, half, this::saveDetails);
        button(Component.translatable(key("add_to_playlist")), r.x(), buttons + 22, half, () -> {
            choosingPlaylist = true;
            pickerScroll = 0;
            rebuildWidgets();
        });
        button(Component.translatable(key("delete_song")), r.x() + half + 4, buttons + 22, half, this::confirmDeleteSong);
    }

    private void buildTrim(Rect r) {
        field(Component.translatable(key("trim_start")), r.x(), r.y() + 26, r.w(), 16, trimStart, value -> trimStart = value);
        field(Component.translatable(key("trim_end")), r.x(), r.y() + 56, r.w(), 16, trimEnd, value -> trimEnd = value);
        int half = (r.w() - 4) / 2;
        int y = r.bottom() - 42;
        previewButton = button(Component.translatable(key("preview_trim")), r.x(), y, half, this::togglePreview);
        button(Component.translatable(key("save_trim")), r.x() + half + 4, y, half, this::saveTrim);
        button(Component.translatable(key("full_song")), r.x(), y + 22, half, () -> writeTrim(null));
        button(Component.translatable(key("back")), r.x() + half + 4, y + 22, half, () -> {
            trimming = false;
            rebuildWidgets();
        });
    }

    private Button button(Component label, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(label, ignored -> action.run())
                .bounds(leftPos + x, topPos + y, Math.max(16, w), 20).build());
    }

    private EditBox field(Component label, int x, int y, int w, int limit, String value, Consumer<String> responder) {
        var box = addRenderableWidget(new EditBox(font, leftPos + x, topPos + y, w, 16, label));
        box.setMaxLength(limit);
        box.setHint(label);
        box.setTextShadow(false);
        box.setValue(value);
        box.setResponder(responder);
        return box;
    }

    /** Enables actions for the current selection without rebuilding the widget tree. */
    private void updateButtons() {
        boolean canEdit = writable() && busy == 0;
        Song song = song(songId);
        for (var child : children()) {
            if (!(child instanceof Button button)) continue;
            String text = button.getMessage().getString();
            if (matches(text, "remove", "move_up", "move_down")) {
                int index = customPlaylist() == null || song == null ? -1 : customPlaylist().songs().indexOf(song.id());
                boolean move = search.isBlank();
                button.active = canEdit && index >= 0 && (matches(text, "remove")
                        || move && (matches(text, "move_up") ? index > 0 : index < customPlaylist().songs().size() - 1));
            } else if (matches(text, "save_details", "add_to_playlist", "delete_song")) {
                button.active = canEdit && song != null;
            } else if (matches(text, "trim")) {
                button.active = canEdit && entry() != null && song.format().durationMillis() > MusicCatalog.MIN_RANGE_MILLIS;
            } else if (matches(text, "save_trim", "full_song")) {
                button.active = canEdit && entry() != null;
            } else if (matches(text, "create_playlist", "add_songs")) {
                button.active = canEdit;
            }
        }
        if (previewButton != null) {
            boolean previewing = previewing(songId);
            previewButton.setMessage(Component.translatable(key(previewing ? "stop_preview" : trimming ? "preview_trim" : "preview")));
            previewButton.active = song != null && (previewing || !missing.contains(song.id()));
        }
    }

    private boolean matches(String text, String... keys) {
        for (String key : keys) if (text.equals(Component.translatable(key(key)).getString())) return true;
        return false;
    }

    // ---- State ------------------------------------------------------------------------------------------

    @Override
    protected void containerTick() {
        super.containerTick();
        music = ClientMusic.player(minecraft);
        if (syncCatalog()) {
            rebuildWidgets();
            return;
        }
        updateButtons();
    }

    /** Adopts a newly published catalog. Returns true when the screen needs new widgets. */
    private boolean syncCatalog() {
        var catalog = music.view().catalog();
        if (Objects.equals(catalog, shown)) return false;
        shown = catalog;
        songIndex = catalog == null ? java.util.Map.of() : catalog.songs().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Song::id, song -> song));
        if (catalog != null) {
            if (catalog.playlists().stream().noneMatch(list -> list.id().equals(playlistId))) playlistId = MusicCatalog.ALL_SONGS;
            if (songId != null && song(songId) == null) {
                songId = null;
                closeDetailPanels();
            }
            Song selected = song(songId);
            if (selected != null && selected.id().equals(draftSong) && !dirty(selected)) resetDrafts(selected);
            if (!Objects.equals(catalog, checked)) checkAvailability(catalog);
        }
        return true;
    }

    /** Marks songs whose managed copy is missing or changed, on the library worker. */
    private void checkAvailability(MusicCatalog.Snapshot catalog) {
        checked = catalog;
        music.editLibrary(library -> {
            var unavailable = new HashSet<UUID>();
            for (Song song : library.snapshot().songs()) {
                try {
                    library.resolveAsset(song.id());
                } catch (IOException | RuntimeException failure) {
                    unavailable.add(song.id());
                }
            }
            return Set.copyOf(unavailable);
        }).whenComplete((unavailable, failure) -> {
            if (failure == null && current()) missing = unavailable;
        });
    }

    private void resetDrafts(Song song) {
        draftSong = song.id();
        titleDraft = song.metadata().title();
        artistDraft = song.metadata().artist();
        tagsDraft = song.metadata().tags();
    }

    private boolean dirty(Song song) {
        var metadata = song.metadata();
        return !(titleDraft.equals(metadata.title()) && artistDraft.equals(metadata.artist()) && tagsDraft.equals(metadata.tags()));
    }

    /** True while this screen's manager menu is still the player's open menu. */
    private boolean current() {
        return minecraft.player != null && minecraft.player.containerMenu == menu;
    }

    private boolean writable() {
        return shown != null && !shown.recoveryRequired();
    }

    private Song song(UUID id) {
        return id == null ? null : songIndex.get(id);
    }

    private Playlist playlist() {
        if (shown == null) return null;
        if (playlistId.equals(MusicCatalog.ALL_SONGS)) return shown.allSongs();
        for (Playlist list : shown.playlists()) if (list.id().equals(playlistId)) return list;
        return shown.allSongs();
    }

    private Playlist customPlaylist() {
        Playlist list = playlist();
        return list == null || list.id().equals(MusicCatalog.ALL_SONGS) ? null : list;
    }

    private List<Playlist> playlists() {
        if (shown == null) return List.of();
        var all = new ArrayList<Playlist>();
        all.add(shown.allSongs());
        all.addAll(shown.playlists());
        return all;
    }

    private List<Playlist> customPlaylists() {
        return shown == null ? List.of() : shown.playlists();
    }

    /** Songs of the selected playlist, in playlist order, filtered by the search text. */
    private List<Song> visibleSongs() {
        Playlist list = playlist();
        if (list == null) return List.of();
        String needle = search.strip().toLowerCase(Locale.ROOT);
        var songs = new ArrayList<Song>();
        for (UUID id : adding ? shown.allSongs().songs() : list.songs()) {
            Song song = song(id);
            if (song == null || adding && list.songs().contains(id)) continue;
            var metadata = song.metadata();
            if (needle.isEmpty() || (metadata.title() + "\n" + metadata.artist() + "\n" + metadata.tags())
                    .toLowerCase(Locale.ROOT).contains(needle)) songs.add(song);
        }
        return songs;
    }

    private boolean previewing(UUID id) {
        var current = music.view();
        return id != null && current.song() != null && current.song().id().equals(id)
                && (current.state() == State.PREPARING || current.state() == State.PLAYING || current.state() == State.PAUSED);
    }

    // ---- Actions ----------------------------------------------------------------------------------------

    /** Selects a song by ID, as a click on its row would. */
    public void selectSong(UUID id) {
        if (Objects.equals(id, songId)) return;
        songId = song(id) == null ? null : id;
        closeDetailPanels();
        keepSelectionVisible();
        rebuildWidgets();
    }

    /** Selects a playlist by ID (All Songs is {@link MusicCatalog#ALL_SONGS}), as a click on its row would. */
    public void selectPlaylist(UUID id) {
        if (shown == null || id.equals(playlistId)) return;
        if (playlists().stream().noneMatch(list -> list.id().equals(id))) return;
        playlistId = id;
        songScroll = 0;
        naming = Naming.NONE;
        trimming = false;
        adding = false;
        rebuildWidgets();
    }

    public UUID selectedSong() {
        return songId;
    }

    public UUID selectedPlaylist() {
        return playlistId;
    }

    public List<UUID> shownSongs() {
        return visibleSongs().stream().map(Song::id).toList();
    }

    public Set<UUID> unavailableSongs() {
        return missing;
    }

    public Component message() {
        return message;
    }

    public boolean importPending() {
        return pick != null || importing;
    }

    public View view() {
        return view;
    }

    private void startImport() {
        if (pick != null || importing || !writable()) return;
        var request = MusicFilePicker.pickMp3();
        pick = request;
        say(Component.translatable(key("choosing_file")), MUTED);
        rebuildWidgets();
        request.whenCompleteAsync((path, failure) -> {
            if (pick != request) return;
            pick = null;
            if (!current()) return;
            if (failure != null) say(Component.translatable(key("picker_failed")), ERROR);
            else if (path == null) say(Component.translatable(key("import_cancelled")), MUTED);
            else importFile(path);
            rebuildWidgets();
        }, minecraft::execute);
    }

    private void importFile(Path path) {
        importing = true;
        say(Component.translatable(key("importing")), MUTED);
        music.editLibrary(library -> library.importMp3(path)).whenComplete((result, failure) -> {
            importing = false;
            if (!current()) return;
            if (failure != null) {
                fail(failure);
            } else {
                say(Component.translatable(key("import." + result.status().name().toLowerCase(Locale.ROOT)),
                        result.song().metadata().title()), GOOD);
                playlistId = MusicCatalog.ALL_SONGS;
                adding = false;
                closeDetailPanels();
                search = "";
                songId = result.song().id();
                syncCatalog();
                keepSelectionVisible();
            }
            rebuildWidgets();
        });
    }

    private void togglePreview() {
        Song song = song(songId);
        if (song == null) return;
        if (previewing(song.id())) {
            music.stop();
        } else if (trimming) {
            Range range = draftRange(song);
            if (range == null) return;
            music.preview(song.id(), range);
        } else {
            music.preview(song.id());
        }
        updateButtons();
    }

    private void closeDetailPanels() {
        choosingPlaylist = false;
        trimming = false;
    }

    /** The custom playlist whose entry for the selected song can be trimmed, or null. */
    private Playlist entry() {
        Playlist list = customPlaylist();
        return list != null && song(songId) != null && list.songs().contains(songId) ? list : null;
    }

    private Range savedRange(Song song) {
        Playlist list = customPlaylist();
        return list == null ? null : list.ranges().get(song.id());
    }

    private void startTrim() {
        Song song = song(songId);
        if (song == null || entry() == null) return;
        Range saved = savedRange(song);
        trimStart = TrackTime.format(saved == null ? 0 : saved.startMillis());
        trimEnd = TrackTime.format(saved == null ? song.format().durationMillis() : saved.endMillis());
        trimming = true;
        say(Component.empty(), MUTED);
        rebuildWidgets();
    }

    /** The typed range, or null after explaining what to correct. */
    private Range draftRange(Song song) {
        var start = TrackTime.parse(trimStart);
        var end = TrackTime.parse(trimEnd);
        long duration = song.format().durationMillis();
        String problem = start.isEmpty() || end.isEmpty() ? "trim_invalid"
                : end.getAsLong() > duration ? "trim_past_end"
                : end.getAsLong() - start.getAsLong() < MusicCatalog.MIN_RANGE_MILLIS ? "trim_too_short" : null;
        if (problem != null) {
            say(Component.translatable(key(problem), TrackTime.format(duration)), ERROR);
            return null;
        }
        say(Component.empty(), MUTED);
        return new Range(start.getAsLong(), end.getAsLong());
    }

    private void saveTrim() {
        Song song = song(songId);
        Range range = song == null ? null : draftRange(song);
        if (range != null) writeTrim(range);
    }

    /** Null restores the whole song for this playlist entry. */
    private void writeTrim(Range range) {
        Playlist list = entry();
        UUID id = songId;
        if (list == null) return;
        UUID target = list.id();
        edit(library -> {
            library.trimEntry(target, id, range);
            return null;
        }, ignored -> {
            trimming = false;
            say(Component.translatable(key(range == null ? "trim_removed" : "trim_saved")), GOOD);
        });
    }

    private void saveDetails() {
        Song song = song(songId);
        if (song == null) return;
        final MusicCatalog.Metadata metadata;
        try {
            metadata = new MusicCatalog.Metadata(titleDraft, artistDraft, tagsDraft);
        } catch (IllegalArgumentException invalid) {
            say(Component.translatable(key(titleDraft.isBlank() ? "title_required" : "invalid_text")), ERROR);
            return;
        }
        edit(library -> {
            library.editSong(song.id(), metadata);
            return null;
        }, ignored -> {
            Song saved = song(song.id());
            if (saved != null) resetDrafts(saved);
            say(Component.translatable(key("details_saved")), GOOD);
        });
    }

    private void startNaming(Naming mode) {
        adding = false;
        naming = mode;
        nameDraft = mode == Naming.RENAME && customPlaylist() != null ? customPlaylist().name() : "";
        if (!wide) view = View.PLAYLISTS;
        rebuildWidgets();
    }

    private void saveName() {
        String name = nameDraft.strip();
        if (name.isEmpty()) {
            say(Component.translatable(key("name_required")), ERROR);
            return;
        }
        Naming mode = naming;
        UUID target = playlistId;
        edit(library -> {
            if (mode == Naming.CREATE) return library.createPlaylist(name).id();
            Playlist list = find(library.snapshot(), target);
            library.editPlaylist(target, name, list.songs());
            return target;
        }, id -> {
            naming = Naming.NONE;
            playlistId = id;
            songScroll = 0;
            say(Component.translatable(key(mode == Naming.CREATE ? "playlist_created" : "playlist_renamed"), name), GOOD);
        });
    }

    private void startAdding() {
        if (customPlaylist() == null) return;
        adding = true;
        search = "";
        songScroll = 0;
        rebuildWidgets();
    }

    private void stopAdding() {
        adding = false;
        search = "";
        songScroll = 0;
        rebuildWidgets();
        keepSelectionVisible();
    }

    /** Adds one listed song and stays in the list for the next. */
    private void addListed(UUID id) {
        Playlist list = customPlaylist();
        if (list == null || busy > 0 || !writable()) return;
        songId = id;
        addToPlaylist(list.id(), id);
    }

    private void addToPlaylist(UUID target, UUID id) {
        int listed = shownSongs().indexOf(id);
        edit(library -> {
            Playlist list = find(library.snapshot(), target);
            if (list.songs().contains(id)) throw new IllegalArgumentException("That song is already in this playlist");
            var songs = new ArrayList<>(list.songs());
            songs.add(id);
            library.editPlaylist(target, list.name(), songs);
            return list.name();
        }, name -> {
            choosingPlaylist = false;
            if (adding) {
                var remaining = shownSongs();
                songId = remaining.isEmpty() ? null : remaining.get(Math.clamp(listed, 0, remaining.size() - 1));
                keepSelectionVisible();
            }
            say(Component.translatable(key("added_to_playlist"), name), GOOD);
        });
    }

    private void removeFromPlaylist() {
        Playlist list = customPlaylist();
        UUID id = songId;
        if (list == null || id == null) return;
        UUID target = list.id();
        edit(library -> {
            Playlist current = find(library.snapshot(), target);
            var songs = new ArrayList<>(current.songs());
            songs.remove(id);
            library.editPlaylist(target, current.name(), songs);
            return null;
        }, ignored -> say(Component.translatable(key("removed_from_playlist")), GOOD));
    }

    private void moveInPlaylist(int delta) {
        Playlist list = customPlaylist();
        UUID id = songId;
        if (list == null || id == null || !search.isBlank()) return;
        UUID target = list.id();
        edit(library -> {
            Playlist current = find(library.snapshot(), target);
            var songs = new ArrayList<>(current.songs());
            int from = songs.indexOf(id);
            int to = from + delta;
            if (from < 0 || to < 0 || to >= songs.size()) return null;
            songs.add(to, songs.remove(from));
            library.editPlaylist(target, current.name(), songs);
            return null;
        }, ignored -> keepSelectionVisible());
    }

    private void confirmDeletePlaylist() {
        Playlist list = customPlaylist();
        if (list == null) return;
        UUID target = list.id();
        confirm(Component.translatable(key("delete_playlist.title"), list.name()),
                Component.translatable(key(list.songs().size() == 1 ? "delete_playlist.message.one" : "delete_playlist.message"), list.songs().size()),
                () -> edit(library -> {
                    library.deletePlaylist(target);
                    return null;
                }, ignored -> {
                    playlistId = MusicCatalog.ALL_SONGS;
                    say(Component.translatable(key("playlist_deleted"), list.name()), GOOD);
                }));
    }

    /** Counts affected playlists first so the confirmation states the deletion scope. */
    private void confirmDeleteSong() {
        Song song = song(songId);
        if (song == null || busy > 0) return;
        UUID id = song.id();
        edit(library -> library.referenceCount(id), count -> confirm(
                Component.translatable(key("delete_song.title"), song.metadata().title()),
                Component.translatable(key(count == 1 ? "delete_song.message.one" : "delete_song.message"), count),
                () -> edit(library -> {
                    library.deleteSong(id);
                    return null;
                }, ignored -> say(Component.translatable(key("song_deleted"), song.metadata().title()), GOOD))));
    }

    private void confirm(Component title, Component detail, Runnable confirmed) {
        minecraft.setScreen(new ConfirmScreen(yes -> {
            if (!current()) return;
            minecraft.setScreen(this);
            if (yes) confirmed.run();
        }, title, detail, Component.translatable(key("confirm_delete")), Component.translatable(key("cancel"))));
    }

    /** Runs one catalog edit; results after the manager menu has ended are dropped. */
    private <T> void edit(MusicPlayer.LibraryEdit<T> change, Consumer<T> done) {
        busy++;
        updateButtons();
        music.editLibrary(change).whenComplete((value, failure) -> {
            busy--;
            if (!current()) return;
            if (failure != null) fail(failure);
            else {
                syncCatalog();
                done.accept(value);
            }
            if (minecraft.screen == this) rebuildWidgets();
        });
    }

    private static Playlist find(MusicCatalog.Snapshot catalog, UUID id) throws IOException {
        for (Playlist list : catalog.playlists()) if (list.id().equals(id)) return list;
        throw new IOException("That playlist no longer exists");
    }

    private void fail(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        String text = cause.getMessage();
        say(text == null || text.isBlank() ? Component.translatable(key("failed")) : Component.literal(text), ERROR);
    }

    private void say(Component text, int color) {
        message = text;
        messageColor = color;
    }

    private void keepSelectionVisible() {
        if (songList == null) return;
        int rows = Math.max(1, songList.h() / ROW);
        int index = shownSongs().indexOf(songId);
        if (index < 0) return;
        if (index < songScroll) songScroll = index;
        else if (index >= songScroll + rows) songScroll = index - rows + 1;
    }

    // ---- Input ------------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double x = event.x() - leftPos;
        double y = event.y() - topPos;
        if (event.button() == 0 && shown != null) {
            if ((wide || view == View.SONGS) && songList.contains(x, y)) {
                int index = songScroll + (int) ((y - songList.y()) / ROW);
                var songs = visibleSongs();
                if (index < songs.size() && adding) {
                    addListed(songs.get(index).id());
                } else if (index < songs.size()) {
                    selectSong(songs.get(index).id());
                    if (doubleClick) togglePreview();
                }
                setFocused(null);
                return true;
            }
            if ((wide || view == View.PLAYLISTS) && naming == Naming.NONE && playlistList.contains(x, y)) {
                int index = playlistScroll + (int) ((y - playlistList.y()) / ROW);
                var lists = playlists();
                if (index < lists.size()) selectPlaylist(lists.get(index).id());
                setFocused(null);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        double x = mouseX - leftPos;
        double y = mouseY - topPos;
        int step = vertical < 0 ? 1 : vertical > 0 ? -1 : 0;
        if ((wide || view == View.SONGS) && songList.contains(x, y)) {
            songScroll = Math.clamp(songScroll + step, 0, Math.max(0, visibleSongs().size() - songList.h() / ROW));
            return true;
        }
        if ((wide || view == View.PLAYLISTS) && playlistList.contains(x, y)) {
            playlistScroll = Math.clamp(playlistScroll + step, 0, Math.max(0, playlists().size() - playlistList.h() / ROW));
            return true;
        }
        if (choosingPlaylist && detailsRect.contains(x, y) && step != 0) {
            pickerScroll = Math.max(0, pickerScroll + step);
            rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == GLFW.GLFW_KEY_ESCAPE && (naming != Naming.NONE || choosingPlaylist || trimming)) {
            naming = Naming.NONE;
            closeDetailPanels();
            rebuildWidgets();
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && adding) {
            stopAdding();
            return true;
        }
        if (TableTextInput.handle(minecraft, getFocused(), event)) return true;
        if (adding && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && !(getFocused() instanceof Button)
                && shownSongs().contains(songId)) {
            addListed(songId);
            return true;
        }
        boolean alt = (event.modifiers() & GLFW.GLFW_MOD_ALT) != 0;
        if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            int delta = key == GLFW.GLFW_KEY_UP ? -1 : 1;
            if (alt) moveInPlaylist(delta);
            else if (!wide && view == View.PLAYLISTS) stepPlaylist(delta);
            else stepSong(delta);
            return true;
        }
        if (key == GLFW.GLFW_KEY_DELETE && songId != null) {
            confirmDeleteSong();
            return true;
        }
        if (key == GLFW.GLFW_KEY_P && songId != null && !(getFocused() instanceof EditBox)) {
            togglePreview();
            return true;
        }
        return super.keyPressed(event);
    }

    private void stepSong(int delta) {
        var songs = shownSongs();
        if (songs.isEmpty()) return;
        int index = songs.indexOf(songId);
        selectSong(songs.get(index < 0 ? 0 : Math.clamp(index + delta, 0, songs.size() - 1)));
    }

    private void stepPlaylist(int delta) {
        var lists = playlists();
        if (lists.isEmpty()) return;
        int index = 0;
        for (int i = 0; i < lists.size(); i++) if (lists.get(i).id().equals(playlistId)) index = i;
        selectPlaylist(lists.get(Math.clamp(index + delta, 0, lists.size() - 1)).id());
    }

    // ---- Rendering --------------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractBackground(graphics, mouseX, mouseY, delta);
        graphics.fill(leftPos, topPos, leftPos + panelW, topPos + panelH, BORDER);
        graphics.fill(leftPos + 2, topPos + 2, leftPos + panelW - 2, topPos + panelH - 2, PANEL);
        graphics.nextStratum();
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        graphics.text(font, title, 8, 7, GOLD, false);
        drawPreviewStatus(graphics);
        var current = music.view();
        if (shown == null) {
            Component status = current.loading() ? Component.translatable(key("loading"))
                    : Component.literal(Objects.requireNonNullElse(current.notice(), ""));
            graphics.text(font, status, 8, 46, current.loading() ? MUTED : ERROR, false);
            return;
        }
        if (wide || view == View.PLAYLISTS) drawPlaylists(graphics, mouseX - leftPos, mouseY - topPos);
        if (wide || view == View.SONGS) drawSongs(graphics, mouseX - leftPos, mouseY - topPos);
        if (wide || view == View.DETAILS) drawDetails(graphics);
        Component footer = !writable() ? Component.translatable(key("recovery_required")) : message;
        graphics.text(font, fit(footer, panelW - 16), 8, panelH - 12, !writable() ? ERROR : messageColor, false);
    }

    private void drawPreviewStatus(GuiGraphicsExtractor graphics) {
        var current = music.view();
        if (current.song() == null || current.state() == State.IDLE) return;
        String state = switch (current.state()) {
            case PREPARING -> "…";
            case PLAYING -> "▶";
            case PAUSED -> "Ⅱ";
            case ENDED -> "■";
            case FAILED -> "!";
            default -> "";
        };
        String status = state + " " + current.song().metadata().title() + "  " + time(current.positionMillis())
                + " / " + time(current.durationMillis());
        int maxW = panelW / 2 - 8;
        String text = font.plainSubstrByWidth(status, maxW);
        graphics.text(font, text, panelW - 8 - font.width(text), 7,
                current.state() == State.FAILED ? ERROR : GOOD, false);
    }

    private void drawPlaylists(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        Rect r = playlistsRect;
        graphics.text(font, Component.translatable(key("playlists")), r.x(), r.y(), MUTED, false);
        drawList(graphics, playlistList, playlists().size(), playlistScroll, (row, index, y) -> {
            Playlist list = playlists().get(index);
            boolean selected = list.id().equals(playlistId);
            if (selected) graphics.fill(row.x(), y, row.right(), y + ROW, SELECTED);
            String name = list.id().equals(MusicCatalog.ALL_SONGS) ? Component.translatable(key("all_songs")).getString() : list.name();
            String count = Integer.toString(list.songs().size());
            graphics.text(font, font.plainSubstrByWidth(name, row.w() - font.width(count) - 10), row.x() + 3, y + 2,
                    selected ? INK : MUTED, false);
            graphics.text(font, count, row.right() - 3 - font.width(count), y + 2, MUTED, false);
        });
    }

    private void drawSongs(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        var songs = visibleSongs();
        if (songs.isEmpty()) {
            Component empty = Component.translatable(key(!search.isBlank() ? "no_matches"
                    : adding ? shown.songs().isEmpty() ? "empty_playlist" : "all_added"
                    : customPlaylist() != null ? "empty_custom" : "empty_playlist"));
            graphics.textWithWordWrap(font, empty, songList.x() + 3, songList.y() + 4, songList.w() - 6, MUTED, false);
            return;
        }
        songScroll = Math.clamp(songScroll, 0, Math.max(0, songs.size() - songList.h() / ROW));
        drawList(graphics, songList, songs.size(), songScroll, (row, index, y) -> {
            Song song = songs.get(index);
            boolean selected = song.id().equals(songId);
            boolean unavailable = missing.contains(song.id());
            if (selected) graphics.fill(row.x(), y, row.right(), y + ROW, SELECTED);
            Range range = savedRange(song);
            String duration = unavailable ? Component.translatable(key("unavailable")).getString()
                    : range == null ? time(song.format().durationMillis())
                    : Component.translatable(key("trimmed_length"), time(range.lengthMillis())).getString();
            int color = unavailable ? ERROR : selected ? INK : MUTED;
            String prefix = adding ? "+ " : previewing(song.id()) ? "▶ " : "";
            graphics.text(font, font.plainSubstrByWidth(prefix + song.metadata().title(), row.w() - font.width(duration) - 10),
                    row.x() + 3, y + 2, color, false);
            graphics.text(font, duration, row.right() - 3 - font.width(duration), y + 2,
                    unavailable ? ERROR : range != null ? GOLD : MUTED, false);
        });
    }

    private void drawDetails(GuiGraphicsExtractor graphics) {
        Rect r = detailsRect;
        Song song = song(songId);
        if (song == null) {
            graphics.textWithWordWrap(font, Component.translatable(key("select_song")), r.x(), r.y() + 2, r.w(), MUTED, false);
            return;
        }
        if (choosingPlaylist) {
            graphics.text(font, Component.translatable(key("choose_playlist")), r.x(), r.y() + 2, MUTED, false);
            if (customPlaylists().isEmpty()) {
                graphics.textWithWordWrap(font, Component.translatable(key("no_custom_playlists")), r.x(), r.y() + 16,
                        r.w(), MUTED, false);
            }
            return;
        }
        if (trimming) {
            graphics.text(font, fit(Component.literal(song.metadata().title()), r.w()), r.x(), r.y() + 2, INK, false);
            graphics.text(font, Component.translatable(key("trim_start")), r.x(), r.y() + 16, MUTED, false);
            graphics.text(font, Component.translatable(key("trim_end")), r.x(), r.y() + 46, MUTED, false);
            graphics.text(font, fit(Component.translatable(key("duration"),
                    TrackTime.format(song.format().durationMillis())), r.w()), r.x(), r.y() + 78, MUTED, false);
            graphics.textWithWordWrap(font, Component.translatable(key("trim_hint")), r.x(), r.y() + 92, r.w(), MUTED, false);
            return;
        }
        int y = r.y();
        graphics.text(font, Component.translatable(key("field.title")), r.x(), y, MUTED, false);
        graphics.text(font, Component.translatable(key("field.artist")), r.x(), y + 28, MUTED, false);
        graphics.text(font, Component.translatable(key("field.tags")), r.x(), y + 56, MUTED, false);
        int info = y + 84;
        boolean unavailable = missing.contains(song.id());
        Range range = savedRange(song);
        Component length = range == null ? Component.translatable(key("duration"), time(song.format().durationMillis()))
                : Component.translatable(key("plays"), TrackTime.format(range.startMillis()), TrackTime.format(range.endMillis()));
        graphics.text(font, fit(length, r.w()), r.x(), info, range == null ? MUTED : GOLD, false);
        graphics.text(font, fit(Component.translatable(key(unavailable ? "status.unavailable" : "status.available")), r.w()),
                r.x(), info + 11, unavailable ? ERROR : GOOD, false);
    }

    @FunctionalInterface
    private interface RowPainter {
        void paint(Rect row, int index, int y);
    }

    private void drawList(GuiGraphicsExtractor graphics, Rect list, int count, int scroll, RowPainter painter) {
        graphics.fill(list.x(), list.y(), list.right(), list.bottom(), INSET);
        graphics.enableScissor(list.x(), list.y(), list.right(), list.bottom());
        int rows = list.h() / ROW + 1;
        for (int i = 0; i < rows && scroll + i < count; i++) painter.paint(list, scroll + i, list.y() + i * ROW);
        graphics.disableScissor();
        if (count > list.h() / ROW) {
            int track = list.h();
            int thumb = Math.max(8, track * (list.h() / ROW) / count);
            int top = list.y() + (track - thumb) * scroll / Math.max(1, count - list.h() / ROW);
            graphics.fill(list.right() - 2, top, list.right(), top + thumb, BORDER);
        }
    }

    private String fit(Component text, int width) {
        return font.plainSubstrByWidth(text.getString(), width);
    }

    static String time(long millis) {
        long seconds = Math.max(0, millis) / 1000;
        long hours = seconds / 3600;
        return hours > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private static String key(String suffix) {
        return "screen.minigames.music_manager." + suffix;
    }
}
