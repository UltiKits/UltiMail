package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.util.ItemReturns;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Ack;
import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.Form;
import com.ultikits.ultitools.ui.FormResponse;
import com.ultikits.ultitools.ui.Layout;
import com.ultikits.ultitools.ui.TextInput;
import com.ultikits.ultitools.ui.UiPage;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;
import com.ultikits.ultitools.ui.UiSession;
import com.ultikits.ultitools.ui.layout.BuildScope;
import com.ultikits.ultitools.ui.layout.Canvas;
import com.ultikits.ultitools.ui.layout.FontSize;
import com.ultikits.ultitools.ui.layout.FormPage;
import com.ultikits.ultitools.ui.layout.FormPart;
import com.ultikits.ultitools.ui.layout.LayoutPart;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.Theme;
import com.ultikits.ultitools.ui.layout.UiComponent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static com.ultikits.plugins.mail.gui.Harbor.*;
import static com.ultikits.ultitools.ui.layout.FontSize.*;
import static com.ultikits.ultitools.ui.layout.Node.Alignment.*;

/**
 * The two pages that write one mail: first the receiver, the subject and the attachments, then the message. Both
 * together do not fit a small screen. Every method runs on the server thread.
 * <p>
 * The page owns the attached items from the moment they leave the sender until the mail has taken them or they
 * are given back. While the attachment selector is open, they are the selector's. {@link #finish} is the only
 * return from here and runs once, whatever ended the page. The framework reports a quit only after the server
 * has saved the player, so {@link #settleOnQuit} runs inside the quit event.
 */
public final class ComposePage {
    private static final Harbor<Action> ART = new Harbor<>();
    private static final ItemStack[] NOTHING = {};
    private static final Map<UUID, ComposePage> OPEN = new ConcurrentHashMap<>();
    /** The framework closes a page whose action takes ten seconds. */
    private static final int LOOKUP_SECONDS = 8;

    /** What the sender has typed. */
    public record Draft(String receiver, String subject, String content, Correspondent answered) {
        public Draft(String receiver, String subject, String content) {
            this(receiver, subject, content, null);
        }

        public static final Draft BLANK = new Draft("", "", "");

        boolean addressed() { return !receiver.isBlank() && !subject.isBlank(); }
    }

    /** The player a reply goes to, as long as the receiver is not changed. Another player may have the name by now. */
    record Correspondent(UUID id, String name) {}

    /** @param message whether this is the second page */
    private record State(Draft draft, boolean message, Text feedback) {}
    private sealed interface Action { Draft draft(); }
    private record Next(Draft draft) implements Action {}
    private record Back(Draft draft) implements Action {}
    private record Send(Draft draft) implements Action {}
    private record Attach(Draft draft) implements Action {}

    private final UiService ui;
    private final Scheduler scheduler;
    private final Messages messages;
    private final Player player;
    private final MailService mailService;
    private final boolean fromInbox;

    private ItemStack[] held = NOTHING;
    private boolean over;
    private UiSession<Ack> session;
    private Runnable next;

    public ComposePage(UiService ui, Scheduler scheduler, Messages messages, Player player, MailService mailService) {
        this(ui, scheduler, messages, player, mailService, false);
    }

    ComposePage(UiService ui, Scheduler scheduler, Messages messages, Player player, MailService mailService,
                boolean fromInbox) {
        this.ui = ui;
        this.scheduler = scheduler;
        this.messages = messages;
        this.player = player;
        this.mailService = mailService;
        this.fromInbox = fromInbox;
    }

    /** Ends the sender's open page, if any, and gives its items back. */
    public static void cancel(Player player) {
        ComposePage page = OPEN.get(player.getUniqueId());
        if (page == null) return;
        page.finish(true);
        if (page.session != null) page.session.close();
    }

    /** Gives the items back while the quitting player can still be saved with them. */
    public static void settleOnQuit(UUID player) {
        ComposePage page = OPEN.get(player);
        if (page != null) page.finish(false);
    }

    /** Ends the pages that no session covers, such as one waiting for the tick after the selector closed. */
    public static void settleAll() {
        List.copyOf(OPEN.values()).forEach(page -> page.finish(true));
    }

    /**
     * Opens the second page if the receiver and the subject are known.
     *
     * @param items the items attached already, which this page takes over
     */
    public void open(Draft draft, ItemStack... items) {
        begin(items);
        if (allowed()) show(new State(draft, draft.addressed(), null));
        else finish(false);
    }

    /** Starts with the attachment selector. */
    public void openSelector(Draft draft) {
        begin(NOTHING);
        if (allowed()) select(draft, draft.addressed());
        else finish(false);
    }

