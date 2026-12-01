package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.client.poker.PokerDialogue;
import io.github.rnpmat08.minigames.client.poker.PokerDialogueQueue;
import io.github.rnpmat08.minigames.client.poker.PokerSkinFiles;
import io.github.rnpmat08.minigames.client.poker.PokerSkinDetails;
import io.github.rnpmat08.minigames.client.poker.PokerSkinLinks;
import io.github.rnpmat08.minigames.client.poker.SkinLibrary;
import io.github.rnpmat08.minigames.game.poker.Card;
import io.github.rnpmat08.minigames.game.poker.HandRank;
import io.github.rnpmat08.minigames.game.poker.Holdem;
import io.github.rnpmat08.minigames.game.poker.PokerEquity;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import io.github.rnpmat08.minigames.menu.PokerMenu;
import io.github.rnpmat08.minigames.menu.PokerPresentation;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.nio.file.Path;
import java.nio.file.InvalidPathException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

import static io.github.rnpmat08.minigames.menu.PokerMenu.*;

public final class PokerScreen extends MusicTableScreen<PokerMenu> {
    private static final int LOG_WIDTH = 184, LOG_GAP = 8;
    private static final int INK = 0xfff5f1e4, MUTED = 0xffb4cbbf, GOLD = 0xffffdb94,
            ERROR_COLOR = 0xffffb4a6, GREEN = 0xff91e4b0;
    private final Button[] actions = new Button[Holdem.Action.values().length];
    private final EditBox[] botNames = new EditBox[3];
    private final Button[] chooseSkin = new Button[3], defaultSkin = new Button[3], model = new Button[3];
    private final String[] names = {"", "", ""}, skins = {"", "", ""};
    private final boolean[] slim = new boolean[3];
    private final PokerDialogueQueue dialogue = new PokerDialogueQueue();
    private PokerUi.Layout layout;
    private EditBox wager, skinUrl;
    private WagerSlider wagerSlider;
    private Button start, botsButton, next, end, odds, confirm, cancel, back, close, up, down, info, modeBy, modeTo;
    private Button uploadSkin, dialogueToggle, logButton, resumeLocal;
    private Button openSkinLink, applySkinLink, skinLinkBot, closeSkinLink;
    private boolean showEquity, help, editing, logOpen;
    private boolean skinLinkOpen;
    private Object endGameRequest;
    private int skinTarget;
    private String skinUrlText = "", skinLinkError = "";
    private CompletableFuture<PokerSkinFiles.Skin> skinImport;
    private CompletableFuture<Path> fileSelection;
    private PokerSkinDetails skinDetails;
    private boolean libraryOpen;
    private EditBox skinSearch, customSkinName, customSkinTags;
    private Button libraryUpload, libraryBack, librarySave, libraryConfirmDelete, libraryUp, libraryDown;
    private Button[] libraryRows, editSkinRows, deleteSkinRows;
    private boolean skinDetailsOpen, skinDeleteOpen;
    private CompletableFuture<PokerSkinFiles.Catalog> skinDeletion;
    private List<PokerSkinFiles.Skin> filteredSkins = List.of();
    private String searchText = "", selectedSkin = "", draftName = "", draftTags = "", libraryMessage = "";
    private int libraryOffset;
    private PokerUi.RaiseMode raiseMode = PokerUi.RaiseMode.BY;
    private PokerEquity.Perspective equityView;
    private CompletableFuture<PokerEquity.Estimate> equityResult;
    private int bots = 1, controlsRevision = -1, previousMode = -2, previousPhase = -1;
    private int scroll, contentHeight, pendingTicks;
    private boolean initialDialogue = true;
    private String startingChips = "1000", notice = "";

