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
            return detail(mail, page, action instanceof Turn turn ? turn.page() : 1, feedback);
        }
        return list(mails, page, Text.of(messages.key("mail.gui.gone")));
    }

    private Screen list(List<MailData> mails, int requested, Text feedback) {
        if (feedback != null) messages.send(player, feedback);
        Arg name = Arg.string("player", player.getName());
        Text title = sent ? Text.of(messages.key("mail.gui.sent.title"), name)
                : Text.of(messages.key("mail.gui.inbox.title"), name);
        var layout = Layout.<Action>builder(panel(title)).theme(Theme.DARK).appearance(Layout.Appearance.PANEL);
        var nodes = new ArrayList<Node<Action>>();
        if (feedback != null) nodes.add(Node.text(panel(feedback)));
        if (mails.isEmpty()) {
            Text empty = Text.of(messages.key("mail.gui.empty"));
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
            var card = Node.<Action>row(2, Node.icon(UiIcon.item(pending ? Material.BUNDLE : Material.PAPER), 16),
                    Node.fill(Node.column(1, Node.<Action>text(panel(literal(mail.getSubject()))).overflow(Node.Overflow.ELLIPSIS),
                            Node.<Action>text(panel(literal(person(mail)))).size(FontSize.SMALL).overflow(Node.Overflow.ELLIPSIS))),
                    Badge.of(panel(status), mail.isRead() ? Tone.DEFAULT : Tone.INFO));
            cards.add(Node.target(panel(label), read, Node.box(CARD, card)).key("read-" + mail.getId()).hint(tip));
        }
        nodes.add(Node.grid(2, 3, cards));
        navigation(plain, page, total, Browse::new);
        if (total > 1) layout.footer(Controls.pages(page, total, Browse::new));
        return new Screen(page, layout.root(Node.column(2, nodes)).fallback(plain.build()).build());
    }

    private void navigation(Choice.Builder<Action> plain, int page, int total,
                            IntFunction<Action> change) {
        if (page > 1) plain.option(change.apply(page - 1), Text.of(messages.key("mail.gui.previous_page")));
        if (page < total) plain.option(change.apply(page + 1), Text.of(messages.key("mail.gui.next_page")));
    }

    private static final Style CARD = Style.builder().fill(Theme.DARK.surface()).border(Theme.DARK.border())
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

    private record Line(Text text, Material item) {}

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

    private Screen detail(MailData mail, int listPage, int requested, Text feedback) {
        String full = Objects.toString(mail.getSubject(), "");
        String title = subjectTitle(full);
        var layout = Layout.<Action>builder(panel(literal(title))).theme(Theme.DARK).appearance(Layout.Appearance.PANEL);
        var plain = Choice.<Action>builder(literal(title)).theme(Theme.DARK);
        var lines = new ArrayList<Line>();
        if (!title.equals(full)) wrap(lines, full);
        wrap(lines, Objects.toString(mail.getContent(), ""));
        if (mail.hasItems()) {
            for (var item : mailService.attachmentPreview(mail)) {
                if (item == null || item.getType().isAir()) continue;
                var meta = item.getItemMeta();
                Component name = meta.hasDisplayName() ? meta.displayName() : Component.translatable(item.getType()).fallback(materialName(item.getType()));
                lines.add(new Line(Text.of(messages.key("mail.gui.item"),
                        Arg.text("item", Text.literal(name)), Arg.number("count", item.getAmount())), item.getType()));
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
            body.add(Node.text(panel(text)));
            plain.addBody(text);
        }
        for (Line line : lines.subList((page - 1) * 5, Math.min(page * 5, lines.size()))) {
            plain.addBody(line.text());
            body.add(line.item() == null ? Node.text(panel(line.text())) :
                    Node.hover(panel(line.text()), line.text(), Node.row(2, Node.icon(UiIcon.item(line.item()), 8),
                            Node.fill(Node.<Action>text(panel(line.text())).overflow(Node.Overflow.ELLIPSIS)))));
        }
        String id = mail.getId();
        var buttons = new ArrayList<Node<Action>>();
        Text back = Text.of(messages.key("mail.gui.back"));
        buttons.add(Node.fill(Controls.<Action>button(panel(back), new Browse(listPage)).key("back-" + id)));
        if (!sent && mail.hasItems() && !mail.isClaimed()) {
            Text claim = Text.of(messages.key("mail.gui.claim"));
            buttons.add(Node.fill(Controls.<Action>button(panel(claim), new Claim(id), Tone.SUCCESS).key("claim-" + id)));
            plain.option(new Claim(id), claim);
        }
        plain.option(new Browse(listPage), back);
        navigation(plain, page, total, n -> new Turn(id, n));
        if (total > 1) body.add(Controls.pages(page, total, n -> new Turn(id, n)));
        return new Screen(listPage, layout.root(Node.column(1, body)).footer(Node.row(4, buttons))
                .fallback(plain.build()).build());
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
                yield detail(mail, page, 1, success);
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