    private void begin(ItemStack[] items) {
        cancel(player);
        held = items;
        OPEN.put(player.getUniqueId(), this);
    }

    private boolean allowed() {
        if (!player.isOnline() || player.isDead()) return false;
        if (player.hasPermission("ultimail.send")) return true;
        messages.send(player, messages.key("mail.recall.no_permission"));
        return false;
    }

    private void show(State state) {
        UiSession<Ack> shown = UiPage.of(state).<Action>view(this::draw).onAsync(this::act)
                .labels(UiPage.Labels.DEFAULT.withCancel(Text.of(messages.key("mail.gui.leave")))).show(ui, player);
        session = shown;
        shown.result().thenAccept(result -> {
            if (session != shown) return;
            Runnable step = next;
            next = null;
            if (step != null && result instanceof UiResult.Completed<Ack>) step.run();
            else finish(true);
        });
    }

    private void finish(boolean tell) {
        if (over) return;
        over = true;
        OPEN.remove(player.getUniqueId(), this);
        ItemStack[] items = held;
        held = NOTHING;
        // Into the hand they came from, where /sendmail --chat ... attach takes them.
        items = ItemReturns.toMainHand(player, items);
        if (items.length > 0) mailService.giveBack(player, items);
        if (tell) messages.send(player, messages.key("mail.send.cancelled"));
    }

    private CompletionStage<Optional<State>> act(State state, Action action) {
        Draft draft = action.draft();
        if (over || !allowed()) return CompletableFuture.completedFuture(UiPage.end());
        if (action instanceof Attach) {
            next = () -> select(draft, false);
            return CompletableFuture.completedFuture(UiPage.end());
        }
        if (action instanceof Back) return CompletableFuture.completedFuture(UiPage.next(new State(draft, false, null)));
        String receiver = draft.receiver().strip();
        int limit = mailService.getConfig().getMaxSubjectLength();
        Text wrong = receiver.isEmpty() ? Text.of(messages.key("mail.compose.no_receiver"))
                : draft.subject().isBlank() ? Text.of(messages.key("mail.compose.no_subject"))
                : draft.subject().strip().length() > limit
                ? Text.of(messages.key("mail.send.subject_too_long"), Arg.number("max", limit)) : null;
        if (wrong != null) return CompletableFuture.completedFuture(UiPage.next(new State(draft, false, wrong)));
        if (action instanceof Send && draft.content().isBlank()) {
            return CompletableFuture.completedFuture(UiPage.next(
                    new State(draft, true, Text.of(messages.key("mail.compose.no_content")))));
        }

        var answer = new CompletableFuture<Object>();
        var answered = draft.answered();
        if (answered != null && answered.name().equals(receiver)) answer.complete(answered.id());
        else mailService.resolveReceiver(player, receiver, answer::complete, answer::complete);
        return answer.orTimeout(LOOKUP_SECONDS, TimeUnit.SECONDS).handleAsync((found, late) -> {
            // The sender may have left the page, changed or died while the name was looked up.
            if (over || !allowed()) return UiPage.end();
            if (found instanceof UUID id) {
                return action instanceof Send ? deliver(draft, id, receiver) : UiPage.next(new State(draft, true, null));
            }
            // The receiver can be corrected on the first page only.
            return UiPage.next(new State(draft, false, found instanceof Text refusal ? refusal
                    : Text.of(messages.key("mail.send.lookup_failed"), Arg.string("player", receiver))));
        }, scheduler.entity(player));
    }

    private Optional<State> deliver(Draft draft, UUID receiver, String name) {
        // The permission for several stacks may be gone since they were attached.
        if (held.length > allowance()) {
            return UiPage.next(new State(draft, true,
                    Text.of(messages.key("mail.send.items_too_many"), Arg.number("max", allowance()))));
        }
        var refusal = new Text[1];
        boolean sent;
        try {
            sent = mailService.sendMail(player, receiver, name, draft.subject().strip(), draft.content(),
                    held.length == 0 ? null : held, text -> refusal[0] = text);
        } catch (DataAccessException unconfirmed) {
            // The mail may hold the items, or may still get them, so returning them could duplicate them.
            release();
            messages.send(player, refusal[0]);
            return UiPage.end();
        }
        if (!sent) return UiPage.next(new State(draft, true, refusal[0]));
        release();
        Text done = Text.of(messages.key("mail.sent.confirmation"), Arg.string("receiver", name));
        messages.send(player, done);
        if (fromInbox) next = () -> new MailboxGUI(ui, scheduler, messages, player, mailService).open(done);
        return UiPage.end();
    }

