package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.game.relay.ColorRelay;
import io.github.rnpmat08.minigames.game.relay.RelayCard;
import io.github.rnpmat08.minigames.menu.RelayMenu;
import io.github.rnpmat08.minigames.menu.RelayNetwork;
import io.github.rnpmat08.minigames.client.poker.SkinLibrary;
import io.github.rnpmat08.minigames.client.poker.PokerSkinDetails;
import io.github.rnpmat08.minigames.client.poker.PokerSkinFiles;
import io.github.rnpmat08.minigames.client.poker.PokerSkinLinks;
import io.github.rnpmat08.minigames.client.poker.SkinFilePicker;
import io.github.rnpmat08.minigames.game.poker.PokerIdentity;
import java.nio.file.Path;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Objects;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

import static io.github.rnpmat08.minigames.game.relay.ColorRelay.HUMAN;
import static io.github.rnpmat08.minigames.game.relay.ColorRelay.Phase;
import static io.github.rnpmat08.minigames.menu.RelayNetwork.Action;

public final class RelayScreen extends MusicTableScreen<RelayMenu> {
    private static final List<net.minecraft.resources.Identifier> CARD_TEXTURES = java.util.stream.IntStream
            .range(0, RelayCard.FACE_COUNT).mapToObj(RelayCard::fromId).map(RelayScreen::cardTexture).toList();
    private static final int PAPER = 0xFFF5E9CF;
    private static final int GOLD = 0xFFEBC477;
    private static final int MUTED = 0xFFAAC1B6;
    private static final int FELT = 0xFF17322F;
    private static final int INSET = 0xFF102824;
    private static final int BORDER = 0xFF58796A;
    private static final int WARNING = 0xFFFF9E80;
    private RelayLayout layout;
    private long renderedRevision = -1;
    private static boolean autoSort;
    private final RelayHand hand = new RelayHand();
    private int handOffset;
    private int keyboardCard = -1;
    private boolean selectKeyDown;
    private UUID submittedReaction;
    private int catchSequence;
    private ColorRelay.View renderedGame;
    private UUID receivedNotice;
    private final java.util.ArrayDeque<ColorRelay.CatchNotice> pendingNotices = new java.util.ArrayDeque<>();
    private ColorRelay.CatchNotice displayedNotice;
    private int noticeTicks;
    private long applyingProfiles = -1;
    private List<PokerIdentity> expectedProfiles = List.of();
    private boolean confirmSetup;
    private Button play;
    private Button catchButton;
    private final String[] names = {"", "", ""};
    private final String[] skins = {"", "", ""};
    private final boolean[] slim = new boolean[3];
    private final String[] previewSkins = {"", "", ""};
    private final boolean[] previewSlim = new boolean[3];
    private String[] originalNames;
    private int profile = -1;
    private boolean choosingSkin;
    private int libraryOffset;
    private boolean revealPreview;
    private String highlightedSkin = "";
    private String search = "", source = "", customizationMessage = "";
    private PokerSkinDetails skinDetails;
    private boolean loadedProfiles;
    private boolean enteringLink, editingSkin, confirmingDelete;
    private java.util.concurrent.CompletableFuture<Path> fileSelection;
    private String skinKey = "", skinName = "", skinTags = "";
    private PokerSkinFiles.Catalog displayedCatalog;

