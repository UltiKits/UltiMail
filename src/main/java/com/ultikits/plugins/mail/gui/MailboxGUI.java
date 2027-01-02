package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Ack;
import com.ultikits.ultitools.ui.Choice;
import com.ultikits.ultitools.ui.ChoiceOption;
import com.ultikits.ultitools.ui.Layout;
import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.ui.UiPage;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.ui.UiSession;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.BuildScope;
import com.ultikits.ultitools.ui.layout.Theme;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import com.ultikits.ultitools.ui.layout.Canvas;
import com.ultikits.ultitools.ui.layout.ItemNames;
import com.ultikits.ultitools.ui.layout.LayoutPart;
import com.ultikits.ultitools.ui.layout.UiComponent;

import static com.ultikits.ultitools.ui.layout.Node.Alignment.*;
import static com.ultikits.ultitools.ui.layout.FontSize.*;
import static com.ultikits.plugins.mail.gui.Harbor.*;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntFunction;

/** One dialog flow per invocation. Only IDs cross a player interaction. */
public class MailboxGUI {
    private static final Harbor<Action> ART = new Harbor<>();
    static final int SLOTS_PER_PAGE = 8;
    private sealed interface Action {}
    private record More(Text message, int offset, int color) implements Action {}
    private record Browse(int page) implements Action {}
    private sealed interface Letter extends Action { String id(); }
    private record Read(String id) implements Letter {}
    private record Turn(String id, int page) implements Letter {}
    private record Claim(String id) implements Letter {}
    private record Screen(int listPage, Layout<Action> layout) {}

    private final UiService ui;
    private final Scheduler scheduler;
    private final Player player;
    final Messages messages;
    private final boolean sent;
    private final MailService mailService;

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    public MailboxGUI(UiService ui, Scheduler scheduler, Messages messages,
                      Player player, MailService mailService) {
        this(ui, scheduler, messages, player, mailService, false);
    }

    MailboxGUI(UiService ui, Scheduler scheduler, Messages messages,
               Player player, MailService mailService, boolean sent) {
        this.ui = ui;
        this.scheduler = scheduler;
        this.messages = messages;
        this.player = player;
        this.mailService = mailService;
        this.sent = sent;
    }

    private CompletableFuture<List<MailData>> visible() {
        var owner = player.getUniqueId();
        return CompletableFuture.supplyAsync(() -> sent ? mailService.getSentMails(owner)
                : mailService.getInbox(owner), scheduler.async());
    }

    public void open() {
        var world = player.getWorld();
        visible().thenAcceptAsync(mails -> {
            if (!allowed(world)) return;
            new Session(world).start(list(mails, 1, null));
        }, scheduler.entity(player)).exceptionally(error -> {
            if (!(error.getCause() instanceof java.util.concurrent.RejectedExecutionException)) {
                org.bukkit.Bukkit.getLogger().log(java.util.logging.Level.WARNING, "UltiMail dialog", error);
            }
            return null;
        });
    }

    private boolean allowed(World world) {
        if (!player.isOnline() || player.isDead() || player.getWorld() != world) return false;
        if (player.hasPermission("ultimail.use")) return true;
        messages.send(player, messages.key("mail.recall.no_permission"));
        return false;
    }

    private final class Session {
        private final World world;
        private UiSession<Ack> session;

        Session(World world) { this.world = world; }

        void start(Screen first) {
            session = UiPage.of(first).<Action>view(Screen::layout).onAsync((state, action) ->
                    visible().thenApplyAsync(mails -> {
                        if (!session.isOpen() || !allowed(world)) return UiPage.end();
                        return UiPage.next(select(state.listPage(), action, mails));
                    }, scheduler.entity(player))).show(ui, player);
        }
    }

    private Screen select(int page, Action action, List<MailData> mails) {
        if (action instanceof More more) return remainder(page, more);
        if (action instanceof Browse(int target)) return list(mails, target, null);
        String id = ((Letter) action).id();
        for (MailData mail : mails) {
            if (id == null || !id.equals(mail.getId())) continue;
            if (!sent && action instanceof Claim) return claim(mail, mails, page);
            Text feedback = action instanceof Read ? handleMailClick(mail) : null;
            return detail(mail, page, action instanceof Turn turn ? turn.page() : 1, feedback, false);
        }
        return list(mails, page, Text.of(messages.key("mail.gui.gone")));
    }