    /** The same as for /sendmail ... attach: one stack, or the configured limit with the permission. */
    private int allowance() {
        return player.hasPermission("ultimail.admin.multiattach") ? mailService.getConfig().getMaxItems() : 1;
    }

    /** The mail has the items, so nothing is left to return. */
    private void release() {
        held = NOTHING;
        over = true;
        OPEN.remove(player.getUniqueId(), this);
    }

    /** @param message whether the second page follows */
    private void select(Draft draft, boolean message) {
        if (over) return;
        int limit = allowance();
        List<ItemStack> attached = List.of(held);
        messages.send(player, messages.key("mail.gui.selector.hint"));
        var selector = new AttachmentSelectorPage(ui, scheduler, messages, player, limit, attached, items -> {
            if (over) {
                mailService.giveBack(player, items);
                return;
            }
            held = items;
            reopen(draft, message);
        }, reason -> {
            if (reason == CloseReason.PLAYER) reopen(draft, message);
            else finish(true);
        }, mailService::giveBack);
        held = NOTHING;
        selector.open();
    }

    /** The client drops a dialog that arrives together with the closing of the chest, so this waits for a tick. */
    private void reopen(Draft draft, boolean message) {
        if (over) return;
        try {
            scheduler.entity(player).runLater(Duration.ofMillis(50), () -> {
                if (over) return;
                if (allowed()) show(new State(draft, message, null));
                else finish(true);
            });
        } catch (RejectedExecutionException | IllegalPluginAccessException stopped) {
            finish(true);
        }
    }

    // ------------------------------------------------------------------------------------------------ drawing

    // At 1280x720 and GUI scale 3 a form has 174 pixels: the header in steps of 9, 43 for a line, 79 for the message,
    // 38 for the submit button and 22 for a button below it. The pages take 173 and 166, with and without a refusal.
    private Layout<Action> draw(State state) {
        return state.message() ? message(state) : address(state);
    }

    private Layout<Action> address(State state) {
        Draft draft = state.draft();
        // Room beyond the limits, so that a text that is too long is explained instead of cut.
        var receiver = input("receiver", Text.of(messages.key("mail.compose.receiver")), draft.receiver(), 32, false);
        var subject = input("subject", Text.of(messages.key("mail.compose.subject")), draft.subject(),
                mailService.getConfig().getMaxSubjectLength() + 50, false);
        Text title = Text.of(messages.key("mail.compose.title"));
        var form = Form.builder(panel(title)).theme(Theme.DARK).input(receiver).input(subject)
                .submit(panel(Text.of(messages.key("mail.compose.next")))).build();
        java.util.function.Function<FormResponse, Draft> typed = values ->
                new Draft(values.get(receiver), values.get(subject), draft.content(), draft.answered());
        Text attach = held.length == 0 ? Text.of(messages.key("mail.compose.attach"))
                : Text.of(messages.key("mail.compose.attached"), Arg.number("count", held.length));
        return page(form, values -> new Next(typed.apply(values)), new Header(title, null, null, state.feedback()),
                "attach", attach, new Attach(draft), values -> new Attach(typed.apply(values)));
    }

    private Layout<Action> message(State state) {
        Draft draft = state.draft();
        var content = input("content", Text.of(messages.key("mail.compose.content")), draft.content(),
                mailService.getConfig().getMaxContentLength() + 500, true);
        var form = Form.builder(panel(Text.of(messages.key("mail.compose.title")))).theme(Theme.DARK).input(content)
                .submit(panel(Text.of(messages.key("mail.compose.send")))).build();
        java.util.function.Function<FormResponse, Draft> typed = values ->
                new Draft(draft.receiver(), draft.subject(), values.get(content), draft.answered());
        Text edit = held.length == 0 ? Text.of(messages.key("mail.compose.edit"))
                : Text.of(messages.key("mail.compose.edit_attached"), Arg.number("count", held.length));
        var header = new Header(Text.of(messages.key("mail.compose.to"), Arg.string("receiver", draft.receiver().strip())),
                Text.plain(draft.subject().strip()), Text.of(messages.key("mail.compose.heading"),
                Arg.string("receiver", draft.receiver().strip()), Arg.string("subject", draft.subject().strip())), state.feedback());
        return page(form, values -> new Send(typed.apply(values)), header,
                "edit", edit, new Back(draft), values -> new Back(typed.apply(values)));
    }

