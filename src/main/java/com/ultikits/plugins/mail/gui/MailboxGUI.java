package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Choice;
import com.ultikits.ultitools.ui.ChoiceOption;
import com.ultikits.ultitools.ui.Notice;
import com.ultikits.ultitools.ui.UiService;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** One dialog flow per invocation. Only IDs cross a player interaction. */
public class MailboxGUI {
    static final int SLOTS_PER_PAGE = 8;
    private sealed interface Selection permits Letter, Navigation {}
    private record Letter(String id) implements Selection {}
    private enum Navigation implements Selection { PREVIOUS, NEXT }
    private enum Action { CLAIM, BACK }

    private final UiService ui;
    private final Scheduler scheduler;
    private final Player player;
    final Messages messages;
    private final boolean sent;
    private final MailService mailService;
    private int page;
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

    private List<MailData> visible() {
        return sent ? mailService.getSentMails(player.getUniqueId()) : mailService.getInbox(player.getUniqueId());
    }

    public void open() {
        openList(null);
    }

    private void openList(Text feedback) {
        if (feedback != null) messages.send(player, feedback);
        List<MailData> mails = visible();
        Arg name = Arg.string("player", player.getName());
        Text title = sent ? Text.of(messages.key("mail.gui.sent.title"), name)
                : Text.of(messages.key("mail.gui.inbox.title"), name);
        if (mails.isEmpty()) {
            var notice = Notice.builder(title);
            if (feedback != null) notice.addBody(feedback);
            ui.show(player, notice.addBody(Text.of(messages.key("mail.gui.empty"))).build());
            return;
        }
        page = Math.clamp(page, 0, (mails.size() - 1) / SLOTS_PER_PAGE);
        int start = page * SLOTS_PER_PAGE;
        int end = Math.min(start + SLOTS_PER_PAGE, mails.size());
        var list = Choice.<Selection>builder(title);
        if (feedback != null) list.addBody(feedback);
        for (MailData mail : mails.subList(start, end)) {
            Text subject = Text.of(messages.key("mail.gui.mail.name"),
                    Arg.text("status", status(mail)), Arg.string("subject", shorten(mail.getSubject(), 16)));
            Text label = Text.of(messages.key("mail.gui.entry"), Arg.text("name", subject),
                    Arg.string("person", person(mail)), Arg.text("items", mail.hasItems() && !mail.isClaimed()
                            ? Text.of(messages.key("mail.gui.pending")) : Text.plain("")));
            Text tip = Text.of(messages.key("mail.gui.tooltip"), Arg.text("time", time(mail)),
                    Arg.text("body", Text.of(messages.key("mail.lore.preview"),
                            Arg.string("preview", shorten(mail.getContent(), 30)))));
            list.option(new ChoiceOption<>(new Letter(mail.getId()), label, tip));
        }
        if (page > 0) list.option(Navigation.PREVIOUS, Text.of(messages.key("mail.gui.previous_page")));
        if (end < mails.size()) list.option(Navigation.NEXT, Text.of(messages.key("mail.gui.next_page")));
        show(list.build(), selection -> {
            if (selection instanceof Letter(String id)) {
                withMail(id, this::handleMailClick);
            } else {
                page += selection == Navigation.NEXT ? 1 : -1;
                open();
            }
        });
    }

    private <T> void show(Choice<T> choice, Consumer<T> action) {
        ui.show(player, choice).result().thenAcceptAsync(result -> {
            // Death can happen after selection, before this entity task. A dead player
            // is still online but items added now can be discarded on respawn.
            if (!result.isCompleted() || !player.isOnline() || player.isDead()) return;
            if (!player.hasPermission("ultimail.use")) {
                messages.send(player, messages.key("mail.recall.no_permission"));
                return;
            }
            action.accept(result.value());
        }, scheduler.entity(player)).exceptionally(error -> {
            if (!(error.getCause() instanceof java.util.concurrent.RejectedExecutionException)) {
                org.bukkit.Bukkit.getLogger().log(java.util.logging.Level.WARNING, "UltiMail dialog", error);
            }
            return null;
        });
    }

