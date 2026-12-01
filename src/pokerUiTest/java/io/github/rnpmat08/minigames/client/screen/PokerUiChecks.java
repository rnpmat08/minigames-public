package io.github.rnpmat08.minigames.client.screen;

import io.github.rnpmat08.minigames.game.poker.Holdem;
import io.github.rnpmat08.minigames.game.poker.PokerRemarks;
import io.github.rnpmat08.minigames.client.poker.PokerDialogueQueue;
import io.github.rnpmat08.minigames.client.poker.PokerSkinFiles;
import io.github.rnpmat08.minigames.client.poker.PokerSkinLinkChecks;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;

/** JDK-only presentation regressions; the Fabric client test covers real widgets and rendering. */
public final class PokerUiChecks {
    public static void main(String[] args) throws IOException {
        for (int height : new int[] {PokerUi.CARD_HEIGHT, PokerUi.COMPACT_CARD_HEIGHT}) {
            check(PokerUi.cardWidth(height) * 7 == height * 5, "Poker cards keep an exact 5:7 aspect ratio at every size");
        }
        var cards = new HashSet<String>();
        var shapes = new HashSet<String>();
        for (int code = 1; code <= 52; code++) {
            check(cards.add(PokerUi.rank(code) + PokerUi.symbol(code)), "Unique visible card");
            check(!PokerUi.rank(code).equals("T"), "Ten spelled out");
            check(PokerUi.rank(code).equals("10") == ((code - 1) % 13 == 8), "Ten encoding");
            if ((code - 1) % 13 == 0) {
                var shape = new StringBuilder();
                for (int y = 0; y < 9; y++) for (int x = 0; x < 7; x++) shape.append(PokerUi.suitPixel(code, x, y) ? '#' : '.');
                check(shapes.add(shape.toString()) && shape.indexOf("#") >= 0, "Distinct suit silhouettes");
            }
            int suit = (code - 1) / 13;
            check(PokerUi.cardColor(code) == (suit == 1 || suit == 2 ? 0xffa62432 : 0xff202427), "Conventional suit colors");
        }
        check(PokerUi.rank(0).isEmpty() && PokerUi.symbol(0).isEmpty() && !PokerUi.suitPixel(0, 3, 3), "Hidden cards carry no face");
        for (String invalid : new String[] {"", "-1", "1.5", "1,000", " 40", "40 ", "oops", "2147483648", "４０"}) {
            check(PokerUi.amount(invalid) == -1, "Invalid number " + invalid);
        }
        var normal = new PokerUi.Wager(20, 10, 40, 1000, true);
        check(normal.validate("40") == PokerUi.Validation.VALID && normal.additional("40") == 30, "Raise-to includes posted chips");
        check(normal.validate("39") == PokerUi.Validation.MINIMUM, "Below minimum");
        check(normal.validate("20") == PokerUi.Validation.ABOVE_CURRENT, "Must increase wager");
        check(normal.validate("1001") == PokerUi.Validation.MAXIMUM, "Above stack");
        var by = PokerUi.RaiseMode.BY;
        var to = PokerUi.RaiseMode.TO;
        check(normal.target("20", by) == 40 && normal.additional("20", by) == 30, "Raise By includes the outstanding call");
        check(new PokerUi.Wager(20, 20, 40, 1000, true).additional("20", by) == 20, "Review example: matched wager");
        check(normal.minimumInput(by) == 20 && normal.maximumInput(by) == 980, "Mode-specific limits");
        check(normal.validate("19", by) == PokerUi.Validation.MINIMUM && normal.validate("981", by) == PokerUi.Validation.MAXIMUM, "By boundaries");
        check(normal.validate("0", by) == PokerUi.Validation.ABOVE_CURRENT, "Zero increase is not a raise");
        check(normal.validate("9999999", by) == PokerUi.Validation.MAXIMUM, "Large inputs do not wrap");
        var shortAllIn = new PokerUi.Wager(90, 20, 150, 110, true);
        check(shortAllIn.shortAllInOnly() && shortAllIn.validate("110") == PokerUi.Validation.VALID, "Short all-in allowed");
        check(shortAllIn.legalMinimumInput(by) == 20 && shortAllIn.sliderInput(0.5, to) == 110,
                "A short all-in defaults to its only legal amount");
        check(shortAllIn.validate("109") == PokerUi.Validation.MINIMUM, "Short non-all-in forbidden");
        check(shortAllIn.validate("20", by) == PokerUi.Validation.VALID && shortAllIn.additional("20", by) == 90, "Short all-in by conversion");
        check(shortAllIn.validate("19", by) == PokerUi.Validation.MINIMUM, "Only short maximum allowed in By mode");
        check(new PokerUi.Wager(90, 90, 150, 500, false).validate("150") == PokerUi.Validation.UNAVAILABLE, "No reopening");
        check(new PokerUi.Wager(0, 0, 20, 4_000_000, true).validate("4000000") == PokerUi.Validation.VALID, "Entire session chip supply fits");
        for (int[] screen : new int[][] {{320, 240}, {427, 240}, {640, 360}, {854, 480}, {1920, 1080}}) {
            var layout = PokerUi.layout(screen[0], screen[1]);
            check(layout.width() <= screen[0] - 12 && layout.height() <= screen[1] - 12, "Panel fits window");
            check(layout.bodyHeight() >= 100 && layout.bodyBottom() < layout.footerTop(), "Scrollable body clear of controls");
            check(182 + 2 * (PokerUi.CARD_WIDTH + PokerUi.CARD_GAP) < layout.width() - 26, "Card groups fit smallest width");
            var table = new PokerUi.Table(layout);
            for (int count = 2; count <= 4; count++) {
                for (int seat = 0; seat < count; seat++) {
                    var panel = table.seat(seat, count);
                    var cardsRect = table.cards(seat, count);
                    check(panel.x() >= 0 && panel.y() >= 20 && panel.right() <= layout.width()
                            && panel.bottom() < table.footerTop(), "Every seat above action controls");
                    check(cardsRect.x() >= panel.x() && cardsRect.y() >= panel.y()
                            && cardsRect.right() <= panel.right() && cardsRect.bottom() <= panel.bottom(), "Hole cards within their seat");
                    check(!panel.overlaps(table.board()), "Board does not overlap seats");
                    for (int other = seat + 1; other < count; other++) check(!panel.overlaps(table.seat(other, count)), "Seats never overlap");
                }
                check(table.board().bottom() < table.seat(0, count).y(), "Board remains above the human");
            }
        }
        compareWithEngine();
        skinImport();
        PokerSkinLinkChecks.verify();
        dialogue();
        System.out.println("Poker UI checks passed (cards, wagers, layouts, engine agreement, local skins, dialogue).");
    }

