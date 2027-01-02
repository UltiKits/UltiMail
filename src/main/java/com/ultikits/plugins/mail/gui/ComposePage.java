package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.service.MailService;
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
import com.ultikits.ultitools.ui.layout.ButtonPart;
import com.ultikits.ultitools.ui.layout.Canvas;
import com.ultikits.ultitools.ui.layout.Controls;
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
 * The page that writes one mail. Every method runs on the server thread.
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
    public record Draft(String receiver, String subject, String content) {
        public static final Draft BLANK = new Draft("", "", "");
    }

    private record State(Draft draft, Text feedback) {}
    private sealed interface Action { Draft draft(); }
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

    /** @param items the items attached already, which this page takes over */
    public void open(Draft draft, ItemStack... items) {
        begin(items);
        if (allowed()) show(new State(draft, null));
        else finish(false);
    }

    /** Starts with the attachment selector. */
    public void openSelector(Draft draft) {
        begin(NOTHING);
        if (allowed()) select(draft);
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
        UiSession<Ack> shown = UiPage.of(state).<Action>view(this::draw).onAsync(this::act).show(ui, player);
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
        if (items.length > 0) mailService.giveBack(player, items);
        if (tell) messages.send(player, messages.key("mail.send.cancelled"));
    }

    private CompletionStage<Optional<State>> act(State state, Action action) {
        Draft draft = action.draft();
        if (over || !allowed()) return CompletableFuture.completedFuture(UiPage.end());
        if (action instanceof Attach) {
            next = () -> select(draft);
            return CompletableFuture.completedFuture(UiPage.end());
        }
        String receiver = draft.receiver().strip();
        Text missing = receiver.isEmpty() ? Text.of(messages.key("mail.compose.no_receiver"))
                : draft.subject().isBlank() ? Text.of(messages.key("mail.compose.no_subject"))
                : draft.content().isBlank() ? Text.of(messages.key("mail.compose.no_content")) : null;
        if (missing != null) return CompletableFuture.completedFuture(UiPage.next(new State(draft, missing)));

        var answer = new CompletableFuture<Object>();
        mailService.resolveReceiver(player, receiver, answer::complete, answer::complete);
        return answer.orTimeout(LOOKUP_SECONDS, TimeUnit.SECONDS).handleAsync((found, late) -> {
            // The sender may have left the page, changed or died while the name was looked up.
            if (over || !allowed()) return UiPage.end();
            if (found instanceof UUID id) return deliver(draft, id, receiver);
            return UiPage.next(new State(draft, found instanceof Text refusal ? refusal
                    : Text.of(messages.key("mail.send.lookup_failed"), Arg.string("player", receiver))));
        }, scheduler.entity(player));
    }

    private Optional<State> deliver(Draft draft, UUID receiver, String name) {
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
        if (!sent) return UiPage.next(new State(draft, refusal[0]));
        release();
        Text done = Text.of(messages.key("mail.sent.confirmation"), Arg.string("receiver", name));
        messages.send(player, done);
        if (fromInbox) next = () -> new MailboxGUI(ui, scheduler, messages, player, mailService).open(done);
        return UiPage.end();
    }

    /** The mail has the items, so nothing is left to return. */
    private void release() {
        held = NOTHING;
        over = true;
        OPEN.remove(player.getUniqueId(), this);
    }

    private void select(Draft draft) {
        if (over) return;
        // The same allowance as /sendmail ... attach: one stack, or the configured limit with the permission.
        int limit = player.hasPermission("ultimail.admin.multiattach") ? mailService.getConfig().getMaxItems() : 1;
        List<ItemStack> attached = List.of(held);
        messages.send(player, messages.key("mail.gui.selector.hint"));
        var selector = new AttachmentSelectorPage(ui, scheduler, messages, player, limit, attached, items -> {
            if (over) {
                mailService.giveBack(player, items);
                return;
            }
            held = items;
            reopen(draft);
        }, reason -> {
            if (reason == CloseReason.PLAYER) reopen(draft);
            else finish(true);
        }, mailService::giveBack);
        held = NOTHING;
        selector.open();
    }

    /** The client drops a dialog that arrives together with the closing of the chest, so this waits for a tick. */
    private void reopen(Draft draft) {
        if (over) return;
        try {
            scheduler.entity(player).runLater(Duration.ofMillis(50), () -> {
                if (over) return;
                if (allowed()) show(new State(draft, null));
                else finish(true);
            });
        } catch (RejectedExecutionException | IllegalPluginAccessException stopped) {
            finish(true);
        }
    }

    // ------------------------------------------------------------------------------------------------ drawing

    private Layout<Action> draw(State state) {
        Draft draft = state.draft();
        var config = mailService.getConfig();
        // Room beyond the limits, so that a text that is too long is explained instead of cut.
        var receiver = input("receiver", Text.of(messages.key("mail.compose.receiver")), draft.receiver(), 32, false);
        var subject = input("subject", Text.of(messages.key("mail.compose.subject")), draft.subject(),
                config.getMaxSubjectLength() + 50, false);
        var content = input("content", Text.of(messages.key("mail.compose.content")), draft.content(),
                config.getMaxContentLength() + 500, true);
        Text title = panel(Text.of(messages.key("mail.compose.title")));
        var form = Form.builder(title).theme(Theme.DARK).input(receiver).input(subject).input(content)
                .submit(panel(Text.of(messages.key("mail.compose.send")))).build();
        java.util.function.Function<FormResponse, Draft> typed = values ->
                new Draft(values.get(receiver), values.get(subject), values.get(content));
        Text attach = panel(held.length == 0 ? Text.of(messages.key("mail.compose.attach"))
                : Text.of(messages.key("mail.compose.change")));
        var button = Controls.<Action>button(attach, new Attach(draft)).style(ButtonPart.BODY, (style, on) ->
                style.fill(0x38435c).textColor(WHITE).border(0x57647d).radius(1));
        var header = new Header(title, held.length == 0 ? null
                : Text.of(messages.key("mail.compose.attached"), Arg.number("count", held.length)), state.feedback());
        return FormPage.<Action>of(form, values -> new Send(typed.apply(values)))
                .theme(Theme.DARK).noTitle().header(header, header.height())
                .below("attach", button, values -> new Attach(typed.apply(values)))
                .style(LayoutPart.PLATE, (style, on) -> style.fill(INK).border(0x57647d))
                .style(LayoutPart.LEAVE, (style, on) -> style.fill(CARD).textColor(MUTED).radius(0).border(0x0d1120))
                .render(FormPart.LABEL, label -> ART.label(panel(label.state().field().label()), 194, BODY, WHITE, false, START))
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

    private final class Header implements UiComponent<Action> {
        private final Text title;
        private final Text attached;
        private final Text feedback;
        private final int rows;

        Header(Text title, Text attached, Text feedback) {
            this.title = title;
            this.attached = attached;
            this.feedback = feedback;
            // The form needs the height before the text can be measured, so this takes the widest characters.
            rows = feedback == null ? 0 : Math.min(14,
                    Math.ceilDiv(plain(feedback).codePoints().map(cp -> cp < 0x2E80 ? 6 : 9).sum(), 260));
        }

        int height() {
            return rows == 0 ? 26 : 30 + 9 * rows;
        }

        @Override
        public Node<Action> build(BuildScope scope) {
            var c = Canvas.<Action>builder(288, height());
            ART.header(c, title, null, false, false);
            if (attached != null) c.at(203, 9, ART.label(panel(attached), 79, BODY, GOLD, false, END));
            String text = feedback == null ? "" : plain(panel(feedback));
            for (int row = 0, start = 0; row < rows && start < text.length(); row++) {
                int end = LetterSheets.fit(scope, text, start, 276, SMALL);
                c.at(6, 30 + row * 9, ART.label(Text.plain(text.substring(start, end)), 276, SMALL, DANGER, false, START));
                start = end;
            }
            return c.build();
        }

        @Override
        public Node<Action> buildPlain(BuildScope scope) {
            Node<Action> count = attached == null ? Node.space(0, 0) : Node.text(attached);
            return feedback == null ? count : Node.column(2, Node.text(feedback), count);
        }
    }

    private String plain(Text text) {
        return PlainTextComponentSerializer.plainText().serialize(messages.render(text, player));
    }

    private Text panel(Text text) {
        return Text.plain(plain(text).replaceAll("(?i)[&§](?:#[0-9a-f]{6}|[0-9a-fk-orx])", "").replaceAll("\\R", " "));
    }
}