    private void withMail(String id, Consumer<MailData> action) {
        for (MailData current : visible()) {
            if (id != null && id.equals(current.getId())) {
                action.accept(current);
                return;
            }
        }
        openList(Text.of(messages.key("mail.gui.gone")));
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

    void handleMailClick(MailData mail) {
        showDetail(mail, null);
        // Show the body first so a deferred command can replace it with its own screen.
        if (sent) return;
        if (!mail.isRead()) mailService.markAsRead(mail);
        if (mail.hasCommands() && !mail.isCommandsExecuted()) {
            mailService.executeMailCommandsDeferred(player, mail);
        }
    }

    private void showDetail(MailData mail, Text feedback) {
        String subject = Objects.toString(mail.getSubject(), "");
        String title = subjectTitle(subject);
        var detail = Choice.<Action>builder(Text.of(messages.key("mail.gui.subject"), Arg.string("subject", title)));
        if (feedback != null) detail.addBody(feedback);
        if (!title.equals(subject) || subject.codePointCount(0, subject.length()) > 16) {
            detail.addBody(Text.of(messages.key("mail.detail.subject"), Arg.string("subject", subject)));
        }
        detail.addBody(sent ? Text.of(messages.key("mail.lore.to"), Arg.string("receiver", person(mail)))
                : Text.of(messages.key("mail.lore.from"), Arg.string("sender", person(mail))));
        detail.addBody(time(mail));
        detail.addBody(Text.of(messages.key("mail.detail.content"),
                Arg.string("content", Objects.toString(mail.getContent(), ""))));
        if (mail.hasItems()) {
            detail.addBody(attachmentStatus(mail));
            for (var item : mailService.attachmentPreview(mail)) {
                if (item != null) {
                    var meta = item.getItemMeta();
                    Component name = meta.hasDisplayName() ? meta.displayName() : Component.translatable(item.getType());
                    detail.addBody(Text.of(messages.key("mail.gui.item"),
                            Arg.text("item", Text.literal(name)), Arg.number("count", item.getAmount())));
                }
            }
            if (!sent && !mail.isClaimed()) {
                detail.option(Action.CLAIM, Text.of(messages.key("mail.gui.claim")));
            }
        }
        detail.option(Action.BACK, Text.of(messages.key("mail.gui.back")));
        String id = mail.getId();
        show(detail.build(), action -> withMail(id, current -> {
            if (!sent && action == Action.CLAIM) claim(current);
            else open();
        }));
    }

    private Text attachmentStatus(MailData mail) {
        if (sent) return mail.isClaimed() ? Text.of(messages.key("mail.sent.status.claimed"))
                : Text.of(messages.key("mail.sent.status.has_items"));
        return mail.isClaimed() ? Text.of(messages.key("mail.inbox.status.claimed"))
                : Text.of(messages.key("mail.inbox.status.has_items"));
    }

    private void claim(MailData mail) {
        if (mail.isClaimed()) {
            openList(Text.of(messages.key("mail.claim.already_claimed")));
            return;
        }
        if (!mail.hasItems()) {
            open();
            return;
        }
        int requiredSlots = mailService.getItemCount(mail);
        if (countEmptySlots(player) < requiredSlots) {
            openList(Text.of(messages.key("mail.claim.inventory_full"), Arg.number("slots", requiredSlots)));
            return;
        }
        MailService.ClaimResult result = mailService.claimAttachment(mail, player);
        switch (result.getStatus()) {
            case CLAIMED -> {
                Text success = Text.of(messages.key("mail.claim.success"), Arg.number("count", result.getItems().length));
                messages.send(player, success);
                // recordOnce updated the claim flag. Redraw without repeating read actions.
                showDetail(mail, success);
            }
            case NOT_RECORDED -> openList(Text.of(messages.key("mail.claim.not_recorded")));
            case NOTHING_TO_CLAIM -> open();
        }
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