    private Layout<Action> page(Form form, java.util.function.Function<FormResponse, Action> submit, Header header,
                                String key, Text label, Action action, java.util.function.Function<FormResponse, Action> typed) {
        return FormPage.<Action>of(form, submit)
                .theme(Theme.DARK).noTitle().header(header, header.height())
                .below(key, ART.formButton(panel(label), action), typed)
                .style(LayoutPart.PLATE, (style, on) -> style.fill(INK).border(0x57647d))
                .style(LayoutPart.LEAVE, (style, on) -> style.fill(CARD).textColor(MUTED).radius(0).border(0x0d1120))
                .render(FormPart.LABEL, name -> ART.label(panel(name.state().field().label()), 194, BODY, WHITE, false, START))
                .style(FormPart.INPUT, (style, on) -> style.width(194).radius(1).fill(0x0e1321).border(0x8899b5).textColor(WHITE))
                .style(FormPart.SUBMIT, (style, on) -> style.fill(ACCENT).textColor(INK).radius(1).bold(true))
                .build();
    }

    private TextInput input(String key, Text label, String initial, int room, boolean multiline) {
        int length = Math.max(room, initial.length());
        var input = TextInput.builder(key, label).maxLength(length);
        // One line more than can be typed: with a reachable line limit the form reserves an empty strip for its error.
        if (multiline) input.maxLines(length + 1);
        return input.initial(initial).build();
    }

    /**
     * @param detail   shown at the right end
     * @param whole    what the title and the detail say in full, or {@code null} if the title is all
     * @param feedback why the last step was refused
     */
    private record Heading(Text title, Text detail, Text whole, Text feedback) {}

    private final class Header implements UiComponent<Action> {
        private final Heading heading;

        Header(Text title, Text detail, Text whole, Text feedback) {
            heading = new Heading(title, detail, whole, feedback);
        }

        /** Three rows of 9 with and without a refusal. */
        int height() {
            return heading.feedback == null ? 26 : 27;
        }

        @Override
        public Node<Action> build(BuildScope scope) {
            var c = Canvas.<Action>builder(288, height());
            Text title = panel(heading.title);
            Text whole = heading.whole == null ? null : playerText(heading.whole);
            if (heading.feedback != null) {
                refused(c, scope, title, whole);
                return c.build();
            }
            ART.header(c, title, whole, false, scope.width(title, TITLE, true) > 105);
            if (heading.detail != null) {
                c.at(216, 9, Node.hover(whole, whole, ART.label(playerText(heading.detail), 68, BODY, GOLD, false, END)));
            }
            return c.build();
        }

        /** The title in one line, without the scenery, and below it a strip with the reason in one line or two. */
        private void refused(Canvas.Builder<Action> c, BuildScope scope, Text title, Text whole) {
            Text reason = panel(heading.feedback);
            String text = plain(reason);
            int end = LetterSheets.fit(scope, text, 0, 276, SMALL);
            boolean two = end < text.length();
            int space = text.lastIndexOf(' ', end);
            if (two && space > 0) end = space + 1;
            int bar = two ? 9 : 12;
            FontSize size = two ? SMALL : BODY;
            c.at(0, 0, ART.titleBar(bar));
            var name = ART.label(title, 134, size, WHITE, true, START);
            c.at(6, two ? 0 : 2, whole == null ? name : Node.hover(title, whole, name));
            if (heading.detail != null) {
                c.at(146, two ? 0 : 2, Node.hover(whole, whole, ART.label(playerText(heading.detail), 136, size, GOLD, false, END)));
            }
            int height = two ? 18 : 14;
            var strip = Canvas.<Action>builder(288, height);
            strip.at(0, 0, ART.strip(288, height, false));
            strip.at(6, two ? 1 : 4, ART.label(Text.plain(text.substring(0, end)), 276, SMALL, DANGER, false, START));
            if (two) strip.at(6, 10, ART.label(Text.plain(text.substring(end)), 276, SMALL, DANGER, false, START));
            c.at(0, 27 - height, Node.hover(reason, reason, strip.build()));
        }

        @Override
        public Node<Action> buildPlain(BuildScope scope) {
            Node<Action> whole = heading.whole == null ? Node.space(0, 0) : Node.text(heading.whole);
            return heading.feedback == null ? whole : Node.column(2, Node.text(heading.feedback), whole);
        }
    }

    private String plain(Text text) {
        return PlainTextComponentSerializer.plainText().serialize(messages.render(text, player));
    }

    private Text panel(Text text) {
        return clean(text, "[&§]");
    }

    /** For what the sender typed, where an ampersand is an ampersand. */
    private Text playerText(Text text) {
        return clean(text, "§");
    }

    private Text clean(Text text, String prefix) {
        return Text.plain(plain(text).replaceAll("(?i)" + prefix + "(?:#[0-9a-f]{6}|[0-9a-fk-orx])", "").replaceAll("\\R", " "));
    }
}