    private static Layout.Builder<Action> stationery(Layout.Builder<Action> layout) {
        return layout.noTitle().style(LayoutPart.LEAVE, (style, state) ->
                style.fill(Harbor.CARD).textColor(MUTED).radius(0).border(0x0d1120));
    }

    private Screen list(List<MailData> mails, int requested, Text feedback) {
        if (feedback != null) messages.send(player, feedback);
        Arg name = Arg.string("player", player.getName());
        Text title = sent ? Text.of(messages.key("mail.gui.sent.title"), name)
                : Text.of(messages.key("mail.gui.inbox.title"), name);
        var layout = Layout.<Action>builder(panel(title)).theme(Theme.DARK).appearance(Layout.Appearance.PANEL);
        stationery(layout);
        boolean single = sent && mails.size() == 1;
        int height = single || mails.isEmpty() ? 90 : Math.min(162, 24 + 18 * Math.min(mails.size(), SLOTS_PER_PAGE));
        var inbox = Canvas.<Action>builder(288, height);
        if (feedback == null || mails.isEmpty()) {
            Arg count = Arg.number("count", mails.size());
            if (sent) {
                boolean compact = mails.size() > 1;
                Text owner = msg(messages.key("mail.panel.sent.owner"), name, count);
                ART.sentHeader(inbox, msg(messages.key("mail.panel.sent.title")), owner, compact, player.getName().length() > 9);
            } else {
                boolean longName = player.getName().length() > 7;
                ART.header(inbox, msg(messages.key("mail.panel.inbox")), null, true, longName);
                Text owner = msg(messages.key("mail.panel.owner"), name, count);
                Text unread = msg(messages.key("mail.panel.unread"), Arg.number("count", mails.stream().filter(m -> !m.isRead()).count()));
                inbox.at(54, 9, Node.hover(owner, owner, ART.label(owner, longName ? 107 : 52, BODY, MUTED, false, START)));
                inbox.at(161, 9, Node.hover(unread, unread, ART.label(unread, 41, SMALL, ACCENT, false, CENTER)));
            }
        }
        if (mails.isEmpty()) {
            Text empty = Text.of(messages.key("mail.gui.empty"));
            inbox.at(136, 29, Node.icon(UiIcon.item(Material.PAPER), 16));
            inbox.at(0, 54, ART.label(panel(empty), 288, BODY, WHITE, false, CENTER));
            if (feedback != null) inbox.at(1, 66, result(panel(feedback), 285, 2, GOLD));
            return new Screen(1, layout.root(inbox.build()).build());
        }
        int total = Math.ceilDiv(mails.size(), SLOTS_PER_PAGE);
        int page = Math.clamp(requested, 1, total);
        int start = (page - 1) * SLOTS_PER_PAGE;
        var plain = Choice.<Action>builder(title).theme(Theme.DARK);
        Text count = Text.of(mails.size() == 1 ? messages.key("mail.gui.total_one") : messages.key("mail.gui.total"), Arg.number("count", mails.size()));
        plain.addBody(feedback == null ? count : feedback);
        int index = 0;
        var visible = mails.subList(start, Math.min(start + SLOTS_PER_PAGE, mails.size()));
        int personX = visible.stream().anyMatch(mail -> person(mail).length() > 7) ? 119 : 167;
        for (MailData mail : visible) {
            boolean pending = mail.hasItems() && !mail.isClaimed();
            Text status = status(mail);
            Text subject = Text.of(messages.key("mail.gui.mail.name"),
                    Arg.text("status", status), Arg.string("subject", shorten(mail.getSubject(), 16)));
            Text label = Text.of(messages.key("mail.gui.entry"), Arg.text("name", subject),
                    Arg.string("person", person(mail)), Arg.text("items", pending
                            ? Text.of(messages.key("mail.gui.pending")) : Text.plain("")));
            Text tip = Text.of(messages.key("mail.gui.tooltip"), Arg.text("time", time(mail)),
                    Arg.string("person", person(mail)), Arg.text("items", pending ? attachmentStatus(mail) : Text.plain("")),
                    Arg.string("subject", Objects.toString(mail.getSubject(), "")),
                    Arg.text("body", Text.of(messages.key("mail.lore.preview"),
                            Arg.string("preview", shorten(mail.getContent(), 30)))));
            Read read = new Read(mail.getId());
            plain.option(new ChoiceOption<>(read, label, tip));
            if (single) {
                inbox.at(0, 31, Node.target(playerText(literal(mail.getSubject())), read, sentCard(mail)).key("read-" + mail.getId()).hint(tip));
                continue;
            }
            int h = index == 7 ? 13 : 16;
            var row = Canvas.<Action>builder(288, h);
            boolean seen = mail.isRead();
            ART.rect(row, 0, 0, 288, h, seen ? 0x1d2335 : index % 2 == 0 ? 0x2a3146 : Harbor.CARD);
            if (!seen) ART.rect(row, 0, 0, 2, h, ACCENT);
            row.at(6, 4, Node.icon(UiIcon.item(pending ? Material.BUNDLE : Material.PAPER), 8));
            Text subjectLine = playerText(literal(mail.getSubject()));
            row.at(19, 4, ART.label(subjectLine, personX - 23, BODY, seen ? MUTED : WHITE, !seen, START));
            row.at(personX, 4, ART.label(playerText(literal(person(mail))), 211 - personX, BODY, MUTED, false, START));
            if (sent && mail.hasItems()) row.at(213, 4, ART.label(mail.isClaimed() ? msg(messages.key("mail.panel.taken"))
                    : msg(messages.key("mail.panel.waiting")), 39, SMALL, mail.isClaimed() ? MUTED : GOLD, false, END));
            else if (pending) row.at(213, 4, ART.label(msg(messages.key("mail.panel.pending")), 39, SMALL, GOLD, true, END));
            Text readState = seen ? msg(messages.key("mail.panel.read")) : sent
                    ? msg(messages.key("mail.panel.sent.unread")) : msg(messages.key("mail.panel.new"));
            row.at(255, 4, ART.label(readState, 29, SMALL,
                    seen ? LOW : ACCENT, false, END));
            inbox.at(0, 23 + 18 * index++, Node.target(subjectLine, read, row.build()).key("read-" + mail.getId()).hint(tip));
        }
        navigation(plain, page, total, Browse::new);
        pages(inbox, 9, page, total, Browse::new);
        if (feedback != null) {
            inbox.at(1, 1, result(panel(feedback), total > 1 ? 199 : 285, 2, GOLD));
        }
        return new Screen(page, layout.root(inbox.build()).fallback(plain.build()).build());
    }

