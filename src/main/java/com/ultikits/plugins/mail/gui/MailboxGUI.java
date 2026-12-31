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
import com.ultikits.ultitools.ui.Tone;
import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.ui.UiPage;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.ui.UiSession;
import com.ultikits.ultitools.ui.layout.Badge;
import com.ultikits.ultitools.ui.layout.Controls;
import com.ultikits.ultitools.ui.layout.EmptyState;
import com.ultikits.ultitools.ui.layout.FontSize;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.Style;
import com.ultikits.ultitools.ui.layout.Theme;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;

import com.ultikits.ultitools.ui.layout.Canvas;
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
        if (!sent) stationery(layout);
        var inbox = sent ? null : Canvas.<Action>builder(288, mails.isEmpty() ? 90 : Math.min(162, 24 + 18 * Math.min(mails.size(), 8)));
        if (!sent && (feedback == null || mails.isEmpty())) {
            ART.header(inbox, msg(messages.key("mail.panel.inbox")), null, true, false);
            Text owner = msg(messages.key("mail.panel.owner"), name, Arg.number("count", mails.size()));
            Text unread = msg(messages.key("mail.panel.unread"), Arg.number("count", mails.stream().filter(m -> !m.isRead()).count()));
            inbox.at(54, 9, Node.hover(owner, owner, ART.label(owner, 52, BODY, MUTED, false, START)));
            inbox.at(161, 9, Node.hover(unread, unread, ART.label(unread, 41, SMALL, ACCENT, false, CENTER)));
        }
        var nodes = new ArrayList<Node<Action>>();
        if (feedback != null) nodes.add(Node.text(panel(feedback)));
        if (mails.isEmpty()) {
            Text empty = Text.of(messages.key("mail.gui.empty"));
            if (!sent) {
                inbox.at(136, 29, Node.icon(UiIcon.item(Material.PAPER), 16));
                inbox.at(0, 54, ART.label(panel(empty), 288, BODY, WHITE, false, CENTER));
                if (feedback != null) inbox.at(0, 72, ART.label(panel(feedback), 288, BODY, GOLD, false, CENTER));
                return new Screen(1, layout.root(inbox.build()).build());
            }
            nodes.add(EmptyState.<Action>builder(panel(empty)).build());
            return new Screen(1, layout.root(Node.column(2, nodes)).build());
        }
        int total = Math.ceilDiv(mails.size(), SLOTS_PER_PAGE);
        int page = Math.clamp(requested, 1, total);
        int start = (page - 1) * SLOTS_PER_PAGE;
        var plain = Choice.<Action>builder(title).theme(Theme.DARK);
        Text count = Text.of(messages.key("mail.gui.total"), Arg.number("count", mails.size()));
        plain.addBody(feedback == null ? count : feedback);
        if (feedback == null) nodes.add(Node.<Action>text(panel(count)).size(FontSize.SMALL));
        var cards = new ArrayList<Node<Action>>();
        int index = 0;
        for (MailData mail : mails.subList(start, Math.min(start + SLOTS_PER_PAGE, mails.size()))) {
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
            if (!sent) {
                int h = index == 7 ? 13 : 16;
                var row = Canvas.<Action>builder(288, h);
                boolean seen = mail.isRead();
                ART.rect(row, 0, 0, 288, h, seen ? 0x1d2335 : index % 2 == 0 ? 0x2a3146 : Harbor.CARD);
                if (!seen) ART.rect(row, 0, 0, 2, h, ACCENT);
                row.at(6, 4, Node.icon(UiIcon.item(pending ? Material.BUNDLE : Material.PAPER), 8));
                int senderX = person(mail).length() > 7 ? 119 : 167;
                Text subjectLine = panel(literal(mail.getSubject()));
                row.at(19, 4, ART.label(subjectLine, senderX - 23, BODY, seen ? MUTED : WHITE, !seen, START));
                row.at(senderX, 4, ART.label(panel(literal(person(mail))), 211 - senderX, BODY, MUTED, false, START));
                if (pending) row.at(213, 4, ART.label(msg(messages.key("mail.panel.pending")), 39, SMALL, GOLD, true, END));
                row.at(255, 4, ART.label((seen ? msg(messages.key("mail.panel.read")) : msg(messages.key("mail.panel.new"))), 27, SMALL,
                        seen ? LOW : ACCENT, false, END));
                inbox.at(0, 23 + 18 * index++, Node.target(subjectLine, read, row.build()).key("read-" + mail.getId()).hint(tip));
                continue;
            }
            var card = Node.<Action>row(2, Node.icon(UiIcon.item(pending ? Material.BUNDLE : Material.PAPER), 16),
                    Node.fill(Node.column(1, Node.<Action>text(panel(literal(mail.getSubject()))).overflow(Node.Overflow.ELLIPSIS),
                            Node.<Action>text(panel(literal(person(mail)))).size(FontSize.SMALL).overflow(Node.Overflow.ELLIPSIS))),
                    Badge.of(panel(status), mail.isRead() ? Tone.DEFAULT : Tone.INFO));
            cards.add(Node.target(panel(label), read, Node.box(SENT_CARD, card)).key("read-" + mail.getId()).hint(tip));
        }
        navigation(plain, page, total, Browse::new);
        if (!sent) {
            if (feedback != null) {
                // Keep every row reachable while the result replaces the header.
                var result = Canvas.<Action>builder(288, 22);
                ART.rect(result, 0, 0, 288, 22, INK);
                result.at(1, 0, Node.hover(panel(feedback), feedback, Node.box(Style.builder().width(199)
                        .fontSize(SMALL).textColor(GOLD).maxLines(2).build(), Node.text(panel(feedback)))));
                inbox.at(0, 0, result.build());
            }
            pages(inbox, 9, page, total, Browse::new);
            return new Screen(page, layout.root(inbox.build()).fallback(plain.build()).build());
        }
        nodes.add(Node.grid(2, 3, cards));
        if (total > 1) layout.footer(Controls.pages(page, total, Browse::new));
        return new Screen(page, layout.root(Node.column(2, nodes)).fallback(plain.build()).build());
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

    private static final Style SENT_CARD = Style.builder().fill(Theme.DARK.surface()).border(Theme.DARK.border())
            .padding(2).radius(3).build();

    // Resolve only the panel copy. The native dialog and hover keep client translations and styles.
    private Text panel(Text value) {
        String plain = PlainTextComponentSerializer.plainText().serialize(messages.render(value, player));
        return Text.plain(plain.replaceAll("(?i)[&§](?:#[0-9a-f]{6}|[0-9a-fk-orx])", "").replaceAll("\\R", " "));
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

    private record Line(Text text, Material item, Text name, int amount) {
        Line(Text text, Material item) { this(text, item, null, 0); }
    }

    private void wrap(List<Line> lines, String value) {
        for (String paragraph : value.split("\n", -1)) {
            int start = 0;
            do {
                int end = start;
                int boundary = start;
                int width = 0;
                while (end < paragraph.length()) {
                    int cp = paragraph.codePointAt(end);
                    width += cp < 128 ? 7 : 10;
                    if (width > 260) break;
                    end += Character.charCount(cp);
                    if (Character.isWhitespace(cp) || cp >= 0x2E80 || ",.;:!?-".indexOf(cp) >= 0) boundary = end;
                }
                if (end < paragraph.length() && boundary > start) end = boundary;
                lines.add(new Line(Text.of(messages.key("mail.detail.content"),
                        Arg.string("content", paragraph.substring(start, end))), null));
                start = end;
            } while (start < paragraph.length());
        }
    }

    private Screen detail(MailData mail, int listPage, int requested, Text feedback, boolean received) {
        String full = Objects.toString(mail.getSubject(), "");
        String title = subjectTitle(full);
        var layout = Layout.<Action>builder(panel(literal(title))).theme(Theme.DARK).appearance(Layout.Appearance.PANEL);
        var plain = Choice.<Action>builder(literal(title)).theme(Theme.DARK);
        var lines = new ArrayList<Line>();
        if (!title.equals(full)) wrap(lines, full);
        wrap(lines, Objects.toString(mail.getContent(), ""));
        int textLines = lines.size();
        if (mail.hasItems()) {
            for (var item : mailService.attachmentPreview(mail)) {
                if (item == null || item.getType().isAir()) continue;
                var meta = item.getItemMeta();
                Component name = meta.hasDisplayName() ? meta.displayName() : Component.translatable(item.getType()).fallback(materialName(item.getType()));
                lines.add(new Line(Text.of(messages.key("mail.gui.item"),
                        Arg.text("item", Text.literal(name)), Arg.number("count", item.getAmount())), item.getType(), Text.literal(name), item.getAmount()));
            }
        }
        int total = Math.ceilDiv(lines.size(), 5);
        int page = Math.clamp(requested, 1, total);
        var body = new ArrayList<Node<Action>>();
        var header = new ArrayList<Text>();
        if (feedback != null) header.add(feedback);
        header.add(sent ? Text.of(messages.key("mail.lore.to"), Arg.string("receiver", person(mail)))
                : Text.of(messages.key("mail.lore.from"), Arg.string("sender", person(mail))));
        header.add(time(mail));
        if (mail.hasItems()) header.add(attachmentStatus(mail));
        for (Text text : header) {
            if (sent) body.add(Node.text(panel(text)));
            plain.addBody(text);
        }
        for (Line line : lines.subList((page - 1) * 5, Math.min(page * 5, lines.size()))) {
            plain.addBody(line.text());
            if (sent) body.add(line.item() == null ? Node.text(panel(line.text())) :
                    Node.hover(panel(line.text()), line.text(), Node.row(2, Node.icon(UiIcon.item(line.item()), 8),
                            Node.fill(Node.<Action>text(panel(line.text())).overflow(Node.Overflow.ELLIPSIS)))));
        }
        String id = mail.getId();
        var buttons = new ArrayList<Node<Action>>();
        Text back = Text.of(messages.key("mail.gui.back"));
        if (sent) buttons.add(Node.fill(Controls.<Action>button(panel(back), new Browse(listPage)).key("back-" + id)));
        if (!sent && mail.hasItems() && !mail.isClaimed()) {
            Text claim = Text.of(messages.key("mail.gui.claim"));
            plain.option(new Claim(id), claim);
        }
        plain.option(new Browse(listPage), back);
        navigation(plain, page, total, n -> new Turn(id, n));
        if (!sent) {
            // Keep the native dialog's five-line pagination independent of panel font metrics.
            var paragraphs = new ArrayList<String>();
            if (!title.equals(full)) paragraphs.add(full);
            Objects.toString(mail.getContent(), "").lines().forEach(paragraphs::add);
            var copy = paragraphs.stream().map(value -> panel(Text.of(messages.key("mail.detail.content"),
                    Arg.string("content", value)))).toList();
            var attachments = lines.subList(textLines, lines.size());
            UiComponent<Action> letter = scope -> {
                var sheets = LetterSheets.paginate(scope, copy.stream().map(scope::plain).toList(), mail.hasItems() ? 6 : 8);
                return letter(mail, listPage, requested, attachments, sheets, feedback, back, received);
            };
            return new Screen(listPage, stationery(layout).root(letter).fallback(plain.build()).build());
        }
        if (total > 1) body.add(Controls.pages(page, total, n -> new Turn(id, n)));
        return new Screen(listPage, layout.root(Node.column(1, body)).footer(Node.row(4, buttons))
                .fallback(plain.build()).build());
    }

    private Node<Action> letter(MailData mail, int listPage, int requested, List<Line> lines,
                                List<List<String>> content, Text feedback, Text back, boolean success) {
        int items = lines.size();
        boolean shortNote = content.size() == 1 && content.getFirst().size() <= 3 && mail.hasItems();
        int sheets = shortNote ? 0 : content.size();
        int total = Math.max(1, sheets + Math.ceilDiv(items, 3));
        int page = Math.clamp(requested, 1, total);
        boolean gifts = page > sheets;
        boolean action = mail.hasItems();
        // Use all 18 client rows so short letters do not gain a centered blank row above the header.
        var c = Canvas.<Action>builder(288, 162);
        String id = mail.getId();
        Text subject = literal(mail.getSubject());
        ART.header(c, panel(subject), subject, false, !gifts || Objects.toString(mail.getSubject(), "").length() > 10);
        c.at(207, 9, ART.label(Text.plain(formatTime(mail.getSentTime())), 78, SMALL, MUTED, false, END));
        int paper = gifts ? 56 : action ? 82 : feedback != null ? 95 : 104;
        c.at(0, 30, ART.tile(288, paper, 0xd6b692, 2));
        c.at(0, 30, ART.tile(288, paper - 2, 0xffefd1, 2));
        UiIcon icon = UiIcon.item(Material.PAPER);
        if (mail.getSenderUuid() != null) {
            try {
                icon = UiIcon.head(java.util.UUID.fromString(mail.getSenderUuid()));
            } catch (IllegalArgumentException ignored) {
                // Legacy system letters use a non-UUID sender.
            }
        }
        c.at(10, 36, Node.icon(icon, 8));
        c.at(23, 36, ART.label(msg(messages.key("mail.lore.from"), Arg.string("sender", person(mail))), 220, BODY, 0x744432, true, START));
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
                c.at(97 * (i - first), 90, slot(lines.get(i), mail.isClaimed()));
            }
            if (!shortNote) c.at(10, 54, ART.label(panel(attachmentStatus(mail)), 267, BODY, 0x392c36, false, START));
        }
        if (feedback != null) {
            if (success) {
                for (int i = 0; i < 5; i++) ART.rect(c, 9 - i, 119 + i, 2, 1, GREEN);
                ART.rect(c, 4, 121, 1, 2, GREEN);
            }
            int width = total > 1 && action ? 180 : 268;
            c.at(16, action ? 117 : 126, Node.hover(panel(feedback), feedback, Node.box(Style.builder().width(width)
                    .fontSize(SMALL).maxLines(1).textColor(success ? GREEN : GOLD).build(), Node.<Action>text(panel(feedback)).overflow(Node.Overflow.ELLIPSIS))));
        } else if (action) {
            c.at(4, 117, ART.label(msg(messages.key("mail.panel.items"), Arg.number("count", items)), 180, SMALL, MUTED, false, START));
        }
        int y = gifts ? 135 : 144;
        c.at(0, y - 5, ART.button(105, panel(back), new Browse(listPage), "back-" + id, false));
        if (action) {
            boolean claimed = mail.isClaimed();
            c.at(110, y - 5, ART.button(178, claimed ? msg(messages.key("mail.panel.claimed")) : msg(messages.key("mail.gui.claim")),
                    claimed ? null : new Claim(id), "claim-" + id, !claimed));
        }
        pages(c, action ? 117 : y, page, total, n -> new Turn(id, n));
        return c.build();
    }

    private Node<Action> slot(Line line, boolean claimed) {
        var c = Canvas.<Action>builder(94, 22);
        c.at(0, 0, ART.tile(94, 22, Harbor.CARD, 1));
        c.at(6, 3, Node.icon(UiIcon.item(line.item()), 16));
        c.at(27, 9, ART.label(panel(line.name()), 42, BODY, WHITE, false, START));
        c.at(69, 9, ART.label(Text.plain("×" + line.amount()), 21, BODY, claimed ? MUTED : GOLD, true, END));
        return Node.hover(panel(line.text()), line.text(), c.build());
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
            return list(mails, page, Text.of(messages.key("mail.claim.inventory_full"), Arg.number("slots", requiredSlots)));
        }
        MailService.ClaimResult result = mailService.claimAttachment(mail, player);
        return switch (result.getStatus()) {
            case CLAIMED -> {
                Text success = Text.of(messages.key("mail.claim.success"), Arg.number("count", result.getItems().length));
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