    public RelayScreen(RelayMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 336, 216);
    }

    @Override
    protected void init() {
        super.init();
        var state = menu.state();
        var setup = PokerUi.layout(width, height);
        layout = state != null && !state.occupied() && state.game() == null
                ? new RelayLayout(setup.width(), setup.height(), true)
                : new RelayLayout(Math.min(336, width - 8), Math.min(216, height - 8));
        leftPos = (width - layout.width()) / 2;
        topPos = (height - layout.height()) / 2;
        play = null;
        catchButton = null;
        updateSelection(state);
        if (state == null || state.occupied()) {
            button("Close", 12, 192, layout.width() - 24, this::onClose);
            return;
        }
        if (state.game() == null) {
            if (profile >= 0) {
                buildProfiles(state);
                return;
            }
            if (skinDetails == null) {
                skinDetails = new PokerSkinDetails(minecraft.gameDirectory.toPath());
                SkinLibrary.refresh(minecraft);
            }
            mountMusic(leftPos + layout.width() - 52, topPos + 5, leftPos + layout.width(), topPos, true);
            buildProfileRows(state);
            return;
        }
        if (confirmSetup) {
            footer("End round", 0, 2, () -> {
                confirmSetup = false;
                send(Action.SETUP, 0);
                rebuildWidgets();
            });
            footer("Continue", 1, 2, this::toggleConfirmation);
            return;
        }
        var game = state.game();
        if (!reactionNeedsTable(game)) {
            mountMusic(leftPos + 8, topPos + 5, leftPos + layout.width(), topPos, true);
        }
        if (game.phase() != Phase.FINISHED && !game.round().standings().contains(HUMAN)) {
            catchButton = button("CATCH!", layout.width() - 214, 5, 57, this::catchCall);
        }
        button(state.seated() ? "Stand" : "Sit", layout.width() - 153, 5, 43, () -> send(Action.SEAT, 0))
                .active = game.phase() != Phase.REACTION;
        button("Auto-sort " + (autoSort ? "ON" : "OFF"), layout.width() - 106, 5, 96, () -> {
            autoSort = !autoSort;
            handOffset = 0;
            rebuildWidgets();
        });
        if (game.phase() != Phase.FINISHED || game.round().mode() != ColorRelay.Mode.RANKING) buildHandControls(game);
        switch (game.phase()) {
            case FINISHED -> {
                footer("Deal again", 0, 3, () -> send(Action.START, 0));
                footer("Setup", 1, 3, () -> send(Action.SETUP, 0));
                footer("Close", 2, 3, this::onClose);
            }
            case COLOR -> {
                if (game.actor() == HUMAN) {
                    for (RelayCard.Color color : RelayCard.Color.values()) {
                        footer(color.label(), color.ordinal(), 5, () -> send(Action.COLOR, color.ordinal()));
                    }
                    footer("Cancel", 4, 5, () -> send(Action.CANCEL_COLOR, 0));
                } else {
                    footer("Close", 0, 1, this::onClose);
                }
            }
            case REACTION -> footer("Close and pause", 0, 1, this::onClose);
            case PLAY, DRAWN -> {
                boolean humanTurn = game.actor() == HUMAN;
                play = footer("Play", 0, 5, this::playSelected);
                play.active = humanTurn && hand.playable(game);
                footer(game.penalty() > 0 ? "Take stack" : "Draw", 1, 5, () -> send(Action.DRAW, 0)).active =
                        humanTurn && game.phase() == Phase.PLAY;
                footer("Pass", 2, 5, () -> send(Action.PASS, 0)).active = humanTurn && game.phase() == Phase.DRAWN;
                footer("Setup", 3, 5, this::toggleConfirmation);
                footer("Close", 4, 5, this::onClose);
            }
        }
    }

    private boolean validNames(int count) {
        for (int i = 0; i < count; i++) if (!PokerIdentity.validName(names[i])) return false;
        return true;
    }

    private void buildProfiles(RelayNetwork.State state) {
        if (skinDetails == null) skinDetails = new PokerSkinDetails(minecraft.gameDirectory.toPath());
        displayedCatalog = SkinLibrary.catalog();
        profile = Math.min(profile, state.bots() - 1);
        int width = layout.width();
        if (enteringLink) {
            buildSkinLink();
            return;
        }
        if (editingSkin || confirmingDelete) {
            buildSkinDetails();
            return;
        }
        if (!choosingSkin) {
            buildProfileRows(state);
            return;
        }
        buildSkinLibrary();
    }


    private List<PokerSkinFiles.Skin> filteredSkins = List.of();
    private Button[] skinRows;
    private Button[] editSkinRows;
    private Button[] deleteSkinRows;
    private Button libraryUp, libraryDown;
    private EditBox librarySearch;

    private void buildSkinLibrary() {
        int rows = Math.max(1, (layout.footerTop() - 61) / 20);
        skinRows = new Button[rows];
        editSkinRows = new Button[rows];
        deleteSkinRows = new Button[rows];
        int width = layout.width();
        button("Import PNG...", width - 104, 7, 94, this::pickSkinFile)
                .active = fileSelection == null && !SkinLibrary.importing();
        var filter = field("Search names or tags", 10, 34, width - 20, 120, search);
        librarySearch = filter;
        filter.setResponder(value -> {
            search = value;
            libraryOffset = 0;
            updateSkinLibrary();
        });
        for (int row = 0; row < skinRows.length; row++) {
            int index = row;
            int y = 58 + row * 20;
            skinRows[row] = button("", 31, y, width - 106, () -> selectSkin(filteredSkins.get(libraryOffset + index)));
            editSkinRows[row] = addRenderableWidget(new PokerSkinActionButton(leftPos + width - 71,
                    topPos + layout.y(y), false, ignored -> openSkinDetails(filteredSkins.get(libraryOffset + index).key(), false)));
            deleteSkinRows[row] = addRenderableWidget(new PokerSkinActionButton(leftPos + width - 51,
                    topPos + layout.y(y), true, ignored -> openSkinDetails(filteredSkins.get(libraryOffset + index).key(), true)));
            skinRows[row].setHeight(layout.y(18));
            editSkinRows[row].setHeight(layout.y(18));
            deleteSkinRows[row].setHeight(layout.y(18));
        }
        libraryUp = button("^", width - 29, 58, 19, () -> scrollSkinLibrary(-1));
        libraryDown = button("v", width - 29, 58 + (rows - 1) * 20, 19, () -> scrollSkinLibrary(1));
        button("Back to setup", 10, layout.height() - 25, 105, this::closeSkinPicker);

        updateSkinLibrary();
    }

    private void selectSkin(PokerSkinFiles.Skin skin) {
        if (!skin.key().equals(previewSkins[profile])) {
            previewSkins[profile] = skin.key();
            previewSlim[profile] = skin.key().equals(skins[profile]) && slim[profile] && !skin.legacy();
        }
        closeSkinPicker();
    }

    private void scrollSkinLibrary(int delta) {
        libraryOffset += delta;
        updateSkinLibrary();
    }

    private void updateSkinLibrary() {
        filteredSkins = SkinLibrary.catalog().skins().stream().filter(skin -> skinDetails.matches(skin, search))
                .sorted(java.util.Comparator.comparing(skinDetails::label, String.CASE_INSENSITIVE_ORDER)).toList();
        if (revealPreview) {
            for (int i = 0; i < filteredSkins.size(); i++) {
                if (filteredSkins.get(i).key().equals(highlightedSkin)) {
                    libraryOffset = i;
                    break;
                }
            }
            revealPreview = false;
        }
        int limit = Math.max(0, filteredSkins.size() - skinRows.length);
        libraryOffset = Math.clamp(libraryOffset, 0, limit);
        for (int row = 0; row < skinRows.length; row++) {
            int index = libraryOffset + row;
            boolean present = index < filteredSkins.size();
            skinRows[row].visible = editSkinRows[row].visible = deleteSkinRows[row].visible = present;
            if (present) {
                var skin = filteredSkins.get(index);
                boolean selected = skin.key().equals(highlightedSkin);
                String label = (selected ? "> " : "") + skinDetails.label(skin);
                skinRows[row].setMessage(Component.literal(font.plainSubstrByWidth(label, skinRows[row].getWidth() - 8)));
                String tags = skinDetails.tags(skin.key());
                skinRows[row].setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.literal(tags.isBlank() ? skinDetails.label(skin) : skinDetails.label(skin) + "\n" + tags)));
                skinRows[row].active = !SkinLibrary.importing();
            }
        }
        libraryUp.visible = libraryDown.visible = limit > 0;
        libraryUp.active = libraryOffset > 0;
        libraryDown.active = libraryOffset < limit;
    }

    private void closeSkinPicker() {
        choosingSkin = false;
        profile = -1;
        fileSelection = null;
        rebuildWidgets();
    }

    private void buildProfileRows(RelayNetwork.State state) {
        int width = layout.width();
        int footer = layout.footerTop();
        for (int seat = 0; seat < state.bots(); seat++) {
            int index = seat;
            int row = PokerUi.setupBotRow(seat);
            botNameFields[seat] = field("Bot " + (seat + 1) + " name", 30, row, 85, PokerIdentity.NAME_LIMIT, names[seat]);
            botNameFields[seat].setResponder(value -> {
                names[index] = value;
                updateDealControls(state);
            });
            var skin = SkinLibrary.find(previewSkins[seat]);
            String choice = skin == null ? "Choose skin..." : skinDetails.label(skin);
            button(font.plainSubstrByWidth(choice, width - 230), 120, row, width - 222,
                    () -> openSkinLibrary(index));
            button("Steve", width - 96, row, 44, () -> {
                previewSkins[index] = "";
                previewSlim[index] = false;
                rebuildWidgets();
            });
            button(previewSlim[seat] ? "Slim" : "Classic", width - 49, row, 43, () -> {
                previewSlim[index] = !previewSlim[index];
                rebuildWidgets();
            }).active = skin != null && !skin.legacy();
        }
        button("Import PNG...", width - 93, 28, 85, () -> {
            openSkinLibrary(0);
            pickSkinFile();
        });
        button("Skin link...", width - 179, 28, 80, () -> {
            openSkinLibrary(0);
            enteringLink = true;
            rebuildWidgets();
        });
        button(state.mode() == ColorRelay.Mode.QUICK ? "Quick Game" : "Full Ranking", 10, footer + 16, 94,
                () -> send(Action.MODE, (state.mode().ordinal() + 1) % ColorRelay.Mode.values().length));
        button("Bots: " + state.bots(), 110, footer + 16, 74, () -> send(Action.BOTS, state.bots() % 3 + 1));
        dealButton = button("Deal cards", 190, footer + 16, width - 200, () -> send(Action.START, 0));
        applyButton = button("Apply profiles", 10, footer + 41, 100, () -> applyProfiles(state));
        button("Revert", 115, footer + 41, 68, () -> {
            loadProfileDraft(state);
            customizationMessage = "";
            rebuildWidgets();
        });
        int cell = (width - 16) / 4;
        button("Close", 8 + cell * 3, layout.height() - 25, cell - 3, this::onClose);
        updateDealControls(state);
    }

    private Button dealButton, applyButton;
    private final EditBox[] botNameFields = new EditBox[3];

    private void updateDealControls(RelayNetwork.State state) {
        var effective = SkinLibrary.setupNames(names, previewSkins, state.bots(), skinDetails);
        for (int seat = 0; seat < state.bots(); seat++) {
            botNameFields[seat].setHint(Component.literal(font.plainSubstrByWidth(
                    effective.get(seat), botNameFields[seat].getWidth() - 10)));
        }
        boolean ready = applyingProfiles < 0 && validNames(state.bots());
        if (dealButton != null) dealButton.active = ready;
        if (applyButton != null) applyButton.active = ready;
    }

    private void openSkinLibrary(int seat) {
        profile = seat;
        choosingSkin = true;
        search = "";
        highlightedSkin = previewSkins[seat];
        revealPreview = true;
        customizationMessage = "";
        SkinLibrary.refresh(minecraft);
        rebuildWidgets();
    }

    private void applyProfiles(RelayNetwork.State state) {
        customizationMessage = "Saving bot profiles...";
        applyingProfiles = state.revision();
        expectedProfiles = PokerIdentity.seats(state.bots(), profiles(state.bots()));
        loadedProfiles = false;
        sendProfiles();
        rebuildWidgets();
    }
    private void openSkinDetails(String key, boolean delete) {
        skinKey = key;
        skinName = skinDetails.name(skinKey);
        skinTags = skinDetails.tags(skinKey);
        editingSkin = !delete;
        confirmingDelete = delete;
        rebuildWidgets();
    }

    private void buildSkinDetails() {
        if (confirmingDelete) {
            button("Delete PNG", layout.width() - 104, layout.height() - 25, 94, () -> {
                String key = skinKey;
                SkinLibrary.deleteLocal(minecraft, key).whenCompleteAsync((catalog, error) -> {
                    customizationMessage = error == null && SkinLibrary.find(key) == null
                            ? "Shared skin removed." : "Could not remove the skin.";
                    if (error == null && SkinLibrary.find(key) == null) {
                        for (int i = 0; i < skins.length; i++) {
                            if (previewSkins[i].equals(key)) {
                                previewSkins[i] = "";
                                previewSlim[i] = false;
                            }
                        }
                        try {
                            skinDetails.save(key, "", "");
                        } catch (IOException ignored) {
                            // A skin's display metadata is harmless if its PNG is absent.
                        }
                    }
                    if (minecraft.screen == this && confirmingDelete && skinKey.equals(key)) closeSkinDetails();
                }, minecraft::execute);
            });
        } else {
            int half = layout.width() / 2;
            int y = layout.footerTop() + 14;
            field("Custom name", 10, y, half - 15, PokerSkinDetails.NAME_LENGTH, skinName)
                    .setResponder(value -> skinName = value);
            field("Tags (comma-separated)", half + 5, y, layout.width() - half - 15, PokerSkinDetails.TAG_LENGTH, skinTags)
                    .setResponder(value -> skinTags = value);
            button("Save details", 121, layout.height() - 25, 77, () -> {
                try {
                    skinDetails.save(skinKey, skinName, skinTags);
                    customizationMessage = "Skin details saved.";
                    closeSkinDetails();
                } catch (IOException failure) {
                    customizationMessage = "Could not save skin details.";
                }
            });
        }
        button(confirmingDelete ? "Cancel" : "Back to library", 10, layout.height() - 25, 105, this::closeSkinDetails);
    }

    private void closeSkinDetails() {
        editingSkin = confirmingDelete = false;
        rebuildWidgets();
    }

    private void buildSkinLink() {
        field("Skin link", 10, 54, layout.width() - 20, PokerSkinLinks.MAX_URL_LENGTH, source)
                .setResponder(value -> source = value);
        int bots = menu.state().bots();
        button("Bot " + (profile + 1), 10, 90, 126, () -> {
            profile = (profile + 1) % bots;
            rebuildWidgets();
        }).active = bots > 1;
        button("Import skin", 142, 90, 95, () -> {
            if (!PokerSkinLinks.validLink(source.strip()) || SkinLibrary.importing()) {
                customizationMessage = "Enter a public HTTPS skin link.";
                return;
            }
            enteringLink = false;
            importSkin(SkinLibrary.importLink(minecraft, source.strip()), true);
            rebuildWidgets();
        });
        button("Back to setup", 10, layout.height() - 25, 110, () -> {
            enteringLink = false;
            closeSkinPicker();
        });
    }

    private void pickSkinFile() {
        if (fileSelection != null || SkinLibrary.importing()) return;
        var request = SkinFilePicker.pickPng();
        fileSelection = request;
        rebuildWidgets();
        request.whenCompleteAsync((path, error) -> {
            if (fileSelection != request) return;
            fileSelection = null;
            if (minecraft.screen != this || profile < 0 || !choosingSkin) return;
            if (error != null) customizationMessage = "Could not open the PNG picker.";
            else if (path != null) importSkin(SkinLibrary.importLocal(minecraft, path), false);
            rebuildWidgets();
        }, minecraft::execute);
    }
    private EditBox field(String label, int x, int row, int width, int limit, String value) {
        var field = addRenderableWidget(new EditBox(font, leftPos + x, topPos + layout.y(row), width,
                layout.setup() ? 20 : layout.y(18), Component.literal(label)));
        field.setMaxLength(limit);
        field.setHint(Component.literal(label));
        field.setTextShadow(false);
        field.setValue(value);
        return field;
    }

    private void importSkin(java.util.concurrent.CompletableFuture<PokerSkinFiles.Skin> future, boolean assign) {
        int seat = profile;
        String[] editingNames = originalNames;
        future.whenCompleteAsync((skin, error) -> {
            if (minecraft.screen != this || profile < 0 || originalNames != editingNames) return;
            if (error == null) {
                if (assign) {
                    previewSkins[seat] = skin.key();
                    previewSlim[seat] = false;
                    customizationMessage = "Skin imported. Apply profiles or deal to save it.";
                    closeSkinPicker();
                    return;
                }
                highlightedSkin = skin.key();
                customizationMessage = "Skin imported. Click its name to use it.";
                search = "";
                libraryOffset = 0;
                revealPreview = true;
            } else customizationMessage = "Could not import that skin.";
            rebuildWidgets();
        }, minecraft::execute);
    }
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (musicOpen()) return super.keyPressed(event);
        if (profile >= 0 && event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            if (editingSkin || confirmingDelete) closeSkinDetails();
            else if (enteringLink) { enteringLink = false; rebuildWidgets(); }
            else if (choosingSkin) closeSkinPicker();
            else {
                System.arraycopy(originalNames, 0, names, 0, names.length);
                customizationMessage = "";
                profile = -1;
                rebuildWidgets();
            }
            return true;
        }
        if (profile >= 0 && choosingSkin && !enteringLink && !editingSkin && !confirmingDelete
                && (event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN
                || event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP)) {
            scrollSkinLibrary(event.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN ? skinRows.length : -skinRows.length);
            return true;
        }
        return TableTextInput.handle(minecraft, getFocused(), event)
                || handleRoundKey(event) || super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_S) selectKeyDown = false;
        return super.keyReleased(event);
    }

    private boolean handleRoundKey(KeyEvent event) {
        var state = menu.state();
        if (confirmSetup || state == null || state.revision() != renderedRevision || state.game() == null
                || (event.modifiers() & ~(GLFW.GLFW_MOD_CAPS_LOCK | GLFW.GLFW_MOD_NUM_LOCK)) != 0
                || getFocused() instanceof EditBox) return false;
        var game = state.game();
        if (event.key() == GLFW.GLFW_KEY_L && game.prompt() != null
                && !game.round().standings().contains(HUMAN)) {
            declareLastCard(game.prompt());
            return true;
        }
        if (play == null || game.actor() != HUMAN || game.hand().isEmpty()) return false;
        int key = event.key();
        if (key != GLFW.GLFW_KEY_LEFT && key != GLFW.GLFW_KEY_RIGHT && key != GLFW.GLFW_KEY_S) return false;
        var display = RelayHand.display(game.hand(), autoSort);
        int position = display.indexOf(keyboardCard);
        if (position < handOffset || position >= handOffset + layout.handCapacity()) {
            position = handOffset;
        } else if (key != GLFW.GLFW_KEY_S) {
            position = Math.clamp(position + (key == GLFW.GLFW_KEY_LEFT ? -1 : 1), 0, display.size() - 1);
        }
        keyboardCard = display.get(position);
        setFocused(null);
        int visibleOffset = offsetToReveal(position);
        if (visibleOffset != handOffset) {
            handOffset = visibleOffset;
            rebuildWidgets();
        }
        if (key == GLFW.GLFW_KEY_S && !selectKeyDown) {
            selectKeyDown = true;
            toggleCard(game, keyboardCard);
        }
        return true;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (noticeTicks > 0 && (--noticeTicks == 0 || noticeTicks <= 66 && !pendingNotices.isEmpty())) {
            showNextNotice();
        }
        if (layout.setup() && menu.state() != null && menu.state().game() == null
                && displayedCatalog != SkinLibrary.catalog()) {
            // A catalog refresh should not interrupt a player who is typing a bot name.
            if (profile < 0 && java.util.Arrays.asList(botNameFields).contains(getFocused()) && getFocused() != null) {
                updateDealControls(menu.state());
            } else rebuildWidgets();
        }
    }

    private void loadProfileDraft(RelayNetwork.State state) {
        for (int index = 0; index < names.length; index++) {
            var identity = index < state.profiles().size() ? state.profiles().get(index) : new PokerIdentity("", "", false);
            names[index] = identity.name();
            skins[index] = previewSkins[index] = identity.skin();
            slim[index] = previewSlim[index] = identity.slim();
        }
        originalNames = names.clone();
    }
    private List<PokerIdentity> profiles(int bots) {
        if (skinDetails == null) return List.of();
        var resolved = SkinLibrary.setupNames(names, previewSkins, bots, skinDetails);
        var result = new ArrayList<PokerIdentity>();
        for (int i = 0; i < bots; i++) result.add(new PokerIdentity(resolved.get(i), previewSkins[i], previewSlim[i]));
        return result;
    }

    private void buildHandControls(ColorRelay.View game) {
        int limit = Math.max(0, game.hand().size() - layout.handCapacity());
        handOffset = Math.clamp(handOffset, 0, limit);
        if (keyboardCard >= 0) {
            int position = RelayHand.display(game.hand(), autoSort).indexOf(keyboardCard);
            handOffset = offsetToReveal(position);
        }
        if (limit != 0) {
            button("<", 10, 152, 18, () -> scrollHand(-1)).active = handOffset > 0;
            button(">", layout.width() - 28, 152, 18, () -> scrollHand(1)).active = handOffset < limit;
        }
    }

    private Button button(String label, int x, int y, int buttonWidth, Runnable action) {
        return addRenderableWidget(new Button(leftPos + x, topPos + layout.y(y), buttonWidth, layout.setup() ? 20 : layout.y(19),
                Component.literal(label), button -> action.run(), supplier -> supplier.get()) {
            @Override
            protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
                extractDefaultSprite(graphics);
                centered(graphics, getMessage(), getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2,
                        active ? PAPER : MUTED);
            }
        });
    }

    private Button footer(String label, int column, int columns, Runnable action) {
        int available = layout.width() - 20;
        int left = available * column / columns;
        int right = available * (column + 1) / columns;
        return button(label, 10 + left, 192, right - left - 4, action);
    }

    private void scrollHand(int delta) {
        int limit = Math.max(0, menu.state().game().hand().size() - layout.handCapacity());
        int offset = Math.clamp(handOffset + delta, 0, limit);
        if (offset == handOffset) return;
        keyboardCard = -1;
        handOffset = offset;
        rebuildWidgets();
    }

    private int offsetToReveal(int position) {
        if (position < handOffset) return position;
        return Math.max(handOffset, position - layout.handCapacity() + 1);
    }

    private void toggleCard(ColorRelay.View game, int index) {
        hand.toggle(game, index);
        if (play != null) play.active = game.actor() == HUMAN && hand.playable(game);
    }

    private void declareLastCard(ColorRelay.Prompt prompt) {
        if (Objects.equals(submittedReaction, prompt.id())) return;
        submittedReaction = prompt.id();
        send(Action.DECLARE, 0, prompt.id());
    }

    private void toggleConfirmation() {
        confirmSetup = !confirmSetup;
        rebuildWidgets();
    }

    private void playSelected() {
        var state = menu.state();
        if (state == null || state.game() == null || !hand.playable(state.game())) return;
        var selection = hand.selection();
        if (selection.size() == 1) send(Action.PLAY, selection.getFirst());
        else send(Action.BATCH, 0, null, selection);
    }

    private void send(Action action, int argument) { send(action, argument, null); }

    private void catchCall() {
        var state = menu.state();
        if (state != null && state.game() != null) send(Action.CATCH, ++catchSequence, state.game().catchContext());
    }

    private void sendProfiles() { send(Action.PROFILES, 0); }

    private void send(Action action, int argument, UUID reaction) {
        send(action, argument, reaction, List.of());
    }

    private void send(Action action, int argument, UUID reaction, List<Integer> batch) {
        var state = menu.state();
        if (state != null && renderedRevision == state.revision() && ClientPlayNetworking.canSend(RelayNetwork.Command.TYPE)) {
            long revision = action == Action.CATCH ? state.catchRevision() : state.revision();
            ClientPlayNetworking.send(new RelayNetwork.Command(menu.containerId, state.binding(), revision,
                    action, argument, reaction, batch,
                    (action == Action.START || action == Action.PROFILES) && state.game() == null
                            ? profiles(state.bots()) : List.of()));
        }
    }

    public void refreshState() {
        var state = menu.state();
        var notice = state == null || state.game() == null ? null : state.game().round().notice();
        if (state == null || state.game() == null) {
            pendingNotices.clear();
            displayedNotice = null;
            noticeTicks = 0;
            receivedNotice = null;
        } else if (notice != null && !notice.id().equals(receivedNotice)) {
            receivedNotice = notice.id();
            if (pendingNotices.size() == 4) pendingNotices.removeFirst();
            pendingNotices.addLast(notice);
            if (displayedNotice == null || noticeTicks <= 66) showNextNotice();
        }
        if (state == null || state.occupied() || state.game() != null && reactionNeedsTable(state.game())) closeMusic();
        if (layout != null && state != null && state.revision() != renderedRevision) rebuildWidgets();
    }

    private static boolean reactionNeedsTable(ColorRelay.View game) {
        return game.phase() == Phase.REACTION && !game.round().standings().contains(HUMAN);
    }

    @Override
    protected boolean showTableBehindMusic() {
        return true;
    }

    private void showNextNotice() {
        displayedNotice = pendingNotices.pollFirst();
        if (displayedNotice != null) {
            noticeTicks = 90;
            float pitch = switch (displayedNotice.outcome()) {
                case CAUGHT -> 0.85f;
                case DECLARED -> 1.45f;
                case SIMULTANEOUS -> 1.17f;
                case FALSE_CATCH -> 0.58f;
            };
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), pitch));
        }
    }

    private void updateSelection(RelayNetwork.State state) {
        if (state == null || state.revision() == renderedRevision) return;
        renderedRevision = state.revision();
        var game = state.game();
        var previous = renderedGame;
        renderedGame = game;
        if (game == null && applyingProfiles >= 0 && state.revision() > applyingProfiles) {
            applyingProfiles = -1;
            customizationMessage = state.profiles().size() >= expectedProfiles.size()
                    && state.profiles().subList(0, expectedProfiles.size()).equals(expectedProfiles)
                    ? "Bot profiles saved." : "Setup changed. Apply your profiles again.";
        }
        if (game != null) loadedProfiles = false;
        if (game == null && !loadedProfiles) {
            loadedProfiles = true;
            loadProfileDraft(state);
        }
        int drawn = game == null ? -1 : game.drawnIndex();
        if (game == null || previous == null || game.phase() != previous.phase() || game.actor() != previous.actor()
                || game.penalty() != previous.penalty() || drawn != previous.drawnIndex()
                || !game.hand().equals(previous.hand()) || !game.legal().equals(previous.legal())) {
            hand.reset(drawn);
            if (keyboardCard >= 0) {
                keyboardCard = drawn >= 0 && game.actor() == HUMAN ? drawn : -1;
            }
            if (drawn >= 0) {
                int position = RelayHand.display(game.hand(), autoSort).indexOf(drawn);
                if (position < handOffset) handOffset = position;
                else if (position >= handOffset + layout.handCapacity()) handOffset = position - layout.handCapacity() + 1;
            }
        }
        if (game == null || game.prompt() != null || game.phase() == Phase.FINISHED) confirmSetup = false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (catchButton != null && catchButton.isMouseOver(event.x(), event.y())) {
            if (doubleClick) return true;
            if (musicOpen() && event.button() == 0) {
                closeMusic();
                catchCall();
                return true;
            }
        }
        if (musicOpen()) return super.mouseClicked(event, doubleClick);
        var state = menu.state();
        if (!confirmSetup && state != null && state.revision() == renderedRevision
                && state.game() != null && event.button() == 0) {
            var game = state.game();
            double x = event.x() - leftPos;
            double y = event.y() - topPos;
            var prompt = game.prompt();
            if (prompt != null && !game.round().standings().contains(HUMAN)
                    && layout.prompt(prompt.position()).contains(x, y)) {
                if (!doubleClick) declareLastCard(prompt);
                return true;
            }
            if (game.phase() == Phase.FINISHED && game.round().mode() == ColorRelay.Mode.RANKING) {
                return super.mouseClicked(event, doubleClick);
            }
            int visible = Math.min(layout.handCapacity(), game.hand().size() - handOffset);
            int firstX = layout.firstCardX(visible);
            for (int i = 0; i < visible; i++) {
                var card = new RelayLayout.Hit(firstX + i * RelayLayout.CARD_STEP, layout.handTop(),
                        RelayLayout.CARD_WIDTH, layout.handCardHeight());
                if (card.contains(x, y)) {
                    keyboardCard = -1;
                    toggleCard(game, RelayHand.display(game.hand(), autoSort).get(handOffset + i));
                    return true;
                }
            }
        }
        boolean wasLibraryOpen = profile >= 0 && choosingSkin && !enteringLink && !editingSkin && !confirmingDelete;
        boolean handled = super.mouseClicked(event, doubleClick);
        if (!wasLibraryOpen && profile >= 0 && choosingSkin && !enteringLink && !editingSkin && !confirmingDelete) {
            setFocused(librarySearch);
        }
        return handled;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (musicOpen()) return super.mouseScrolled(x, y, horizontal, vertical);
        var state = menu.state();
        if (profile >= 0 && choosingSkin && !enteringLink && !editingSkin && !confirmingDelete
                && vertical != 0 && x >= leftPos && x < leftPos + layout.width()
                && y >= topPos + layout.y(58) && y < topPos + layout.footerTop()) {
            scrollSkinLibrary(vertical > 0 ? -1 : 1);
            return true;
        }
        if (!confirmSetup && state != null && state.game() != null
                && !(state.game().phase() == Phase.FINISHED && state.mode() == ColorRelay.Mode.RANKING)
                && state.game().hand().size() > layout.handCapacity() && x >= leftPos && x < leftPos + layout.width()
                && y >= topPos + layout.y(141) && y < topPos + layout.y(181) && vertical != 0) {
            scrollHand(vertical < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractBackground(g, mouseX, mouseY, delta);
        if (layout.setup()) {
            g.fill(leftPos, topPos, leftPos + layout.width(), topPos + layout.height(), 0xff51362a);
            g.fill(leftPos + 3, topPos + 3, leftPos + layout.width() - 3, topPos + layout.height() - 3, 0xff174c36);
            g.fill(leftPos + 6, topPos + layout.footerTop() - 2,
                    leftPos + layout.width() - 6, topPos + layout.height() - 6, 0xff103b2b);
            g.nextStratum();
            return;
        }
        g.fill(leftPos, topPos, leftPos + layout.width(), topPos + layout.height(), BORDER);
        g.fill(leftPos + 2, topPos + 2, leftPos + layout.width() - 2, topPos + layout.height() - 2, FELT);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        var state = menu.state();
        if (state != null && state.game() != null && !confirmSetup) {
            boolean catching = state.game().phase() != Phase.FINISHED && !state.game().round().standings().contains(HUMAN);
            int titleX = reactionNeedsTable(state.game()) ? 11 : 56;
            g.text(font, font.plainSubstrByWidth(title.getString(),
                    layout.width() - (catching ? 216 : 157) - titleX), titleX, layout.y(11), GOLD, false);
        }
        else if (profile >= 0 && choosingSkin) {
            String heading = enteringLink ? "Import a bot skin" : editingSkin ? "Edit skin details"
                    : confirmingDelete ? "Delete skin" : "Skin library / Bot " + (profile + 1);
            g.text(font, heading, 10, layout.y(12), GOLD, false);
        } else if (layout.setup()) {
            g.text(font, "Color Relay setup", 10, 9, GOLD, false);
        } else centered(g, title, layout.width() / 2, layout.y(11), GOLD);
        if (!layout.setup() && (state == null || state.game() == null || confirmSetup
                || (state.game().phase() == Phase.FINISHED && state.game().round().mode() == ColorRelay.Mode.RANKING))) {
            g.fill(10, layout.y(26), layout.width() - 10, layout.y(26) + 1, BORDER);
        }
        if (state == null || state.occupied()) {
            center(g, state == null ? "Connecting to the table…" : "Another player has a saved game here.",
                    94, PAPER);
        } else if (state.game() == null && profile >= 0) {
            if (enteringLink) {
                g.text(font, "Paste a public skin page or direct PNG link.", 10, layout.y(33), MUTED, false);
            } else if (editingSkin || confirmingDelete) {
                var skin = SkinLibrary.find(skinKey);
                if (skin != null) {
                    SkinLibrary.face(g, SkinLibrary.appearance(minecraft, skinKey, false), 10, 35, 24);
                    g.text(font, font.plainSubstrByWidth(skinDetails.label(skin), layout.width() - 51),
                            41, 43, PAPER, false);
                }
                if (confirmingDelete) {
                    g.textWithWordWrap(font, Component.literal("This removes matching PNGs from poker-skins. Files outside that folder are kept."),
                            10, 69, layout.width() - 20, MUTED, false);
                } else {
                    g.text(font, "Custom name", 10, layout.footerTop() + 3, PAPER, false);
                    g.text(font, "Tags (comma-separated)", layout.width() / 2 + 5, layout.footerTop() + 3, PAPER, false);
                }
            } else if (!choosingSkin) {
                for (int seat = 0; seat < state.bots(); seat++) {
                    int row = 37 + seat * 43;
                    SkinLibrary.face(g, SkinLibrary.appearance(minecraft, previewSkins[seat], previewSlim[seat]),
                            11, layout.y(row), 20);
                    boolean pending = !skins[seat].equals(previewSkins[seat]) || slim[seat] != previewSlim[seat];
                    String assignment = "Bot " + (seat + 1) + " · Assigned: " + skinLabel(skins[seat]);
                    if (pending) assignment += " · Pending: " + skinLabel(previewSkins[seat]);
                    g.text(font, font.plainSubstrByWidth(assignment, layout.width() - 49),
                            38, layout.y(row + 22), pending ? GOLD : PAPER, false);
                }
            } else if (!editingSkin) {
                if (filteredSkins.isEmpty()) {
                    g.text(font, search.isBlank() ? "No skins yet. Choose Import PNG to add one."
                            : "No skins match this search.", 10, layout.y(61), MUTED, false);
                }
                for (int row = 0; row < skinRows.length && libraryOffset + row < filteredSkins.size(); row++) {
                    var skin = filteredSkins.get(libraryOffset + row);
                    int size = Math.min(16, layout.y(18) - 1);
                    SkinLibrary.face(g, SkinLibrary.appearance(minecraft, skin.key(),
                            skin.key().equals(previewSkins[profile]) && previewSlim[profile]),
                            11, layout.y(59 + row * 20), size);
                }
                String assignment = "Assigned: " + skinLabel(skins[profile]);
                if (!previewSkins[profile].equals(skins[profile])) assignment += " · Pending: " + skinLabel(previewSkins[profile]);
                g.text(font, font.plainSubstrByWidth(assignment, layout.width() - 20),
                        10, layout.footerTop() + 4, PAPER, false);
            }
            g.text(font, customizationMessage, 10, layout.footerTop() + 39, PAPER, false);
        } else if (state.game() == null) {
            SkinLibrary.face(g, SkinLibrary.player(minecraft, minecraft.player.getUUID()), 10, 27, 15);
            g.text(font, "You", 30, 30, 0xff91e4b0, false);
            g.text(font, SkinLibrary.loading() ? "Loading..." : "Skins " + SkinLibrary.catalog().skins().size(),
                    58, 34, MUTED, false);
            for (int seat = 0; seat < state.bots(); seat++) {
                SkinLibrary.face(g, SkinLibrary.appearance(minecraft, previewSkins[seat], previewSlim[seat]),
                        10, PokerUi.setupBotRow(seat) + 2, 16);
            }
            int footer = layout.footerTop();
            String hint = !validNames(state.bots()) ? "Use up to 16 letters, digits, spaces, hyphens, underscores or apostrophes."
                    : customizationMessage.isEmpty() ? "Import a PNG or open a bot's skin library to browse and search."
                    : customizationMessage;
            g.text(font, font.plainSubstrByWidth(hint, layout.width() - 20),
                    10, Math.min(footer - 9, PokerUi.setupBotRow(state.bots() - 1) + 23), MUTED, false);
            g.text(font, "Round mode", 10, footer + 3, PAPER, false);
        } else if (confirmSetup) {
            center(g, "End this round and return to setup?", 80, PAPER);
            center(g, "Closing the table instead pauses and saves the round.", 96, MUTED);
        } else if (state.game().phase() == Phase.FINISHED && state.mode() == ColorRelay.Mode.RANKING) {
            drawStandings(g, state.game());
        } else {
            drawGame(g, state.game(), mouseX - leftPos, mouseY - topPos);
        }
    }

    private String skinLabel(String key) {
        var skin = SkinLibrary.find(key);
        return skin != null ? skinDetails.label(skin) : key.isEmpty() ? "Steve" : "Missing (Steve)";
    }

    private void drawStandings(GuiGraphicsExtractor g, ColorRelay.View game) {
        center(g, "FINAL STANDINGS", 32, GOLD);
        for (int index = 0; index < game.round().standings().size(); index++) {
            int seat = game.round().standings().get(index);
            int row = 47 + index * 24;
            g.fill(23, layout.y(row), layout.width() - 23, layout.y(row + 21), INSET);
            var appearance = seat == HUMAN && minecraft.player != null
                    ? SkinLibrary.player(minecraft, minecraft.player.getUUID())
                    : seat == HUMAN ? SkinLibrary.STEVE : SkinLibrary.bot(minecraft, menu.state().profiles().get(seat - 1));
            SkinLibrary.face(g, appearance, 54, layout.y(row + 2), 16);
            g.text(font, "#" + (index + 1), 31, layout.y(row + 6), GOLD, false);
            String name = seat == HUMAN && minecraft.player != null
                    ? minecraft.player.getName().getString() + " (You)" : seatName(seat);
            g.text(font, name, 80, layout.y(row + 6), PAPER, false);
        }
        drawCatch(g, game, 148);
    }

    private void drawCatch(GuiGraphicsExtractor g, ColorRelay.View game, int row) {
        var notice = displayedNotice;
        if (notice == null) return;
        boolean penalty = isCallPenalty(notice);
        g.fill(10, layout.y(row), layout.width() - 10, layout.y(row + 22), penalty ? 0xFF65382D : BORDER);
        center(g, catchHeadline(notice), penalty ? row + 2 : row + 7, PAPER);
        if (penalty) center(g, "+2 penalty · " + notice.drawn() + (notice.drawn() == 1 ? " card drawn" : " cards drawn"),
                row + 12, WARNING);
    }

    /** Text width inside the catch banner, keeping a small margin at both ends. */
    int bannerTextWidth() {
        return layout.width() - 28;
    }

    /** The banner headline. Long names are shortened with an ellipsis so the fixed wording always fits. */
    String catchHeadline(ColorRelay.CatchNotice notice) {
        int limit = bannerTextWidth();
        return switch (notice.outcome()) {
            case CAUGHT -> {
                String caught = notice.caught() == HUMAN ? "you" : seatName(notice.caught());
                int room = limit - font.width(" caught !");
                // The catcher keeps at least half the room; a short caught name leaves the rest to the catcher.
                String catcher = fit(font, seatName(notice.catcher()), Math.max(room / 2, room - font.width(caught)));
                yield catcher + " caught " + fit(font, caught, room - font.width(catcher)) + "!";
            }
            case FALSE_CATCH -> notice.caught() == HUMAN ? "False catch! You draw 2 cards."
                    : "False catch! " + fit(font, seatName(notice.caught()),
                            limit - font.width("False catch!  draws 2 cards.")) + " draws 2 cards.";
            case DECLARED -> fit(font, seatName(notice.caught()), limit - font.width(" called LAST CARD!"))
                    + " called LAST CARD!";
            case SIMULTANEOUS -> "Simultaneous call! No penalty.";
        };
    }

    /** Text width inside the activity bay beside the discard pile. */
    int bayTextWidth() {
        return layout.width() - 17 - layout.bayX();
    }

    /** The stack prompt in the activity bay; a long name is shortened so "must respond" stays visible. */
    String mustRespond(ColorRelay.View game) {
        String player = game.actor() == HUMAN ? "You" : seatName(game.actor());
        return fit(font, player, bayTextWidth() - font.width(" must respond")) + " must respond";
    }

    /** Shortens text to the width, ending with an ellipsis when it does not fit. */
    static String fit(Font font, String text, int width) {
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }

    private static boolean isCallPenalty(ColorRelay.CatchNotice notice) {
        return notice != null && (notice.outcome() == ColorRelay.CallOutcome.CAUGHT
                || notice.outcome() == ColorRelay.CallOutcome.FALSE_CATCH);
    }

    private String seatName(int seat) {
        var profiles = menu.state().profiles();
        return seat > 0 && seat <= profiles.size() ? profiles.get(seat - 1).name() : ColorRelay.name(seat);
    }

    private void centered(GuiGraphicsExtractor graphics, Component label, int x, int y, int color) {
        graphics.text(font, label, x - font.width(label) / 2, y, color, false);
    }

    private void center(GuiGraphicsExtractor g, String label, int row, int color) {
        centered(g, Component.literal(label), layout.width() / 2, layout.y(row), color);
    }

    private void drawGame(GuiGraphicsExtractor g, ColorRelay.View game, int mouseX, int mouseY) {
        center(g, "Draw Pile: " + game.stockCount() + "    Discard Pile: " + game.discardCount(), 24, MUTED);
        int next = nextSeat(game);
        var notice = displayedNotice;
        int bots = game.counts().size() - 1;
        for (int seat = 1; seat <= bots; seat++) {
            int x = 10 + (layout.width() - 20) * (seat - 1) / bots;
            int end = 8 + (layout.width() - 20) * seat / bots;
            boolean current = game.actor() == seat && game.phase() != Phase.FINISHED && game.phase() != Phase.REACTION;
            boolean caught = isCallPenalty(notice) && notice.caught() == seat;
            int fill = caught ? 0xFF65382D : current ? BORDER : INSET;
            g.fill(x, layout.y(33), end, layout.y(54), fill);
            var identity = menu.state().profiles().get(seat - 1);
            SkinLibrary.face(g, SkinLibrary.bot(minecraft, identity), x + 4, layout.y(36), 13);
            var fitted = font.plainSubstrByWidth(seatName(seat), Math.max(0, end - x - 22));
            centered(g, Component.literal(fitted), (x + end + 18) / 2, layout.y(35),
                    caught ? WARNING : seat == next ? GOLD : PAPER);
            int place = game.round().standings().indexOf(seat);
            String caption = place >= 0 ? "Finished #" + (place + 1)
                    : cardCount(game.counts().get(seat)) + (seat == next ? "  NEXT" : "");
            centered(g, Component.literal(caption), (x + end + 18) / 2, layout.y(45), seat == next ? GOLD : MUTED);
        }
        drawCard(g, game.top(), 11, layout.y(61), 42, layout.y(48), false, false);
        int marker = layout.y(62);
        g.fill(61, marker, 68, marker + 7, game.active().ink());
        tableLabel(g, "Active: " + game.active().label(), 72, 62, PAPER);
        String turn = switch (game.phase()) {
            case FINISHED -> game.winner() == -1 ? "Stalemate" : game.winner() == HUMAN
                    ? "You win!" : seatName(game.winner()) + " wins!";
            case COLOR -> game.actor() == HUMAN ? "Choose a color" : seatName(game.actor()) + " choosing";
            case REACTION -> "Next: " + seatName(game.actor());
            default -> game.actor() == HUMAN ? "Your turn" : seatName(game.actor()) + "'s turn";
        };
        tableLabel(g, turn, 61, 75, GOLD);
        tableLabel(g, game.direction() == 1 ? "Clockwise" : "Counterclockwise", 61, 87, MUTED);
        if (game.penalty() > 0) {
            tableLabel(g, game.top().symbol() + " stack: " + game.penalty(), 61, 99, GOLD);
        }
        drawActivity(g, game, mouseX, mouseY);
        if (notice == null) g.textWithWordWrap(font, Component.literal(game.message()), 11, layout.y(114),
                layout.width() - 24, PAPER, false);
        else drawCatch(g, game, 111);
        drawHand(g, game, next);
    }

    private int nextSeat(ColorRelay.View game) {
        var selection = hand.selection();
        if (game.actor() == HUMAN && hand.playable(game)) {
            if (selection.size() == game.hand().size() && endsOnFinish(game)) return -1;
            return switch (game.hand().get(selection.getFirst()).kind()) {
                case SKIP -> game.nextAfterSkips(selection.size());
                case REVERSE -> selection.size() % 2 == 0 ? game.next() : game.nextAfterReverse();
                default -> game.next();
            };
        }
        return game.next();
    }

    private boolean endsOnFinish(ColorRelay.View game) {
        return game.round().mode() == ColorRelay.Mode.QUICK
                || game.counts().size() - game.round().standings().size() == 2;
    }

    private void tableLabel(GuiGraphicsExtractor g, String label, int x, int row, int color) {
        g.text(font, fit(font, label, Math.max(0, layout.bayX() - x - 4)), x, layout.y(row), color, false);
    }

    private void drawActivity(GuiGraphicsExtractor g, ColorRelay.View game, int mouseX, int mouseY) {
        int bayX = layout.bayX();
        g.fill(bayX, layout.y(60), layout.width() - 9, layout.y(113), INSET);
        var prompt = game.prompt();
        if (prompt == null) {
            if (game.penalty() > 0 && game.phase() == Phase.PLAY) {
                g.text(font, mustRespond(game), bayX + 4, layout.y(66), PAPER, false);
                String tip = game.actor() != HUMAN ? "Stack or draw" : game.legal().isEmpty()
                        ? "No legal stack" : "You can stack";
                g.text(font, tip, bayX + 4, layout.y(81), GOLD, false);
            } else {
                g.text(font, "DISCARD", bayX + 4, layout.y(66), MUTED, false);
                g.text(font, game.top().label(), bayX + 4, layout.y(81), PAPER, false);
            }
            return;
        }
        String label = prompt.declarer() == HUMAN ? "Your last card" : seatName(prompt.declarer()) + "'s last card";
        g.text(font, label, bayX + 4, layout.y(64), PAPER, false);
        String seconds = Long.toString(Math.ceilDiv(prompt.remaining(), 20));
        g.text(font, seconds + "s", layout.width() - 25, layout.y(64), PAPER, false);
        int progress = (layout.width() - 15 - bayX) * prompt.remaining() / prompt.duration();
        g.fill(bayX + 3, layout.y(111), bayX + 3 + progress, layout.y(112) + 1, GOLD);
        if (game.round().standings().contains(HUMAN)) return;
        RelayLayout.Hit hit = layout.prompt(prompt.position());
        g.fill(hit.x(), hit.y(), hit.x() + hit.width(), hit.y() + hit.height(),
                hit.contains(mouseX, mouseY) ? PAPER : GOLD);
        boolean sent = Objects.equals(submittedReaction, prompt.id());
        String action = sent ? "Sent" : "LAST CARD!";
        centered(g, Component.literal(action), hit.x() + hit.width() / 2,
                hit.y() + (hit.height() - 8) / 2, INSET);
    }

    private void drawHand(GuiGraphicsExtractor g, ColorRelay.View game, int next) {
        int count = game.hand().size();
        var display = RelayHand.display(game.hand(), autoSort);
        int offset = Math.min(handOffset, Math.max(0, count - layout.handCapacity()));
        int visible = Math.min(layout.handCapacity(), count - offset);
        String range = count > visible ? "   " + (offset + 1) + "–" + (offset + visible) + " of " + count : "";
        int place = game.round().standings().indexOf(HUMAN);
        String heading = place >= 0 ? "YOU  ·  Finished #" + (place + 1) + " · Spectating"
                : "YOU  ·  " + cardCount(count) + range;
        if (minecraft.player != null) SkinLibrary.face(g, SkinLibrary.player(minecraft, minecraft.player.getUUID()),
                11, layout.y(134), 10);
        var notice = displayedNotice;
        g.text(font, heading, 25, layout.y(134),
                isCallPenalty(notice) && notice.caught() == HUMAN ? WARNING : next == HUMAN ? GOLD : MUTED, false);
        if (next == HUMAN) g.text(font, "NEXT", 32 + font.width(heading), layout.y(134), GOLD, false);
        for (int i = 0; i < visible; i++) {
            int index = display.get(offset + i);
            int x = layout.firstCardX(visible) + i * RelayLayout.CARD_STEP;
            drawCard(g, game.hand().get(index), x, layout.handTop(), RelayLayout.CARD_WIDTH,
                    layout.handCardHeight(), hand.badge(index) > 0, game.legal().contains(index));
            if (index == keyboardCard) {
                g.outline(x, layout.handTop() - 1, RelayLayout.CARD_WIDTH, layout.handCardHeight() + 2, 0xff83dcff);
            }
            if (hand.badge(index) > 0 && (game.hand().get(index).kind() == RelayCard.Kind.NUMBER
                    || game.hand().get(index).kind() == RelayCard.Kind.REVERSE
                    || game.hand().get(index).kind() == RelayCard.Kind.SKIP)) {
                int badgeX = x + (RelayLayout.CARD_WIDTH + cardArtWidth(layout.handCardHeight())) / 2 - 9;
                int badgeY = layout.handTop() + 2;
                g.fill(badgeX, badgeY, badgeX + 10, badgeY + 10, GOLD);
                centered(g, Component.literal(Integer.toString(hand.badge(index))), badgeX + 5, badgeY + 1, INSET);
            }
        }
        var selection = hand.selection();
        if (!selection.isEmpty() && selection.getLast() < count) {
            int selected = selection.getLast();
            String label = game.hand().get(selected).label();
            if (selection.size() > 1) label = selection.size() + " selected · On top: " + label;
            if (game.actor() == HUMAN && (game.phase() == Phase.PLAY || game.phase() == Phase.DRAWN)) {
                if (hand.playable(game)) label += selection.size() == 1 ? " · Ready to play" : "";
                else if (selection.size() > 1) label += " · First card must match";
                else if (game.phase() == Phase.DRAWN && selected != game.drawnIndex()) label += " · Only the drawn card can be played";
                else if (game.hand().get(selected).kind() == RelayCard.Kind.DRAW_FOUR
                        && game.hand().stream().anyMatch(card -> card.color() == game.active())) {
                    label += " · You hold " + game.active().label().toLowerCase(java.util.Locale.ROOT);
                } else label += " · Can't play now";
            }
            g.text(font, font.plainSubstrByWidth(label, layout.width() - 20),
                    10, layout.selectionStatusY(), PAPER, false);
        }
    }

    private static String cardCount(int count) {
        return count + (count == 1 ? " card" : " cards");
    }

    private static net.minecraft.resources.Identifier cardTexture(RelayCard card) {
        String face = switch (card.kind()) {
            case NUMBER -> Integer.toString(card.number());
            case SKIP -> "skip";
            case REVERSE -> "reverse";
            case DRAW_TWO -> "draw_two";
            case CHOOSE_COLOR -> "wild";
            case DRAW_FOUR -> "wild_draw_four";
        };
        String prefix = card.needsColor() ? "" : card.color().name().toLowerCase(java.util.Locale.ROOT) + "_";
        return io.github.rnpmat08.minigames.Minigames.id("textures/gui/relay/" + prefix + face + ".png");
    }

    private static int cardArtWidth(int slotHeight) {
        return Math.round((slotHeight - 2) * 20f / 28);
    }

    private void drawCard(GuiGraphicsExtractor g, RelayCard card, int x, int y, int w, int h,
                          boolean selected, boolean legal) {
        int artWidth = cardArtWidth(h);
        int left = x + (w - artWidth) / 2;
        if (selected || legal) {
            g.outline(left - 1, y, artWidth + 2, h, selected ? GOLD : PAPER);
        }
        // The visible 20×28 face is centered inside each 32×32 texture.
        g.blit(CARD_TEXTURES.get(card.id()), left, y + 1, left + artWidth, y + h - 1,
                6f / 32, 26f / 32, 2f / 32, 30f / 32);
    }
}