    private Node<Action> sentCard(MailData mail) {
        var card = Canvas.<Action>builder(288, 52);
        card.at(0, 0, ART.tile(288, 52, CARD, 2));
        card.at(10, 15, ART.tile(22, 22, 0x0d1120, 2));
        card.at(13, 18, Node.icon(UiIcon.item(mail.hasItems() ? Material.BUNDLE : Material.PAPER), 16));
        card.at(41, 14, ART.label(playerText(literal(mail.getSubject())), 140, TITLE, WHITE, true, START));
        card.at(41, 32, ART.label(msg(messages.key("mail.panel.to"), Arg.string("receiver", person(mail))),
                132, BODY, MUTED, false, START));
        card.at(182, 15, ART.label(mail.isRead() ? msg(messages.key("mail.panel.sent.read"))
                : msg(messages.key("mail.panel.sent.unread")), 85, BODY, mail.isRead() ? MUTED : ACCENT, false, END));
        if (mail.hasItems()) card.at(174, 32, ART.label(sentItems(mail), 93, BODY, MUTED, false, END));
        for (int i = 0; i < 5; i++) ART.rect(card, 279 - Math.abs(2 - i), 25 + i, 1, 1, ACCENT);
        return card.build();
    }

    private Text sentItems(MailData mail) {
        return mail.isClaimed() ? msg(messages.key("mail.panel.sent.claimed")) : msg(messages.key("mail.panel.sent.pending"));
    }

    private Text msg(com.ultikits.ultitools.text.MessageKey key, Arg... args) {
        return panel(Text.of(key, args));
    }