    public PokerScreen(PokerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 312, 208);
    }

    private Button musicControls;

    @Override
    protected void init() {
        super.init();
        // The superclass dimensions are final. This button-only menu uses its own responsive panel.
        layout = PokerUi.layout(width, height);
        leftPos = centeredLeft();
        topPos = (height - layout.height()) / 2;
        editing = false; // A resize must not retain an unconfirmed wager.
        if (skinDetails == null) skinDetails = new PokerSkinDetails(minecraft.gameDirectory.toPath());
        int footer = layout.footerTop();
        wager = addRenderableWidget(new EditBox(font, leftPos + 10, topPos + footer + 16,
                90, 20, Component.literal("Chips / current-street total")));
        wager.setMaxLength(7);
        wager.setHint(Component.literal("Whole chips"));
        wagerSlider = addRenderableWidget(new WagerSlider(leftPos + 10, topPos + footer + 39, layout.width() - 20));
        botsButton = button("Bots: " + bots, 110, footer + 16, 74, () -> {
            bots = bots % 3 + 1;
            botsButton.setMessage(Component.literal("Bots: " + bots));
            updateControls();
        });
        start = button("Start game", 190, footer + 16, layout.width() - 200,
                this::startGame);
        resumeLocal = button("Resume saved game", 10, footer + 16, 135, () -> send(RESUME_LOCAL, 0));
        for (int i = 0; i < botNames.length; i++) {
            int seat = i;
            int y = setupRow(i);
            botNames[i] = addRenderableWidget(new EditBox(font, leftPos + 30, topPos + y, 85, 20,
                    Component.literal("Bot " + (i + 1) + " name")));
            botNames[i].setMaxLength(PokerIdentity.NAME_LIMIT);
            botNames[i].setHint(Component.literal("Bot " + (i + 1)));
            botNames[i].setValue(names[i]);
            botNames[i].setResponder(value -> {
                names[seat] = value;
                updateAmountControls();
            });
            chooseSkin[i] = button("Choose skin...", 120, y, layout.width() - 222, () -> openLibrary(seat));
            defaultSkin[i] = button("Steve", layout.width() - 96, y, 44, () -> {
                skins[seat] = "";
                slim[seat] = false;
                updateControls();
            });
            model[i] = button("Classic", layout.width() - 49, y, 43, () -> {
                slim[seat] = !slim[seat];
                updateControls();
            });
        }
        uploadSkin = button("Import PNG...", layout.width() - 93, 28, 85, () -> {
            openLibrary(Math.min(skinTarget, bots - 1));
            pickSkinFile();
        });
        openSkinLink = button("Skin link...", layout.width() - 179, 28, 80, this::openSkinLink);
        skinUrl = addRenderableWidget(new EditBox(font, leftPos + 10, topPos + 54, layout.width() - 20, 20,
                Component.literal("Skin link")));
        skinUrl.setMaxLength(PokerSkinLinks.MAX_URL_LENGTH);
        skinUrl.setHint(Component.literal("https://"));
        skinUrl.setValue(skinUrlText);
        skinUrl.setResponder(value -> {
            skinUrlText = value;
            skinLinkError = "";
            updateSkinLinkControls();
        });
        skinLinkBot = button("Bot 1", 10, 90, 126, () -> {
            skinTarget = (skinTarget + 1) % bots;
            updateSkinLinkControls();
        });
        applySkinLink = button("Import skin", 142, 90, 95, this::importSkinLink);
        closeSkinLink = button("Back to setup", 10, layout.height() - 25, 110, this::closeSkinLink);
        skinSearch = libraryField("Search names or tags", 10, 34, layout.width() - 20, 120, searchText);
        int half = layout.width() / 2;
        customSkinName = libraryField("Custom name", 10, footer + 14, half - 15, PokerSkinDetails.NAME_LENGTH, draftName);
        customSkinTags = libraryField("Tags (comma-separated)", half + 5, footer + 14, layout.width() - half - 15,
                PokerSkinDetails.TAG_LENGTH, draftTags);
        libraryRows = new Button[Math.max(1, (footer - 61) / 20)];
        editSkinRows = new Button[libraryRows.length];
        deleteSkinRows = new Button[libraryRows.length];
        for (int i = 0; i < libraryRows.length; i++) {
            int row = i;
            int rowY = libraryRowY(i);
            libraryRows[i] = button("", 31, rowY, layout.width() - 106, () -> clickLibraryRow(row));
            libraryRows[i].setHeight(18);
            editSkinRows[i] = addRenderableWidget(new PokerSkinActionButton(leftPos + layout.width() - 71,
                    topPos + rowY, false, ignored -> openSkinDetails(row, false)));
            deleteSkinRows[i] = addRenderableWidget(new PokerSkinActionButton(leftPos + layout.width() - 51,
                    topPos + rowY, true, ignored -> openSkinDetails(row, true)));
        }
        libraryUp = button("^", layout.width() - 29, libraryRowY(0), 19, () -> scrollLibrary(-1));
        libraryDown = button("v", layout.width() - 29, libraryRowY(libraryRows.length - 1), 19, () -> scrollLibrary(1));
        libraryUp.setHeight(18);
        libraryDown.setHeight(18);
        libraryUpload = button("Import PNG...", layout.width() - 104, 7, 94, this::pickSkinFile);
        libraryBack = button("Back to setup", 10, layout.height() - 25, 105, () -> {
            backFromSkinLibrary();
        });
        librarySave = button("Save details", 121, layout.height() - 25, 77, this::saveLibraryDetails);
        libraryConfirmDelete = button("Delete PNG", layout.width() - 104, layout.height() - 25, 94, this::deleteSelectedSkin);
        skinSearch.setResponder(value -> {
            searchText = value;
            libraryOffset = 0;
            updateLibrary();
        });
        customSkinName.setResponder(value -> draftName = value);
        customSkinTags.setResponder(value -> draftTags = value);
        SkinLibrary.refresh(minecraft);
        for (Holdem.Action action : Holdem.Action.values()) {
            int index = action.ordinal();
            String label = switch (action) {
                case CHECK -> "Check";
                case CALL -> "Call";
                case BET -> "Bet...";
                case RAISE -> "Raise...";
                case FOLD -> "Fold";
                case ALL_IN -> "All-in";
            };
            int cell = (layout.width() - 16) / 6;
            actions[index] = button(label, 8 + cell * index, footer + 27, cell - 3, () -> {
                if (action == Holdem.Action.BET || action == Holdem.Action.RAISE) beginWager();
                else send(ACTION + index, 0);
            });
        }
        int cell = (layout.width() - 16) / 4;
        int bottom = layout.height() - 25;
        next = button("Next hand", 8, bottom, cell - 3, () -> send(NEXT, 0));
        end = button("End game", 8 + cell, bottom, cell - 3, this::beginEndGame);
        end.setTooltip(Tooltip.create(Component.literal("Clear this table's saved game and return to setup.")));
        odds = button("Equity: off", 8 + cell * 2, bottom, cell - 3, () -> {
            showEquity = !showEquity;
            updateControls();
        });
        close = button("Close", 8 + cell * 3, bottom, cell - 3, this::onClose);
        close.setTooltip(Tooltip.create(Component.literal("Close the screen; your table's game is saved.")));
        confirm = button("Confirm", 110, footer + 16, 88, this::confirmWager);
        cancel = button("Cancel", 204, footer + 16, layout.width() - 214, this::cancelWager);
        back = button("Back to table", 10, bottom, 110, this::closePanel);
        modeBy = button("Raise By", 90, 7, 82, () -> selectRaiseMode(PokerUi.RaiseMode.BY));
        modeTo = button("Raise To", 176, 7, 82, () -> selectRaiseMode(PokerUi.RaiseMode.TO));
        info = button("i", layout.width() - 30, 7, 20, () -> {
            help = !help;
            setLog(false);
            editing = false;
            scroll = 0;
            updateControls();
        });
        dialogueToggle = button("Dialogue: off", layout.width() - 162, 1, 79, () -> {
            PokerDialogue.toggle(minecraft);
            if (!PokerDialogue.enabled(minecraft)) closePanel();
            updateControls();
        });
        logButton = button("Log", layout.width() - 78, 1, 43, () -> { setLog(!logOpen); updateControls(); });
        info.setTooltip(Tooltip.create(Component.literal("Poker statistics and betting help")));
        up = button("^", layout.width() - 23, layout.bodyTop(), 16, () -> scrollBy(-48));
        down = button("v", layout.width() - 23, layout.bodyBottom() - 18, 16, () -> scrollBy(48));
        up.setTooltip(Tooltip.create(Component.literal("Scroll up (mouse wheel or Page Up)")));
        down.setTooltip(Tooltip.create(Component.literal("Scroll down (mouse wheel or Page Down)")));
        musicControls = mountMusic(leftPos + layout.width() - 211, topPos + 1,
                leftPos + layout.width(), topPos, true);
        previousMode = -2;
        wager.setResponder(value -> {
            if (v(COUNT) == 0 && previousMode == 0 && !help && !logOpen) startingChips = value;
            updateAmountControls();
        });
        updateControls();
    }

    private Button button(String label, int x, int y, int width, Runnable handler) {
        return addRenderableWidget(Button.builder(Component.literal(label), ignored -> handler.run())
                .bounds(leftPos + x, topPos + y, width, 20).build());
    }

    private int v(int field) { return menu.value(field); }
    private boolean game() { return v(COUNT) > 0; }
    private boolean complete() { return game() && v(PHASE) == Holdem.Phase.COMPLETE.ordinal(); }
    private boolean turn() { return game() && v(ACTOR) == 0; }
    private boolean tableView() { return game() && !help && !editing && (!logOpen || dockedLog()); }
    private boolean dockedLog() { return logOpen && width >= layout.width() + LOG_WIDTH + LOG_GAP + 12; }
    private int dockX() { return layout.width() + LOG_GAP; }
    private int centeredLeft() { return (width - layout.width() - (dockedLog() ? LOG_WIDTH + LOG_GAP : 0)) / 2; }
    private PokerUi.Table table() { return new PokerUi.Table(layout); }
    private PokerUi.Wager wagerRules() {
        return new PokerUi.Wager(v(BET), v(SEATS + 1), v(MIN), v(MAX), turn() && v(RAISE) != 0);
    }

    private static int setupRow(int seat) { return PokerUi.setupBotRow(seat); }
    private static int libraryRowY(int row) { return 58 + row * 20; }

    private EditBox libraryField(String label, int x, int y, int width, int limit, String value) {
        var field = addRenderableWidget(new EditBox(font, leftPos + x, topPos + y, width, 20, Component.literal(label)));
        field.setMaxLength(limit);
        field.setValue(value);
        field.setHint(Component.literal(label));
        return field;
    }

    private void openLibrary(int seat) {
        skinTarget = seat;
        libraryOpen = true;
        libraryMessage = "";
        skinSearch.setValue("");
        libraryOffset = 0;
        selectLibrarySkin(skins[seat]);
        SkinLibrary.refresh(minecraft);
        updateControls();
        setFocused(skinSearch);
    }

    private void closeLibrary() {
        libraryOpen = false;
        fileSelection = null;
        skinDetailsOpen = skinDeleteOpen = false;
        skinImport = null;
        clearFocus();
        updateControls();
    }

    private void backFromSkinLibrary() {
        if (skinDeletion != null) return;
        if (skinDetailsOpen || skinDeleteOpen) {
            skinDetailsOpen = skinDeleteOpen = false;
            libraryMessage = "";
            clearFocus();
            updateLibrary();
        } else closeLibrary();
    }

    private void selectLibrarySkin(String key) {
        selectedSkin = key;
        customSkinName.setValue(skinDetails.name(key));
        customSkinTags.setValue(skinDetails.tags(key));
        libraryMessage = "";
    }

    private void saveLibraryDetails() {
        if (SkinLibrary.find(selectedSkin) == null) return;
        try {
            skinDetails.save(selectedSkin, draftName, draftTags);
            selectLibrarySkin(selectedSkin);
            skinDetailsOpen = false;
            clearFocus();
            libraryMessage = "Skin details saved.";
        } catch (java.io.IOException error) {
            libraryMessage = "Couldn't save skin details.";
        }
        updateLibrary();
    }

    private void openSkinDetails(int row, boolean delete) {
        selectLibrarySkin(filteredSkins.get(libraryOffset + row).key());
        skinDetailsOpen = !delete;
        skinDeleteOpen = delete;
        updateLibrary();
    }

    private void deleteSelectedSkin() {
        if (!skinDeleteOpen || skinDeletion != null || SkinLibrary.find(selectedSkin) == null) return;
        skinDeletion = SkinLibrary.deleteLocal(minecraft, selectedSkin);
        updateLibrary();
    }

    private void finishSkinDeletion() {
        if (skinDeletion == null || !skinDeletion.isDone()) return;
        try {
            var catalog = skinDeletion.join();
            if (catalog.unavailable() || SkinLibrary.find(selectedSkin) != null) {
                libraryMessage = "Couldn't remove the skin from the library.";
                return;
            }
            String removed = selectedSkin;
            for (int i = 0; i < skins.length; i++) {
                if (skins[i].equals(removed)) {
                    skins[i] = "";
                    slim[i] = false;
                }
            }
            skinDeleteOpen = false;
            selectLibrarySkin("");
            libraryMessage = "Skin removed from the library.";
            try {
                skinDetails.save(removed, "", "");
            } catch (java.io.IOException error) {
                libraryMessage = "Skin removed. Its saved name and tags could not be cleared.";
            }
        } catch (CompletionException error) {
            libraryMessage = "Couldn't remove the skin from the library.";
        } finally {
            skinDeletion = null;
        }
    }

    private void pickSkinFile() {
        if (fileSelection != null || SkinLibrary.importing()) return;
        var request = io.github.rnpmat08.minigames.client.poker.SkinFilePicker.pickPng();
        fileSelection = request;
        updateLibrary();
        request.whenCompleteAsync((path, error) -> {
            if (fileSelection != request) return;
            fileSelection = null;
            if (minecraft.screen != this || !libraryOpen) return;
            if (error != null) libraryMessage = "Couldn't open the PNG picker.";
            else if (path != null) importLocalSkin(path);
            updateLibrary();
        }, minecraft::execute);
    }

    private void clickLibraryRow(int row) {
        String key = filteredSkins.get(libraryOffset + row).key();
        if (SkinLibrary.find(key) == null) return;
        if (!key.equals(skins[skinTarget])) slim[skinTarget] = false;
        skins[skinTarget] = key;
        closeLibrary();
    }
    private void importLocalSkin(Path path) {
        if (SkinLibrary.importing()) return;
        libraryMessage = "Importing PNG...";
        skinImport = SkinLibrary.importLocal(minecraft, path);
        updateLibrary();
    }

    private void scrollLibrary(int amount) {
        libraryOffset += amount;
        updateLibrary();
    }

    private void updateLibrary() {
        if (libraryOpen) {
            filteredSkins = SkinLibrary.catalog().skins().stream().filter(skin -> skinDetails.matches(skin, searchText))
                    .sorted(Comparator.comparing(skinDetails::label, String.CASE_INSENSITIVE_ORDER)).toList();
        }
        int count = filteredSkins.size();
        boolean listingVisible = libraryOpen && !skinDetailsOpen && !skinDeleteOpen;
        int limit = Math.max(0, count - libraryRows.length);
        libraryOffset = Math.clamp(libraryOffset, 0, limit);
        for (int i = 0; i < libraryRows.length; i++) {
            Button button = libraryRows[i];
            int index = libraryOffset + i;
            button.visible = listingVisible && index < count;
            editSkinRows[i].visible = deleteSkinRows[i].visible = button.visible;
            editSkinRows[i].active = deleteSkinRows[i].active = skinImport == null;
            if (!button.visible) continue;
            var skin = filteredSkins.get(index);
            String label = (selectedSkin.equals(skin.key()) ? "> " : "") + skinDetails.label(skin);
            String tags = skinDetails.tags(skin.key());
            String tooltip = tags.isEmpty() ? skinDetails.label(skin) : skinDetails.label(skin) + "\n" + tags;
            button.setMessage(Component.literal(shortLabel(label, button.getWidth() - 10)));
            button.setTooltip(Tooltip.create(Component.literal(tooltip)));
            button.active = skinImport == null;
        }
        boolean selected = SkinLibrary.find(selectedSkin) != null;
        skinSearch.visible = libraryUpload.visible = listingVisible;
        libraryBack.visible = libraryOpen;
        libraryBack.active = skinDeletion == null;
        libraryBack.setMessage(Component.literal(skinDeleteOpen ? "Cancel"
                : skinDetailsOpen ? "Back to library" : "Back to setup"));
        librarySave.visible = customSkinName.visible = customSkinTags.visible = libraryOpen && skinDetailsOpen && selected;
        librarySave.active = skinImport == null;
        libraryConfirmDelete.visible = libraryOpen && skinDeleteOpen;
        libraryConfirmDelete.active = selected && skinDeletion == null;
        customSkinName.active = customSkinTags.active = skinImport == null;
        libraryUp.visible = libraryDown.visible = listingVisible && limit > 0;
        libraryUp.active = libraryOffset > 0;
        libraryDown.active = libraryOffset < limit;
        libraryUpload.active = fileSelection == null && !SkinLibrary.importing();
    }

    private String shortLabel(String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, width - font.width("...")) + "...";
    }

    private void openSkinLink() {
        skinTarget = Math.min(skinTarget, bots - 1);
        skinLinkOpen = true;
        updateControls();
        setFocused(skinUrl);
    }

    private void closeSkinLink() {
        skinLinkOpen = false;
        skinImport = null;
        skinLinkError = "";
        clearFocus();
        updateControls();
    }

    private void importSkinLink() {
        if (!applySkinLink.active) return;
        skinLinkError = "";
        skinImport = SkinLibrary.importLink(minecraft, skinUrlText);
        updateSkinLinkControls();
    }

    private void updateSkinLinkControls() {
        skinUrl.visible = skinLinkBot.visible = applySkinLink.visible = closeSkinLink.visible = skinLinkOpen;
        skinUrl.active = skinLinkOpen && skinImport == null;
        skinLinkBot.active = skinImport == null && bots > 1;
        skinLinkBot.setMessage(Component.literal("Bot " + (skinTarget + 1)));
        applySkinLink.active = skinLinkOpen && !SkinLibrary.importing() && skinImport == null && PokerSkinLinks.validLink(skinUrlText);
    }

    private void finishSkinImport() {
        if (skinImport == null || !skinImport.isDone()) return;
        try {
            var skin = skinImport.join();
            skinImport = null;
            if (libraryOpen) {
                skinSearch.setValue("");
                selectLibrarySkin(skin.key());
                updateLibrary();
                for (int i = 0; i < filteredSkins.size(); i++) {
                    if (filteredSkins.get(i).key().equals(selectedSkin)) { libraryOffset = i; break; }
                }
                libraryMessage = "Skin imported. Click its name to use it.";
                return;
            }
            skins[skinTarget] = skin.key();
            slim[skinTarget] = false;
            skinUrl.setValue("");
            closeSkinLink();
        } catch (CompletionException failure) {
            skinImport = null;
            var cause = failure.getCause();
            String error = cause instanceof java.io.IOException && cause.getMessage() != null
                    ? cause.getMessage() : "Couldn't import this skin. Try the direct PNG link.";
            if (libraryOpen) libraryMessage = error;
            else skinLinkError = error;
        }
    }

    private PokerIdentity choice(int seat) {
        return new PokerIdentity(names[seat], skins[seat], slim[seat]);
    }

    private List<String> setupNames() {
        return SkinLibrary.setupNames(names, skins, bots, skinDetails);
    }

    private void startGame() {
        if (!currentControls() || pendingTicks > 0) return;
        var choices = new ArrayList<PokerIdentity>(bots);
        var effectiveNames = setupNames();
        for (int seat = 0; seat < bots; seat++) {
            choices.add(new PokerIdentity(effectiveNames.get(seat), skins[seat], slim[seat]));
        }
        if (ClientPlayNetworking.canSend(PokerPresentation.Setup.TYPE)) {
            ClientPlayNetworking.send(new PokerPresentation.Setup(menu.containerId, v(REVISION), List.copyOf(choices)));
        }
        send(START + bots - 1, PokerUi.amount(wager.getValue()));
    }

    private PokerIdentity bot(int seat) {
        var identities = menu.botIdentities();
        if (seat <= identities.size()) return identities.get(seat - 1);
        return new PokerIdentity("Bot " + seat, "", false);
    }

    private String name(int seat) { return seat == 0 ? "You" : bot(seat).name(); }

    private SkinLibrary.Appearance heroSkin() {
        return minecraft.player != null ? SkinLibrary.player(minecraft, minecraft.player.getUUID()) : SkinLibrary.STEVE;
    }

    private void closePanel() {
        help = false;
        setLog(false);
        scroll = 0;
        updateControls();
    }

    private void setLog(boolean open) {
        logOpen = open;
        if (open) dialogue.markRead();
        scroll = 0;
        int newLeft = centeredLeft();
        int move = newLeft - leftPos;
        if (move == 0) return;
        leftPos = newLeft;
        for (var child : children()) {
            if (child instanceof AbstractWidget widget) widget.setX(widget.getX() + move);
        }
    }

    private boolean currentControls() {
        if (controlsRevision == v(REVISION)) return true;
        notice = "Table updated. Review the new turn.";
        updateControls();
        return false;
    }

    private void send(int command, int value) {
        if (!currentControls() || pendingTicks > 0) return;
        if (minecraft.gameMode != null) {
            notice = "";
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, menu.command(command, value));
            pendingTicks = 40;
            updateControls();
        }
    }

    private void beginEndGame() {
        if (!currentControls() || pendingTicks > 0 || !game()) return;
        int revision = v(REVISION);
        Object request = new Object();
        endGameRequest = request;
        minecraft.setScreen(new ConfirmScreen(confirmed -> finishEndGame(request, confirmed, revision),
                Component.translatable("dialog.minigames.poker.end.title"),
                Component.translatable("dialog.minigames.poker.end.message"),
                Component.translatable("dialog.minigames.poker.end.confirm"),
                Component.translatable("gui.cancel")) {
            @Override
            public boolean isPauseScreen() {
                return false;
            }

            @Override
            public void tick() {
                if (!canConfirmEnd(revision)) finishEndGame(request, false, revision);
                else super.tick();
            }
        });
    }

    private boolean hasOpenMenu() {
        return minecraft.player != null && minecraft.player.containerMenu == menu;
    }

    private boolean canConfirmEnd(int revision) {
        return hasOpenMenu() && game() && v(REVISION) == revision;
    }

    private void finishEndGame(Object request, boolean confirmed, int revision) {
        if (endGameRequest != request) return;
        endGameRequest = null;
        if (!hasOpenMenu()) {
            minecraft.setScreen(null);
            return;
        }
        boolean end = confirmed && canConfirmEnd(revision);
        minecraft.setScreen(this);
        if (end) send(END, 0);
    }

    private void beginWager() {
        if (!currentControls() || pendingTicks > 0 || !wagerRules().available()) return;
        setLog(false);
        editing = true;
        notice = "";
        scroll = 0;
        wager.setValue(Integer.toString(wagerRules().legalMinimumInput(raiseMode)));
        wager.moveCursorToEnd(false);
        wager.setHighlightPos(0);
        updateControls();
        setFocused(wager);
    }

    private void confirmWager() {
        if (!currentControls() || !editing || wagerRules().validate(wager.getValue(), raiseMode) != PokerUi.Validation.VALID) return;
        int target = wagerRules().target(wager.getValue(), raiseMode);
        editing = false;
        clearFocus();
        send(ACTION + (v(BET) == 0 ? Holdem.Action.BET : Holdem.Action.RAISE).ordinal(), target);
    }

    private void selectRaiseMode(PokerUi.RaiseMode mode) {
        if (!currentControls() || !editing || mode == raiseMode) return;
        var rules = wagerRules();
        int target = rules.validate(wager.getValue(), raiseMode) == PokerUi.Validation.VALID
                ? rules.target(wager.getValue(), raiseMode) : -1;
        raiseMode = mode;
        wager.setValue(target < 0 ? "" : Integer.toString(target - (mode == PokerUi.RaiseMode.BY ? rules.current() : 0)));
        updateControls();
        setFocused(wager);
    }

    private void cancelWager() {
        editing = false;
        wager.setValue("");
        clearFocus();
        scroll = 0;
        updateControls();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        finishSkinDeletion();
        if (v(COUNT) == 0) finishSkinImport();
        if (pendingTicks > 0) pendingTicks--;
        if (v(ERROR) != PokerMenu.Rejection.NONE.ordinal()) pendingTicks = 0;
        if (game()) {
            var state = menu.presentation();
            if (state != null) {
                boolean enabled = PokerDialogue.enabled(minecraft);
                if (initialDialogue && state.revision() == 0) dialogue.restore(state.remarks(), enabled);
                else dialogue.update(state.remarks(), enabled);
                initialDialogue = false;
            }
            dialogue.tick();
            if (logOpen) dialogue.markRead();
        } else {
            dialogue.clear();
            initialDialogue = true;
        }
        updateControls();
    }

    private void updateControls() {
        int mode = Integer.compare(v(COUNT), 0);
        boolean revisionChanged = controlsRevision != v(REVISION);
        if (revisionChanged) {
            pendingTicks = 0;
            if (editing) notice = "Table updated / Wager cancelled.";
            editing = false;
            if (mode > 0) wager.setValue("");
        }
        if (mode != previousMode) {
            editing = false;
            if (mode != 0) {
                skinLinkOpen = false;
                libraryOpen = false;
                skinDetailsOpen = skinDeleteOpen = false;
                skinImport = null;
            }
            if (mode <= 0) setLog(false);
            scroll = 0;
            wager.setValue(mode == 0 ? startingChips : "");
            previousMode = mode;
            notice = "";
        }
        int phase = game() ? v(PHASE) : -1;
        if (!help && !logOpen && phase != previousPhase) {
            scroll = 0;
        }
        previousPhase = phase;
        controlsRevision = v(REVISION);
        boolean setup = mode == 0 && !help && !logOpen && !skinLinkOpen && !libraryOpen;
        musicControls.visible = setup || mode > 0 && !help && !logOpen;
        musicControls.setX(leftPos + layout.width() - (setup ? 79 : 211));
        musicControls.setY(topPos + (setup ? 7 : 1));
        if (!musicControls.visible) closeMusic();
        boolean playing = tableView();
        boolean enabled = turn() && pendingTicks == 0;
        wager.visible = !help && !logOpen && (setup || editing);
        wager.active = wager.visible && pendingTicks == 0;
        botsButton.visible = setup;
        botsButton.active = pendingTicks == 0;
        start.visible = setup;
        resumeLocal.visible = v(COUNT) == RECOVERABLE && !help;
        resumeLocal.active = pendingTicks == 0;
        uploadSkin.visible = setup;
        uploadSkin.active = !SkinLibrary.importing();
        openSkinLink.visible = setup;
        updateSkinLinkControls();
        updateLibrary();
        var effectiveNames = setup ? setupNames() : List.<String>of();
        for (int i = 0; i < botNames.length; i++) {
            boolean visible = setup && i < bots;
            botNames[i].visible = chooseSkin[i].visible = defaultSkin[i].visible = model[i].visible = visible;
            botNames[i].active = visible && pendingTicks == 0;
            if (visible) botNames[i].setHint(Component.literal(shortLabel(effectiveNames.get(i), botNames[i].getWidth() - 10)));
            defaultSkin[i].active = visible && pendingTicks == 0;
            var selected = SkinLibrary.find(skins[i]);
            model[i].active = selected != null && !selected.legacy();
            model[i].setMessage(Component.literal(slim[i] && model[i].active ? "Slim" : "Classic"));
            String label = selected == null ? "Choose skin..." : skinDetails.label(selected);
            chooseSkin[i].setMessage(Component.literal(shortLabel(label, chooseSkin[i].getWidth() - 10)));
            chooseSkin[i].setTooltip(Tooltip.create(Component.literal(selected == null ? "Open skin library" : label + "\nOpen skin library")));
        }
        for (Button action : actions) action.visible = playing;
        actions[0].active = enabled && v(CALL) == 0;
        actions[1].active = enabled && v(CALL) > 0;
        actions[2].active = enabled && v(RAISE) != 0 && v(BET) == 0;
        actions[3].active = enabled && v(RAISE) != 0 && v(BET) > 0;
        actions[4].active = enabled;
        actions[5].active = enabled && (v(RAISE) != 0 || v(CALL) >= v(SEATS));
        next.visible = end.visible = odds.visible = playing;
        next.active = v(NEXT_ALLOWED) != 0 && pendingTicks == 0;
        end.active = pendingTicks == 0;
        odds.setMessage(Component.literal(showEquity ? "Equity: on" : "Equity: off"));
        confirm.visible = cancel.visible = editing && !help;
        back.visible = help || logOpen && !dockedLog();
        close.visible = !editing && !skinLinkOpen && !libraryOpen;
        info.visible = !skinLinkOpen && !libraryOpen;
        modeBy.visible = modeTo.visible = editing && !help;
        modeBy.active = raiseMode != PokerUi.RaiseMode.BY;
        modeTo.active = raiseMode != PokerUi.RaiseMode.TO;
        modeBy.setMessage(Component.literal(raiseMode == PokerUi.RaiseMode.BY ? "> Raise By" : "Raise By"));
        modeTo.setMessage(Component.literal(raiseMode == PokerUi.RaiseMode.TO ? "> Raise To" : "Raise To"));
        int actionY = tableView() ? table().footerTop() : layout.footerTop() + 27;
        for (Button action : actions) { action.setY(topPos + actionY); action.setHeight(tableView() ? 18 : 20); }
        for (Button navigation : new Button[] {next, end, odds, close}) {
            navigation.setY(topPos + layout.height() - (tableView() ? 21 : 25));
            navigation.setHeight(tableView() ? 18 : 20);
        }
        info.setY(topPos + (tableView() ? 1 : 7));
        info.setHeight(tableView() ? 18 : 20);
        boolean dialogueEnabled = PokerDialogue.enabled(minecraft);
        dialogueToggle.visible = !help && !editing && (game() || setup);
        dialogueToggle.setMessage(Component.literal(dialogueEnabled ? "Dialogue: on" : "Dialogue: off"));
        logButton.visible = (playing || logOpen) && dialogueEnabled;
        logButton.setMessage(Component.literal(logOpen ? "Hide log" : "Log"));
        int unread = dialogue.unread();
        logButton.setTooltip(unread == 0 ? null : Tooltip.create(Component.literal(unread + " unread "
                + (unread == 1 ? "remark" : "remarks"))));
        up.setX(leftPos + (dockedLog() ? dockX() + LOG_WIDTH : layout.width()) - 23);
        down.setX(up.getX());
        if (!dialogueEnabled) dialogue.update(List.of(), false);
        updateAmountControls();
        updateEquity();
        // Measure before the widgets render, so a view change cannot leave stale scroll buttons.
        contentHeight = drawContent(null);
        updateScrollControls();
    }

    private void updateAmountControls() {
        int target = PokerUi.amount(wager.getValue());
        start.active = target >= 100 && target <= Holdem.MAX_STACK && pendingTicks == 0 && validBotNames();
        confirm.active = editing && pendingTicks == 0
                && wagerRules().validate(wager.getValue(), raiseMode) == PokerUi.Validation.VALID;
        wagerSlider.visible = editing && !help;
        wagerSlider.active = wagerSlider.visible && wagerRules().available()
                && wagerRules().legalMinimumInput(raiseMode) < wagerRules().maximumInput(raiseMode);
        if (wagerSlider.visible) wagerSlider.syncFromField();
    }

    private final class WagerSlider extends AbstractSliderButton {
        private WagerSlider(int x, int y, int width) {
            super(x, y, width, 18, Component.literal("Wager slider"), 0);
        }

        private void syncFromField() {
            value = wagerRules().sliderPosition(PokerUi.amount(wager.getValue()), raiseMode);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Wager slider"));
        }

        @Override
        protected void applyValue() {
            wager.setValue(Integer.toString(wagerRules().sliderInput(value, raiseMode)));
        }
    }

    private boolean validBotNames() {
        for (int i = 0; i < bots; i++) if (!PokerIdentity.validName(names[i].strip())) return false;
        return true;
    }

    private void updateScrollControls() {
        int max = tableView() && !logOpen ? 0 : Math.max(0, contentHeight - layout.bodyHeight());
        scroll = Math.max(0, Math.min(scroll, max));
        up.visible = down.visible = max > 0;
        up.active = scroll > 0;
        down.active = scroll < max;
    }

    private void scrollBy(int delta) { scroll += delta; updateScrollControls(); }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (musicOpen()) return super.mouseScrolled(x, y, horizontal, vertical);
        if (libraryOpen && x >= leftPos && x < leftPos + layout.width()
                && y >= topPos + libraryRowY(0) && y < topPos + layout.footerTop()) {
            if (vertical != 0) scrollLibrary(vertical < 0 ? 1 : -1);
            return true;
        }
        int start = leftPos + (dockedLog() ? dockX() : 0);
        int end = start + (dockedLog() ? LOG_WIDTH : layout.width());
        if ((!tableView() || dockedLog()) && x >= start && x < end && y >= topPos + layout.bodyTop()
                && y < topPos + layout.bodyBottom()) {
            scrollBy((int) (-vertical * 30));
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        boolean wasEditing = editing;
        boolean wasSkinLinkOpen = skinLinkOpen;
        boolean wasLibraryOpen = libraryOpen;
        var previousRaiseMode = raiseMode;
        boolean handled = super.mouseClicked(event, doubleClick);
        // Vanilla focuses the clicked button after its handler returns. Transfer focus afterwards.
        if (editing && (!wasEditing || previousRaiseMode != raiseMode)) setFocused(wager);
        if (skinLinkOpen && !wasSkinLinkOpen) setFocused(skinUrl);
        if (libraryOpen && !wasLibraryOpen) setFocused(skinSearch);
        return handled;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (musicOpen()) return super.keyPressed(event);
        if (libraryOpen && event.key() == GLFW.GLFW_KEY_ESCAPE) {
            backFromSkinLibrary();
            return true;
        }
        if (TableTextInput.handle(minecraft, getFocused(), event)) return true;
        if (libraryOpen && (event.key() == GLFW.GLFW_KEY_PAGE_DOWN || event.key() == GLFW.GLFW_KEY_PAGE_UP)) {
            scrollLibrary(event.key() == GLFW.GLFW_KEY_PAGE_DOWN ? libraryRows.length : -libraryRows.length);
            return true;
        }
        if (skinLinkOpen && event.key() == GLFW.GLFW_KEY_ESCAPE) {
            closeSkinLink();
            return true;
        }
        if (event.key() == GLFW.GLFW_KEY_ESCAPE && (editing || help || logOpen)) {
            if (help || logOpen) closePanel();
            else cancelWager();
            return true;
        }
        if (getFocused() instanceof EditBox field && field.visible) {
            // A wager requires an explicit Confirm. Inventory bindings must not close a text edit.
            if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) return true;
        }
        if (event.key() == GLFW.GLFW_KEY_PAGE_DOWN || event.key() == GLFW.GLFW_KEY_PAGE_UP) {
            scrollBy(event.key() == GLFW.GLFW_KEY_PAGE_DOWN ? layout.bodyHeight() - 12 : 12 - layout.bodyHeight());
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    protected boolean hasClickedOutside(double x, double y, int left, int top) {
        int right = leftPos + (dockedLog() ? dockX() + LOG_WIDTH : layout.width());
        return x < leftPos || y < topPos || x >= right || y >= topPos + layout.height();
    }

    @Override
    public void removed() {
        if (equityResult != null) equityResult.cancel(false);
        equityResult = null;
        equityView = null;
        super.removed();
    }

    private void updateEquity() {
        PokerEquity.Perspective view = equityPerspective();
        if (Objects.equals(equityView, view)) return;
        if (equityResult != null) equityResult.cancel(false);
        equityView = view;
        equityResult = view == null ? null : CompletableFuture.supplyAsync(
                () -> PokerEquity.estimate(view, 3_000, new Random()));
    }

    private PokerEquity.Perspective equityPerspective() {
        if (!showEquity || !game() || complete()
                || v(SEATS + 2) == Holdem.Status.FOLDED.ordinal()) return null;
        int opponents = 0;
        for (int seat = 1; seat < v(COUNT); seat++) {
            var status = Holdem.Status.values()[v(SEATS + seat * SEAT_SIZE + 2)];
            if (status == Holdem.Status.ACTIVE || status == Holdem.Status.ALL_IN) opponents++;
        }
        List<Card> hole = decode(HOLE, 2), board = decode(BOARD, 5);
        var known = new java.util.HashSet<>(hole);
        known.addAll(board);
        if (opponents == 0 || hole.size() != 2 || board.size() > 0 && board.size() < 3
                || known.size() != hole.size() + board.size()) return null;
        return new PokerEquity.Perspective(hole, board, opponents);
    }

    private List<Card> decode(int field, int count) {
        List<Card> cards = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int code = v(field + i) - 1;
            if (code >= 0) cards.add(new Card(code % 13 + 2, Card.Suit.values()[code / 13]));
        }
        return cards;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractBackground(graphics, mouseX, mouseY, delta);
        graphics.fill(leftPos, topPos, leftPos + layout.width(), topPos + layout.height(), 0xff51362a);
        graphics.fill(leftPos + 3, topPos + 3, leftPos + layout.width() - 3, topPos + layout.height() - 3, 0xff174c36);
        graphics.fill(leftPos + 6, topPos + (tableView() ? table().footerTop() : layout.footerTop()) - 2,
                leftPos + layout.width() - 6, topPos + layout.height() - 6, 0xff103b2b);
        graphics.nextStratum();
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        graphics.nextStratum();
        if (tableView()) {
            fitText(graphics, title.getString() + " / Hand " + v(HAND), 8, 5, layout.width() - 225, GOLD);
            drawGame(graphics);
            if (dockedLog()) drawDockedLog(graphics);
            drawUnreadBadge(graphics);
            seatTooltip(graphics, mouseX, mouseY);
            return;
        }
        if (v(COUNT) == 0 && !help) {
            if (libraryOpen) drawLibrary(graphics);
            else if (skinLinkOpen) drawSkinLink(graphics);
            else {
                drawSetup(graphics);
                drawFooter(graphics);
            }
            return;
        }
        text(graphics, help ? "Poker help" : logOpen ? "Bot dialogue"
                : editing ? v(BET) == 0 ? "Bet" : "Raise" : title.getString(), 10, 10, GOLD);
        if (!help && game()) {
            text(graphics, "Hand " + v(HAND) + " / " + phaseName(), 10, 27, INK);
            right(graphics, "Pot: " + chips(POT), layout.width() - 10, 27, GOLD);
        }
        graphics.enableScissor(8, layout.bodyTop(), layout.width() - 26, layout.bodyBottom());
        graphics.pose().pushMatrix();
        graphics.pose().translate(0, layout.bodyTop() - scroll);
        drawContent(graphics);
        graphics.pose().popMatrix();
        graphics.disableScissor();
        if (up.visible) {
            int x = layout.width() - 15;
            int trackTop = layout.bodyTop() + 23, trackBottom = layout.bodyBottom() - 23;
            graphics.fill(x, trackTop, x + 2, trackBottom, 0xff2e7053);
            int thumb = trackTop + (trackBottom - trackTop - 6) * scroll / Math.max(1, contentHeight - layout.bodyHeight());
            graphics.fill(x - 1, thumb, x + 3, thumb + 6, GOLD);
        }
        drawFooter(graphics);
    }

    private void drawUnreadBadge(GuiGraphicsExtractor graphics) {
        int count = dialogue.unread();
        if (!logButton.visible || logOpen || count == 0) return;
        graphics.nextStratum();
        int x = logButton.getRight() - leftPos - 4, y = 7;
        for (int dy = -7; dy <= 7; dy++) {
            int radius = (int) Math.sqrt(49 - dy * dy);
            graphics.fill(x - radius, y + dy, x + radius + 1, y + dy + 1, 0xffc52935);
        }
        String number = Integer.toString(count);
        text(graphics, number, x - font.width(number) / 2, y - 4, 0xffffffff);
    }

    private int drawContent(GuiGraphicsExtractor graphics) {
        if (help) return drawHelp(graphics);
        if (logOpen) return drawDialogue(graphics);
        if (editing) return drawWagerHelp(graphics);
        if (game()) return drawGame(graphics);
        return switch (v(COUNT)) {
            case RECOVERABLE -> paragraph(graphics, "This table was saved under a different player profile. "
                    + "In this private world, you can resume it with the same cards, chips, and bots.", 0, INK);
            case LOCKED -> paragraph(graphics, "This table has another player's saved game.", 0, INK);
            default -> 0;
        };
    }

    private void drawSetup(GuiGraphicsExtractor graphics) {
        text(graphics, "Poker setup", 10, 9, GOLD);
        SkinLibrary.face(graphics, heroSkin(), 10, 27, 15);
        text(graphics, "You", 30, 30, GREEN);
        String catalog = SkinLibrary.loading() ? "Loading..." : "Skins " + SkinLibrary.catalog().skins().size();
        fitText(graphics, catalog, 58, 34, layout.width() - 243, MUTED);
        for (int i = 0; i < bots; i++) {
            int y = setupRow(i);
            SkinLibrary.face(graphics, SkinLibrary.bot(minecraft, choice(i)), 10, y + 2, 16);
        }
        boolean invalid = !validBotNames();
        String hint = invalid ? "Use up to 16 letters, digits, spaces, hyphens, underscores or apostrophes."
                : SkinLibrary.catalog().rejected() > 0 ? SkinLibrary.catalog().rejected() + " invalid PNGs skipped. Add skins to poker-skins."
                : SkinLibrary.catalog().limited() ? "Skin list limit reached. Remove unused PNGs and refresh."
                : "Import a PNG or open a bot's skin library to browse and search.";
        fitText(graphics, hint, 10, Math.min(layout.footerTop() - 9, setupRow(bots - 1) + 23),
                layout.width() - 20, invalid ? ERROR_COLOR : MUTED);
    }

    private void drawLibrary(GuiGraphicsExtractor graphics) {
        if (skinDeleteOpen || skinDetailsOpen) {
            var skin = SkinLibrary.find(selectedSkin);
            text(graphics, skinDeleteOpen ? "Delete this skin?" : "Edit skin details", 10, 12, GOLD);
            if (skin != null) {
                SkinLibrary.face(graphics, SkinLibrary.bot(minecraft, new PokerIdentity("", skin.key(), false)), 10, 35, 24);
                fitText(graphics, skinDetails.label(skin), 41, 43, layout.width() - 51, INK);
            }
            if (skinDeleteOpen) {
                paragraphAt(graphics, "This removes matching PNGs from poker-skins. "
                        + "Files outside that folder are kept.", 69, MUTED);
                fitText(graphics, skinDeletion == null ? libraryMessage : "Removing skin...", 10,
                        layout.footerTop() + 39, layout.width() - 20, MUTED);
                return;
            }
            text(graphics, "Custom name", 10, layout.footerTop() + 3, INK);
            text(graphics, "Tags (comma-separated)", layout.width() / 2 + 5, layout.footerTop() + 3, INK);
            fitText(graphics, libraryMessage, 10, layout.footerTop() + 39, layout.width() - 20, MUTED);
            return;
        }
        String name = choice(skinTarget).name();
        fitText(graphics, "Skin library / Bot " + (skinTarget + 1) + (name.isEmpty() ? "" : " / " + name),
                10, 12, layout.width() - 120, GOLD);
        if (filteredSkins.isEmpty()) {
            text(graphics, searchText.isBlank() ? "No skins yet. Choose Import PNG to add one." : "No skins match this search.",
                    10, libraryRowY(0) + 3, MUTED);
        }
        for (int row = 0; row < libraryRows.length && libraryOffset + row < filteredSkins.size(); row++) {
            var skin = filteredSkins.get(libraryOffset + row);
            SkinLibrary.face(graphics, SkinLibrary.bot(minecraft, new PokerIdentity("", skin.key(), false)),
                    11, libraryRowY(row) + 1, 16);
        }
        fitText(graphics, libraryMessage, 10, layout.footerTop() + 39, layout.width() - 20, MUTED);
    }

    private void drawSkinLink(GuiGraphicsExtractor graphics) {
        text(graphics, "Import a bot skin", 10, 10, GOLD);
        paragraphAt(graphics, "Paste a public skin page or direct PNG link.", 30, INK);
        String targetName = choice(skinTarget).name();
        if (!targetName.isEmpty()) fitText(graphics, targetName, 10, 78, layout.width() - 20, MUTED);
        String status = skinImport != null ? "Downloading skin..." : SkinLibrary.importing() ? "Finishing the previous import..."
                : !skinLinkError.isEmpty() ? skinLinkError
                : !skinUrlText.isBlank() && !PokerSkinLinks.validLink(skinUrlText) ? "Enter a public HTTPS skin link."
                : "Imported skins are saved in your local library.";
        paragraphAt(graphics, status, 119, skinLinkError.isEmpty() ? MUTED : ERROR_COLOR);
    }

    private int drawDialogue(GuiGraphicsExtractor graphics) {
        var lines = dialogue.lines();
        int width = (dockedLog() ? LOG_WIDTH : layout.width()) - 42;
        if (lines.isEmpty()) return paragraph(graphics, "No remarks yet.", 0, MUTED, width);
        int y = 0, hand = -1;
        for (var line : lines.reversed()) {
            if (line.hand() != hand) {
                if (hand >= 0) y += 5;
                hand = line.hand();
                y = paragraph(graphics, "Hand " + hand, y, GOLD, width);
            }
            String key = "screen.minigames.poker.dialogue." + line.event().name().toLowerCase(Locale.ROOT) + "." + line.variant();
            y = paragraph(graphics, name(line.seat()) + "   " + Component.translatable(key).getString(), y, INK, width);
        }
        return y;
    }

    private void drawDockedLog(GuiGraphicsExtractor graphics) {
        int x = dockX();
        graphics.fill(x, 0, x + LOG_WIDTH, layout.height(), 0xff51362a);
        graphics.fill(x + 3, 3, x + LOG_WIDTH - 3, layout.height() - 3, 0xff103b2b);
        graphics.nextStratum();
        text(graphics, "Bot dialogue", x + 10, 10, GOLD);
        text(graphics, "Newest first", x + 10, 25, MUTED);
        graphics.enableScissor(x + 8, layout.bodyTop(), x + LOG_WIDTH - 26, layout.bodyBottom());
        graphics.pose().pushMatrix();
        graphics.pose().translate(x, layout.bodyTop() - scroll);
        drawDialogue(graphics);
        graphics.pose().popMatrix();
        graphics.disableScissor();
    }

    private String phaseName() {
        return switch (Holdem.Phase.values()[v(PHASE)]) {
            case PREFLOP -> "Preflop";
            case FLOP -> "Flop";
            case TURN -> "Turn";
            case RIVER -> "River";
            case COMPLETE -> "Complete";
        };
    }

    private int drawGame(GuiGraphicsExtractor g) {
        if (g == null) return 0;
        var table = table();
        var board = table.board();
        if (!table.compact()) {
            g.fill(192, 126, layout.width() - 192, 270, 0xff12452f);
            g.outline(192, 126, layout.width() - 384, 144, 0xff37684c);
        }
        for (int seat = 0; seat < v(COUNT); seat++) drawSeat(g, seat);
        String pot = phaseName() + " / Pot: " + chips(POT);
        if (complete()) {
            int paid = 0;
            for (int seat = 0; seat < v(COUNT); seat++) paid += v(SEATS + seat * SEAT_SIZE + 3);
            pot = "Complete / Awarded: " + PokerUi.chips(paid);
        } else if (v(SIDE_POTS) > 0) pot += " / Side pots: " + chips(SIDE_POTS);
        int statsX = table.compact() ? 8 : 192;
        int statsWidth = table.compact() ? layout.width() - 16 : layout.width() - 384;
        centeredFit(g, pot, statsX, board.y() - 22, statsWidth, GOLD);
        String detail = turn() ? "Your turn" : complete() ? "Gold outline = pot recipient" : "";
        int color = MUTED;
        if (v(ERROR) != PokerMenu.Rejection.NONE.ordinal()) {
            detail = Component.translatable("screen.minigames.poker.rejection."
                    + PokerMenu.Rejection.values()[v(ERROR)].name().toLowerCase(Locale.ROOT)).getString();
            color = ERROR_COLOR;
        } else if (!notice.isEmpty()) {
            detail = notice;
            color = ERROR_COLOR;
        } else if (equityResult != null) {
            var estimate = equityResult.getNow(null);
            detail = estimate == null ? "Estimating equity..." : String.format(Locale.ROOT,
                    "Outright win: %.1f%% / Equity: %.1f%%", estimate.win() * 100, estimate.equity() * 100);
        }
        centeredFit(g, detail, statsX, board.y() - 11, statsWidth, color);
        drawCards(g, BOARD, 5, board.x(), board.y(), board.height());
        if (!complete()) {
            if (table.compact()) {
                text(g, "To match", 8, board.y() + 2, MUTED);
                text(g, chips(BET), 8, board.y() + 13, INK);
                text(g, "Call adds", layout.width() - 68, board.y() + 2, MUTED);
                text(g, PokerUi.chips(Math.min(v(CALL), v(SEATS))), layout.width() - 68, board.y() + 13, INK);
            } else centeredFit(g, "To match: " + chips(BET) + " / Call adds: "
                    + PokerUi.chips(Math.min(v(CALL), v(SEATS))), 10, board.y() + 50, layout.width() - 20, INK);
        } else {
            int returned = 0, refundSeat = -1, recipients = 0;
            for (int seat = 0; seat < v(COUNT); seat++) {
                int field = SEATS + seat * SEAT_SIZE;
                if (v(field + 3) > 0) recipients++;
                if (v(field + 4) > 0) { returned += v(field + 4); refundSeat = seat; }
            }
            String refundName = refundSeat < 0 ? "Back" : name(refundSeat) + " back";
            if (table.compact()) {
                fitText(g, refundName, 8, board.y() + 2, board.x() - 12, MUTED);
                text(g, PokerUi.chips(returned), 8, board.y() + 13, INK);
                text(g, "Recipients", layout.width() - 68, board.y() + 2, MUTED);
                text(g, Integer.toString(recipients), layout.width() - 68, board.y() + 13, GOLD);
            } else centeredFit(g, refundName + ": " + PokerUi.chips(returned) + " / Pot recipients: " + recipients,
                    10, board.y() + 50, layout.width() - 20, INK);
        }
        return 0;
    }

    private String roles(int seat) {
        return (seat == v(DEALER) ? "D " : "") + (seat == v(SMALL) ? "SB" : "")
                + (seat == v(BIG) ? "BB" : "");
    }

    private String status(int seat) {
        int field = SEATS + seat * SEAT_SIZE;
        if (seat == v(ACTOR)) return "To act";
        if (complete() && v(field + 3) > 0) return "Winner";
        return switch (Holdem.Status.values()[v(field + 2)]) {
            case ACTIVE -> complete() ? "Finished" : lastAction(seat, "In hand");
            case FOLDED -> "Folded";
            case ALL_IN -> complete() ? "Showed" : lastAction(seat, "All-in");
            case ELIMINATED -> "Out";
        };
    }

    /** The seat's latest public action this hand. It stays after a street ends so bot turns remain visible. */
    private String lastAction(int seat, String fallback) {
        int value = v(SEATS + seat * SEAT_SIZE + SEAT_ACTION);
        var action = PokerMenu.decodeAction(value);
        if (action == null) return fallback;
        String amount = PokerUi.chips(PokerMenu.decodeActionAmount(value));
        return switch (action) {
            case CHECK -> "Check";
            case CALL -> "Call " + amount;
            case BET -> "Bet " + amount;
            case RAISE -> "Raise to " + amount;
            case ALL_IN -> "All-in " + amount;
            case FOLD -> "Folded";
        };
    }

    private String rankName(int seat) {
        int rank = v(SEATS + seat * SEAT_SIZE + SEAT_RANK);
        return rank == 0 ? "" : Component.translatable("screen.minigames.poker.rank."
                + HandRank.Category.values()[rank - 1].name().toLowerCase(Locale.ROOT)).getString();
    }

    private void drawSeat(GuiGraphicsExtractor g, int seat) {
        var table = table();
        var panel = table.seat(seat, v(COUNT));
        var cards = table.cards(seat, v(COUNT));
        int field = SEATS + seat * SEAT_SIZE;
        boolean winner = complete() && v(field + 3) > 0;
        boolean actor = seat == v(ACTOR);
        int color = switch (Holdem.Status.values()[v(field + 2)]) {
            case ACTIVE -> INK;
            case FOLDED -> 0xffa8b4b1;
            case ALL_IN -> GOLD;
            case ELIMINATED -> 0xffd79f9f;
        };
        g.nextStratum();
        g.fill(panel.x(), panel.y(), panel.right(), panel.bottom(), seat == 0 ? 0xff205c49 : 0xff103b2b);
        g.outline(panel.x(), panel.y(), panel.width(), panel.height(), winner || actor ? GOLD : 0xff3b7456);
        g.nextStratum();
        String name = name(seat);
        var appearance = seat == 0 ? heroSkin() : SkinLibrary.bot(minecraft, bot(seat));
        SkinLibrary.face(g, appearance, panel.x() + 4, panel.y() + 2, 10);
        if (table.compact() && seat == 0) {
            fitText(g, name + " " + roles(seat) + " / " + status(seat), panel.x() + 17, panel.y() + 3, 96,
                    winner || actor ? GOLD : GREEN);
            text(g, "Chips: " + chips(field), panel.x() + 4, panel.y() + 13, color);
            text(g, "Wager: " + chips(field + 1), panel.x() + 4, panel.y() + 23, color);
            int resultX = panel.x() + 184, resultWidth = panel.width() - 188;
            fitText(g, rankName(seat), resultX, panel.y() + 3, resultWidth, GOLD);
            if (complete()) {
                fitText(g, "Award: " + chips(field + 3), resultX, panel.y() + 13, resultWidth, winner ? GOLD : INK);
                fitText(g, "Back: " + chips(field + 4), resultX, panel.y() + 23, resultWidth, MUTED);
            }
        } else {
            String roles = roles(seat);
            fitText(g, name, panel.x() + 17, panel.y() + 3, panel.width() - 24 - font.width(roles),
                    seat == 0 ? GREEN : winner ? GOLD : INK);
            right(g, roles, panel.right() - 4, panel.y() + 3, MUTED);
            text(g, "Chips: " + chips(field), panel.x() + 4, panel.y() + 13, color);
            text(g, "Wager: " + chips(field + 1), panel.x() + 4, panel.y() + 23, color);
            fitText(g, complete() && !rankName(seat).isEmpty() ? rankName(seat) : status(seat),
                    panel.x() + 4, panel.y() + 33, panel.width() - 8, winner || actor ? GOLD : color);
            if (complete()) {
                String result = "Award: " + chips(field + 3);
                if (v(field) == 0 && v(field + 3) == 0) result += " / Out";
                fitText(g, result, panel.x() + 4, panel.y() + (table.compact() ? 67 : 74), panel.width() - 8, winner ? GOLD : color);
            }
        }
        drawCards(g, seat == 0 ? HOLE : field + 5, 2, cards.x(), cards.y(), cards.height());
    }

    private void fitText(GuiGraphicsExtractor g, String value, int x, int y, int width, int color) {
        if (g == null || value.isEmpty()) return;
        float scale = Math.min(1f, (float) width / Math.max(1, font.width(value)));
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        text(g, value, 0, 0, color);
        g.pose().popMatrix();
    }

    private void centeredFit(GuiGraphicsExtractor g, String value, int x, int y, int width, int color) {
        int used = Math.min(width, font.width(value));
        fitText(g, value, x + (width - used) / 2, y, width, color);
    }

    private void seatTooltip(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        for (int seat = 0; seat < v(COUNT); seat++) {
            var panel = table().seat(seat, v(COUNT));
            if (mouseX < leftPos + panel.x() || mouseX >= leftPos + panel.right()
                    || mouseY < topPos + panel.y() || mouseY >= topPos + panel.bottom()) continue;
            int field = SEATS + seat * SEAT_SIZE;
            var lines = new ArrayList<Component>();
            lines.add(Component.literal(name(seat) + " " + roles(seat) + " / " + status(seat)));
            lines.add(Component.literal("Chips: " + chips(field) + " / Street wager: " + chips(field + 1)));
            if (!rankName(seat).isEmpty()) lines.add(Component.literal(rankName(seat)));
            if (complete()) lines.add(Component.literal("Pot award: " + chips(field + 3) + " / Uncalled returned: " + chips(field + 4)));
            g.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
        }
    }
    private int drawWagerHelp(GuiGraphicsExtractor g) {
        var rules = wagerRules();
        int y = paragraph(g, v(BET) == 0 ? "Opening bet: with nothing to match, both modes enter the bet amount."
                : raiseMode == PokerUi.RaiseMode.BY
                ? "Raise By: increase the current highest street wager by this amount."
                : "Raise To: enter your final total wager on this street.", 0, GOLD);
        y = paragraph(g, "To match: " + chips(BET) + " / Already in: " + chips(SEATS + 1), y, INK);
        y = paragraph(g, "Full minimum: " + PokerUi.chips(rules.minimumInput(raiseMode))
                + " / Maximum: " + PokerUi.chips(rules.maximumInput(raiseMode)), y, INK);
        return paragraph(g, rules.shortAllInOnly() ? "Only " + PokerUi.chips(rules.maximumInput(raiseMode)) + " (short all-in) is legal."
                : "The preview includes any call needed, minus chips already in. Confirm commits; Cancel changes nothing.", y, MUTED);
    }

    private int drawHelp(GuiGraphicsExtractor g) {
        int y = 0;
        for (String key : List.of("wager", "call", "limits", "short", "win", "equity", "pots", "results", "positions", "session")) {
            y = paragraph(g, Component.translatable("screen.minigames.poker.help." + key + ".title").getString(), y, GOLD);
            y = paragraph(g, Component.translatable("screen.minigames.poker.help." + key).getString(), y, INK) + 7;
        }
        return y;
    }

    private void drawFooter(GuiGraphicsExtractor g) {
        int y = layout.footerTop();
        if (help) {
            paragraphAt(g, "Scroll for more / Back returns to your game.", y + 5, MUTED);
            return;
        }
        if (logOpen) {
            paragraphAt(g, "Newest first. Scroll to read earlier remarks.", y + 5, MUTED);
            return;
        }
        if (editing) {
            text(g, v(BET) == 0 ? "Bet amount / whole chips"
                    : raiseMode == PokerUi.RaiseMode.BY ? "Raise By / increase" : "Raise To / street total", 10, y + 3, GOLD);
            PokerUi.Validation validation = wagerRules().validate(wager.getValue(), raiseMode);
            String feedback = switch (validation) {
                case VALID -> "Total: " + PokerUi.chips(wagerRules().target(wager.getValue(), raiseMode))
                        + " / Adds: " + PokerUi.chips(wagerRules().additional(wager.getValue(), raiseMode));
                case EMPTY -> "Enter an amount, then choose Confirm.";
                case WHOLE_CHIPS -> "Use whole chips (digits only).";
                case UNAVAILABLE -> "Betting is unavailable on this turn.";
                case ABOVE_CURRENT -> raiseMode == PokerUi.RaiseMode.BY ? "Enter a positive increase." : "Enter more than " + chips(BET) + ".";
                case MINIMUM -> wagerRules().shortAllInOnly() ? "Only the all-in amount " + PokerUi.chips(wagerRules().maximumInput(raiseMode)) + " is legal."
                        : "Minimum amount: " + PokerUi.chips(wagerRules().minimumInput(raiseMode)) + ".";
                case MAXIMUM -> "Maximum amount: " + PokerUi.chips(wagerRules().maximumInput(raiseMode)) + ".";
            };
            fitText(g, feedback, 10, y + 63, layout.width() - 20,
                    validation == PokerUi.Validation.VALID ? GREEN : ERROR_COLOR);
            return;
        }
        if (v(COUNT) == 0) {
            text(g, "Starting chips per player", 10, y + 3, GOLD);
            int value = PokerUi.amount(wager.getValue());
            text(g, value >= 100 && value <= Holdem.MAX_STACK ? "100 to 1,000,000 / Blinds 10 / 20"
                    : "Enter 100 to 1,000,000 whole chips.", 10, y + 41, value >= 100 && value <= Holdem.MAX_STACK ? MUTED : ERROR_COLOR);
        }
    }

    private int paragraph(GuiGraphicsExtractor g, String value, int y, int color) {
        return paragraph(g, value, y, color, layout.width() - 42);
    }

    private int paragraph(GuiGraphicsExtractor g, String value, int y, int color, int width) {
        var lines = font.split(Component.literal(value), width);
        for (var line : lines) { if (g != null) g.text(font, line, 10, y, color, false); y += 11; }
        return y + 4;
    }

    private void paragraphAt(GuiGraphicsExtractor g, String value, int y, int color) {
        paragraph(g, value, y, color);
    }

    private void drawCards(GuiGraphicsExtractor g, int field, int count, int x, int y) {
        drawCards(g, field, count, x, y, PokerUi.CARD_HEIGHT);
    }

    private void drawCards(GuiGraphicsExtractor g, int field, int count, int x, int y, int height) {
        if (g == null) return;
        int width = PokerUi.cardWidth(height);
        g.nextStratum();
        for (int i = 0; i < count; i++) {
            int code = v(field + i), left = x + i * (width + PokerUi.CARD_GAP);
            g.fill(left, y, left + width, y + height, code > 0 ? 0xfff5f1e4 : 0xff123627);
            g.outline(left, y, width, height, code > 0 ? 0xffb4b6a2 : 0xff3c7155);
        }
        g.nextStratum();
        for (int i = 0; i < count; i++) {
            int code = v(field + i), left = x + i * (width + PokerUi.CARD_GAP);
            if (code <= 0) continue;
            int color = PokerUi.cardColor(code);
            g.pose().pushMatrix();
            g.pose().translate(left, y);
            float scale = (float) height / PokerUi.CARD_HEIGHT;
            g.pose().scale(scale, scale);
            g.text(font, PokerUi.rank(code), 2, 2, color, false);
            // Original pixel silhouettes work with every Minecraft font/resource pack.
            for (int py = 0; py < 9; py++) {
                for (int px = 0; px < 7; px++) {
                    if (PokerUi.suitPixel(code, px, py)) g.fill(6 + px, 16 + py, 7 + px, 17 + py, color);
                }
            }
            g.pose().popMatrix();
        }
        g.nextStratum();
    }

    private String chips(int field) { return PokerUi.chips(v(field)); }
    private void text(GuiGraphicsExtractor g, String text, int x, int y, int color) {
        if (g != null) g.text(font, text, x, y, color, false);
    }
    private void right(GuiGraphicsExtractor g, String text, int right, int y, int color) { text(g, text, right - font.width(text), y, color); }
}