    private static void skinImport() throws IOException {
        var game = Files.createTempDirectory("minigames-skin-check");
        var folder = game.resolve(PokerSkinFiles.FOLDER);
        try {
            check(PokerSkinFiles.scan(game).skins().isEmpty() && Files.isDirectory(folder), "Catalog creates its local folder");
            var modern = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            modern.setRGB(8, 8, 0xfff112ec);
            ImageIO.write(modern, "png", folder.resolve("modern.png").toFile());
            var legacy = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
            legacy.setRGB(44, 20, 0xff1ef2dd);
            ImageIO.write(legacy, "png", folder.resolve("legacy.PNG").toFile());
            ImageIO.write(new BufferedImage(128, 64, BufferedImage.TYPE_INT_ARGB), "png", folder.resolve("overscale.png").toFile());
            Files.writeString(folder.resolve("broken.png"), "wrong image");
            Files.write(folder.resolve("large.png"), new byte[131_073]);
            var modernBytes = Files.readAllBytes(folder.resolve("modern.png"));
            Files.write(folder.resolve("truncated.png"), java.util.Arrays.copyOf(modernBytes, modernBytes.length - 7));
            var scan = PokerSkinFiles.scan(game);
            check(!scan.unavailable() && scan.rejected() == 4 && scan.skins().size() == 2, "PNG validation and size limits");
            check(scan.skins().getFirst().legacy() && scan.skins().getFirst().pixels().getRGB(39, 52) == 0xff1ef2dd,
                    "Legacy skin mirrors the right arm into the left base layer");
            var imported = scan.skins().getLast();
            check(!imported.legacy() && imported.key().matches("[a-f0-9]{64}")
                    && imported.pixels().getRGB(8, 8) == 0xfff112ec, "Modern skin and content-only key");
            Files.move(folder.resolve("modern.png"), folder.resolve("renamed.png"));
            check(PokerSkinFiles.scan(game).skins().getLast().key().equals(imported.key()), "Rename preserves skin selection");
            Files.delete(folder.resolve("renamed.png"));
            check(PokerSkinFiles.scan(game).skins().stream().noneMatch(s -> s.key().equals(imported.key())), "Missing skin leaves catalog");
            try {
                Files.createSymbolicLink(folder.resolve("linked.png"), game.resolve("outside.png"));
                ImageIO.write(modern, "png", game.resolve("outside.png").toFile());
                check(PokerSkinFiles.scan(game).rejected() == 5, "Symbolic links outside the catalog are rejected");
            } catch (IOException | UnsupportedOperationException unavailable) {
                // Windows installations commonly lack permission to create a symbolic link.
            }
        } finally {
            try (var paths = Files.walk(game)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static void dialogue() {
        var queue = new PokerDialogueQueue();
        List<PokerRemarks.Line> lines = IntStream.rangeClosed(1, 12)
                .mapToObj(i -> new PokerRemarks.Line(i, i < 8 ? 1 : 2, 2, PokerRemarks.Event.CALL, i % 4)).toList();
        queue.update(lines.subList(0, 2), false);
        queue.update(lines.subList(0, 2), true);
        queue.tick();
        check(queue.lines().isEmpty(), "Entries suppressed while off are not replayed");
        queue.update(lines, true);
        queue.tick();
        check(queue.lines().size() == 1 && queue.lines().getFirst().sequence() == 7, "Burst retains only the six newest entries");
        check(queue.unread() == 1, "Newly displayed line counts as unread");
        for (int i = 0; i < 39; i++) queue.tick();
        check(queue.lines().size() == 1, "Client paces arrivals");
        queue.tick();
        check(queue.lines().size() == 2 && queue.lines().getLast().seat() == 2, "Next line is paced and attributed");
        check(queue.lines().getFirst().hand() == 1 && queue.lines().getLast().hand() == 2,
                "Paced remarks keep their original hand number");
        check(queue.unread() == 2, "Unread count follows displayed lines");
        queue.markRead();
        check(queue.unread() == 0, "Opening the log clears unread remarks");
        queue.update(lines, false);
        check(queue.lines().isEmpty(), "Turning dialogue off immediately clears visible rows");
        check(queue.unread() == 0, "Dialogue off clears the badge");
        queue.clear();
        queue.update(lines.subList(0, 1), true);
        queue.tick();
        check(queue.lines().size() == 1, "A new session can reuse sequence numbers");
        var history = IntStream.rangeClosed(1, 50)
                .mapToObj(i -> new PokerRemarks.Line(i, 1, 1, PokerRemarks.Event.CALL, i % 4)).toList();
        queue.restore(history, true);
        check(queue.lines().size() == PokerRemarks.CAPACITY && queue.lines().getLast().sequence() == 50,
                "Reopening restores a bounded history without pacing old remarks again");
    }

    private static void compareWithEngine() {
        for (int bots = 1; bots <= 3; bots++) {
            Holdem game = new Holdem(bots, 150, new Random(bots));
            game.startHand();
            for (int turn = 0; game.actor() >= 0 && turn < 100; turn++) {
                int actor = game.actor();
                var options = game.options(actor);
                var ui = new PokerUi.Wager(game.currentBet(), game.publicSeats().get(actor).streetChips(),
                        options.minTarget(), options.maxTarget(), options.canRaise());
                for (int target : new int[] {0, game.currentBet(), options.minTarget() - 1,
                        options.minTarget(), options.maxTarget(), options.maxTarget() + 1}) {
                    var copy = Holdem.restore(game.snapshot(), new Random(1));
                    boolean accepted;
                    try {
                        copy.act(actor, game.currentBet() == 0 ? Holdem.Action.BET : Holdem.Action.RAISE, target);
                        accepted = true;
                    } catch (IllegalArgumentException expected) { accepted = false; }
                    check(accepted == (ui.validate(Integer.toString(target)) == PokerUi.Validation.VALID), "UI and engine legality agree");
                    if (target >= game.currentBet()) {
                        String increase = Integer.toString(target - game.currentBet());
                        check(accepted == (ui.validate(increase, PokerUi.RaiseMode.BY) == PokerUi.Validation.VALID), "By agrees with engine, including reopening");
                        check(ui.target(increase, PokerUi.RaiseMode.BY) == target, "Both modes submit the same target");
                    }
                }
                game.act(actor, options.toCall() > 0 ? Holdem.Action.CALL : Holdem.Action.CHECK, 0);
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