    private void pages(Canvas.Builder<Action> c, int y, int page, int total, IntFunction<Action> change) {
        if (total <= 1) return;
        c.at(202, y - 4, ART.arrow(false, page > 1 ? change.apply(page - 1) : null, msg(messages.key("mail.gui.previous_page"))));
        c.at(229, y, ART.label(Text.plain(page + " / " + total), 32, SMALL, WHITE, false, CENTER));
        c.at(261, y - 4, ART.arrow(true, page < total ? change.apply(page + 1) : null, msg(messages.key("mail.gui.next_page"))));
    }

    private void navigation(Choice.Builder<Action> plain, int page, int total,
                            IntFunction<Action> change) {
        if (page > 1) plain.option(change.apply(page - 1), Text.of(messages.key("mail.gui.previous_page")));
        if (page < total) plain.option(change.apply(page + 1), Text.of(messages.key("mail.gui.next_page")));
    }

    // Resolve only the panel copy. The native dialog and hover keep client translations and styles.
    private Text panel(Text value) {
        return clean(value, "[&§]");
    }

    private Text playerText(Text value) {
        return clean(value, "§");
    }

    private Text clean(Text value, String prefix) {
        String plain = PlainTextComponentSerializer.plainText().serialize(messages.render(value, player));
        return Text.plain(plain.replaceAll("(?i)" + prefix + "(?:#[0-9a-f]{6}|[0-9a-fk-orx])", "").replaceAll("\\R", " "));
    }

    private Text literal(String value) {
        return Text.of(messages.key("mail.gui.subject"), Arg.string("subject", Objects.toString(value, "")));
    }

    Text status(MailData mail) {
        return Text.of(messages.key(mail.isRead() ? "mail.lore.read" : "mail.lore.unread"));
    }

    private String person(MailData mail) {
        return Objects.toString(sent ? mail.getReceiverName() : mail.getSenderName(), "");
    }

    private Text time(MailData mail) {
        return Text.of(messages.key("mail.lore.time"), Arg.string("time", formatTime(mail.getSentTime())));
    }

    Text handleMailClick(MailData mail) {
        // Only opening the letter reserves commands. Paging never retries them.
        if (sent) return null;
        if (!mail.isRead()) mailService.markAsRead(mail);
        if (mail.hasCommands() && !mail.isCommandsExecuted()) {
            var feedback = new ArrayList<Text>(1);
            mailService.executeMailCommandsDeferred(player, mail,
                    () -> feedback.add(Text.of(messages.key("mail.commands.not_recorded"))));
            return feedback.isEmpty() ? null : feedback.getFirst();
        }
        return null;
    }

    private static String materialName(Material material) {
        String name = material.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private record Line(Text text, ItemStack item) {}

    // Native dialogs add spacing between bodies. Let the client wrap each paragraph.
    private List<List<Text>> plainPages(List<String> paragraphs, List<Line> attachments) {
        final int budget = 170;
        var pages = new ArrayList<List<Text>>();
        pages.add(new ArrayList<>());
        int room = budget;
        for (String paragraph : paragraphs) {
            int start = 0;
            int remaining = paragraph.codePointCount(0, paragraph.length());
            do {
                if (room == 0 || pages.getLast().size() == 5) {
                    pages.add(new ArrayList<>());
                    room = budget;
                }
                int length = Math.min(room, remaining);
                int end = paragraph.offsetByCodePoints(start, length);
                pages.getLast().add(Text.of(messages.key("mail.detail.content"),
                        Arg.string("content", paragraph.substring(start, end))));
                room -= length;
                remaining -= length;
                start = end;
            } while (remaining > 0);
        }
        for (Line item : attachments) {
            if (pages.getLast().size() == 5) pages.add(new ArrayList<>());
            pages.getLast().add(item.text());
        }
        return pages;
    }

    private Screen detail(MailData mail, int listPage, int requested, Text feedback, boolean received) {
        String full = Objects.toString(mail.getSubject(), "");
        String title = subjectTitle(full);
        var layout = Layout.<Action>builder(playerText(literal(title))).theme(Theme.DARK).appearance(Layout.Appearance.PANEL);
        var plain = Choice.<Action>builder(literal(title)).theme(Theme.DARK);
        var attachments = new ArrayList<Line>();
        if (mail.hasItems()) {
            for (var item : mailService.attachmentPreview(mail)) {
                if (item == null || item.getType().isAir()) continue;
                var meta = item.getItemMeta();
                Component name = meta.hasDisplayName() ? meta.displayName() : Component.translatable(item.getType()).fallback(materialName(item.getType()));
                attachments.add(new Line(Text.of(messages.key("mail.gui.item"),
                        Arg.text("item", Text.literal(name)), Arg.number("count", item.getAmount())), item));
            }
        }
        var paragraphs = new ArrayList<String>();
        if (!title.equals(full)) paragraphs.add(full);
        Objects.toString(mail.getContent(), "").lines().forEach(paragraphs::add);
        var bodies = plainPages(paragraphs, attachments);
        int total = bodies.size();
        int page = Math.clamp(requested, 1, total);
        var header = new ArrayList<Text>();
        if (feedback != null) header.add(feedback);
        header.add(sent ? Text.of(messages.key("mail.lore.to"), Arg.string("receiver", person(mail)))
                : Text.of(messages.key("mail.lore.from"), Arg.string("sender", person(mail))));
        header.add(time(mail));
        if (mail.hasItems()) header.add(attachmentStatus(mail));
        for (Text text : header) plain.addBody(text);
        bodies.get(page - 1).forEach(plain::addBody);
        String id = mail.getId();
        Text back = Text.of(messages.key("mail.gui.back"));
        if (!sent && mail.hasItems() && !mail.isClaimed()) {
            Text claim = Text.of(messages.key("mail.gui.claim"));
            plain.option(new Claim(id), claim);
        }
        plain.option(new Browse(listPage), back);
        navigation(plain, page, total, n -> new Turn(id, n));
        var copy = paragraphs.stream().map(value -> playerText(Text.of(messages.key("mail.detail.content"),
                Arg.string("content", value)))).toList();
        UiComponent<Action> letter = scope -> {
            // Keep page boundaries stable after the first read, even when the retry notice disappears.
            int rows = mail.hasItems() || (!sent && mail.hasCommands()) ? 6 : 8;
            var sheets = LetterSheets.paginate(scope, copy.stream().map(scope::plain).toList(), rows);
            return letter(scope, mail, listPage, requested, attachments, sheets, feedback, back, received);
        };
        return new Screen(listPage, stationery(layout).root(letter).fallback(plain.build()).build());
    }

    private Node<Action> letter(BuildScope scope, MailData mail, int listPage, int requested, List<Line> lines,
                                List<List<String>> content, Text feedback, Text back, boolean success) {
        int items = lines.size();
        boolean shortNote = content.size() == 1 && content.getFirst().size() <= 3 && mail.hasItems();
        int sheets = shortNote ? 0 : content.size();
        int total = Math.max(1, sheets + Math.ceilDiv(items, 3));
        int page = Math.clamp(requested, 1, total);
        boolean gifts = page > sheets;
        boolean hasAttachments = mail.hasItems();
        // Use all 18 client rows so short letters do not gain a centered blank row above the header.
        var c = Canvas.<Action>builder(288, 162);
        String id = mail.getId();
        Text subject = literal(mail.getSubject());
        ART.header(c, playerText(subject), subject, false, !gifts || Objects.toString(mail.getSubject(), "").length() > 10);
        c.at(207, 9, ART.label(Text.plain(formatTime(mail.getSentTime())), 78, SMALL, MUTED, false, END));
        int paper = gifts ? 56 : hasAttachments || feedback != null ? 82 : 104;
        c.at(0, 30, ART.tile(288, paper, 0xd6b692, 2));
        c.at(0, 30, ART.tile(288, paper - 2, 0xffefd1, 2));
        UiIcon icon = UiIcon.item(Material.PAPER);
        String contact = sent ? mail.getReceiverUuid() : mail.getSenderUuid();
        if (contact != null) {
            try {
                icon = UiIcon.head(java.util.UUID.fromString(contact));
            } catch (IllegalArgumentException ignored) {
                // Legacy system letters use a non-UUID sender.
            }
        }
        c.at(10, 36, Node.icon(icon, 8));
        c.at(23, 36, ART.label(sent ? msg(messages.key("mail.panel.to"), Arg.string("receiver", person(mail)))
                : msg(messages.key("mail.lore.from"), Arg.string("sender", person(mail))), 220, BODY, 0x744432, true, START));
        for (int i = 0; i < 3; i++) ART.rect(c, 247 + 6*i, 36, 3, 7, i == 1 ? 0x7394a6 : 0xc96953);
        ART.rect(c, 10, 48, 267, 1, 0xdfcaa9);
        ART.rect(c, 281, 30, 7, 7, INK);
        ART.rect(c, 281, 34, 3, 3, 0xdbbd97);
        ART.rect(c, 278, 30, 3, 7, 0xdbbd97);
        ART.rect(c, 281, 37, 7, 2, 0xdbbd97);

        if (!gifts || shortNote) {
            var sheet = content.get(shortNote ? 0 : page - 1);
            for (int row = 0; row < sheet.size(); row++) {
                String line = sheet.get(row);
                if (!line.isEmpty()) c.at(10, 54 + row * 9, ART.label(Text.plain(line),
                        LetterSheets.WIDTH, BODY, 0x392c36, false, START));
            }
        }
        if (gifts) {
            int first = 3 * (page - sheets - 1);
            for (int i = first; i < Math.min(first + 3, lines.size()); i++) {
                c.at(97 * (i - first), 90, slot(scope, lines.get(i), mail.isClaimed()));
            }
            if (!shortNote && !sent) c.at(10, 54, ART.label(panel(attachmentStatus(mail)), 267, BODY, 0x392c36, false, START));
        }
        boolean multiline = false;
        if (feedback != null) {
            if (success) {
                for (int i = 0; i < 5; i++) ART.rect(c, 9 - i, 119 + i, 2, 1, GREEN);
                ART.rect(c, 4, 121, 1, 2, GREEN);
            }
            int width = total > 1 && hasAttachments ? 180 : 268;
            Text message = panel(feedback);
            multiline = scope.width(message, SMALL, false) > width;
            c.at(16, multiline ? 114 : 117, resultLines(scope, message, 0, width, multiline ? 3 : 1, success ? GREEN : GOLD));
        } else if (hasAttachments) {
            c.at(4, 117, ART.label(sent ? sentItems(mail) : msg(items == 1 ? messages.key("mail.panel.items_one") : messages.key("mail.panel.items"), Arg.number("count", items)), 180, SMALL, MUTED, false, START));
        }
        int y = multiline ? 148 : gifts ? 135 : 144;
        c.at(0, y - 5, ART.button(105, panel(back), new Browse(listPage), "back-" + id, false));
        if (hasAttachments && !sent) {
            boolean claimed = mail.isClaimed();
            c.at(110, y - 5, ART.button(178, claimed ? msg(messages.key("mail.panel.claimed")) : msg(messages.key("mail.gui.claim")),
                    claimed ? null : new Claim(id), "claim-" + id, !claimed));
        }
        pages(c, hasAttachments ? 117 : y, page, total, n -> new Turn(id, n));
        return c.build();
    }

    // Each visible line is measured at the same font size as the label. Extra-long
    // catalogue overrides can continue without repeating a claim or read action.
    private UiComponent<Action> result(Text message, int width, int rows, int color) {
        return scope -> resultLines(scope, message, 0, width, rows, color);
    }

    private Node<Action> resultLines(BuildScope scope, Text message, int start, int width, int rows,
                                     int color) {
        var c = Canvas.<Action>builder(width, rows * 9);
        String text = scope.plain(message);
        int end = start;
        for (int row = 0; row < rows && end < text.length(); row++) {
            end = LetterSheets.fit(scope, text, end, width, SMALL);
        }
        boolean overflow = end < text.length();
        int available = overflow ? width - 32 : width;
        for (int row = 0; row < rows && start < text.length(); row++) {
            end = LetterSheets.fit(scope, text, start, available, SMALL);
            c.at(0, row * 9, ART.label(Text.plain(text.substring(start, end)), available, SMALL, color, false, START));
            start = end;
        }
        if (overflow) c.at(width - 27, rows * 9 - 16, ART.arrow(true, new More(message, start, color),
                msg(messages.key("mail.gui.next_page")), "more-result"));
        return c.build();
    }

    private Screen remainder(int listPage, More more) {
        Text back = msg(messages.key("mail.gui.back"));
        UiComponent<Action> content = scope -> {
            var c = Canvas.<Action>builder(288, 162);
            c.at(2, 3, resultLines(scope, more.message(), more.offset(), 284, 14, more.color()));
            c.at(0, 139, ART.button(105, back, new Browse(listPage), "back", false));
            return c.build();
        };
        return new Screen(listPage, stationery(Layout.<Action>builder(back).theme(Theme.DARK)
                .appearance(Layout.Appearance.PANEL)).root(content).build());
    }

    private Node<Action> slot(BuildScope scope, Line line, boolean claimed) {
        var c = Canvas.<Action>builder(94, 22);
        c.at(0, 0, ART.tile(94, 22, Harbor.CARD, 1));
        c.at(5, 2, ART.attachmentIcon(line.item().getType()));
        // The count sits on the corner of the icon, as in an inventory, so the name gets the whole width.
        Text count = Text.plain("×" + line.item().getAmount());
        int w = scope.width(count, SMALL, true);
        ART.rect(c, 22 - w, 13, w + 2, 8, INK);
        c.at(23 - w, 13, ART.label(count, w, SMALL, claimed ? MUTED : GOLD, true, START));
        String name = scope.plain(playerText(ItemNames.of(line.item(), scope)));
        int end = LetterSheets.fit(scope, name, 0, 66, BODY);
        if (end < name.length()) {
            int space = name.lastIndexOf(' ', end);
            if (space > 0) end = space;
            c.at(27, 12, ART.label(Text.plain(name.substring(end).strip()), 66, BODY, WHITE, false, START));
        }
        c.at(27, end < name.length() ? 2 : 7, ART.label(Text.plain(name.substring(0, end)), 66, BODY, WHITE, false, START));
        return Node.hover(playerText(line.text()), line.text(), c.build());
    }

    private Text attachmentStatus(MailData mail) {
        if (sent) return mail.isClaimed() ? Text.of(messages.key("mail.sent.status.claimed"))
                : Text.of(messages.key("mail.sent.status.has_items"));
        return mail.isClaimed() ? Text.of(messages.key("mail.inbox.status.claimed"))
                : Text.of(messages.key("mail.inbox.status.has_items"));
    }

    private Screen claim(MailData mail, List<MailData> mails, int page) {
        if (mail.isClaimed()) {
            return list(mails, page, Text.of(messages.key("mail.claim.already_claimed")));
        }
        if (!mail.hasItems()) {
            return list(mails, page, null);
        }
        int requiredSlots = mailService.getItemCount(mail);
        if (countEmptySlots(player) < requiredSlots) {
            return list(mails, page, Text.of(requiredSlots == 1 ? messages.key("mail.claim.inventory_full_one") : messages.key("mail.claim.inventory_full"), Arg.number("slots", requiredSlots)));
        }
        MailService.ClaimResult result = mailService.claimAttachment(mail, player);
        return switch (result.getStatus()) {
            case CLAIMED -> {
                Text success = Text.of(result.getItems().length == 1 ? messages.key("mail.claim.success_one") : messages.key("mail.claim.success"), Arg.number("count", result.getItems().length));
                messages.send(player, success);
                // recordOnce updated the claim flag. Redraw without repeating read actions.
                yield detail(mail, page, 1, success, true);
            }
            case NOT_RECORDED -> list(mails, page, Text.of(messages.key("mail.claim.not_recorded")));
            case NOTHING_TO_CLAIM -> list(mails, page, null);
        };
    }

    /** Approximate dialog title width, reserving one cell for an ellipsis only on overflow. */
    private static String subjectTitle(String subject) {
        int width = 0;
        int cut = 0;
        for (int i = 0; i < subject.length();) {
            int cp = subject.codePointAt(i);
            width += cp < 0x2E80 || (cp >= 0xFF61 && cp <= 0xFFDC) ? 1 : 2;
            if (width > 24) return subject.substring(0, cut) + "…";
            i += Character.charCount(cp);
            if (width < 24) cut = i;
        }
        return subject;
    }

    static int countEmptySlots(Player player) {
        int count = 0;
        for (var item : player.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) {
                count++;
            }
        }
        return count;
    }

    private static String shorten(String value, int limit) {
        if (value == null) return "";
        return value.codePointCount(0, value.length()) > limit
                ? value.substring(0, value.offsetByCodePoints(0, limit)) + "…" : value;
    }

    public static String formatTime(long epochMillis) {
        return TIME_FORMAT.format(Instant.ofEpochMilli(epochMillis));
    }
}
