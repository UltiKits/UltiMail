package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.abstracts.gui.declarative.core.BuildContext;
import com.ultikits.ultitools.abstracts.gui.declarative.core.Widget;
import com.ultikits.ultitools.abstracts.gui.declarative.engine.DeclarativeGui;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.Container;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.ItemDisplay;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Paginated inbox screen.
 * <p>
 * Features:
 * - Paginated mail list (5 rows of 9, navigation on the bottom row)
 * - Different icons for read/unread mails
 * - Click to read mail and claim items
 * - Shows mail info in lore
 * <p>
 * As of 7.x this is a {@link DeclarativeGui}: the page number is module state, clicks arrive as
 * grid actions on the viewer's context, and the framework owns the chest window and its default
 * click behaviour (accepted for all migrated modules on 2026-12-04).
 *
 * @author wisdomme
 * @version 2.0.0
 */
public class MailboxGUI extends DeclarativeGui {

    /** Mail slots: the five rows above the navigation row. */
    static final int SLOTS_PER_PAGE = 45;

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final MailService mailService;
    private final Messages messages;
    private int page;

    public MailboxGUI(UiService ui, Scheduler scheduler, Messages messages,
                      Player player, MailService mailService) {
        super(ui, scheduler, player, "mailbox",
                Text.of(messages.key("mail.gui.inbox.title"), Arg.string("player", player.getName())), 6);
        this.mailService = mailService;
        this.messages = messages;
    }

    @Override
    public Widget build(BuildContext context) {
        List<MailData> mails = mailService.getInbox(viewer().getUniqueId());
        int pages = Math.max(1, (int) Math.ceil((double) mails.size() / SLOTS_PER_PAGE));
        page = Math.clamp(page, 0, pages - 1);
        int start = page * SLOTS_PER_PAGE;
        int end = Math.min(start + SLOTS_PER_PAGE, mails.size());

        var root = Container.builder();
        if (mails.isEmpty()) {
            root.child(ItemDisplay.builder(ItemSpec.builder(Material.BOOK)
                    .name(Text.of(messages.key("mail.gui.empty"))).build()).slot(22).build());
        }
        for (int index = start; index < end; index++) {
            MailData mail = mails.get(index);
            root.child(ItemDisplay.builder(mailIcon(mail)).slot(index - start)
                    .onClick(click -> handleMailClick(mail)).build());
        }
        addNavigation(root, pages);
        return root.build();
    }

    /** Creates the icon for one mail: status-tinted book, name and lore in the viewer's language. */
    ItemSpec mailIcon(MailData mail) {
        Material material = mail.isRead() ? Material.BOOK : Material.WRITABLE_BOOK;
        Text status = Text.of(messages.key(mail.isRead() ? "mail.lore.read" : "mail.lore.unread"));
        List<Text> lore = new ArrayList<>();
        lore.add(Text.of(messages.key("mail.lore.from"), Arg.string("sender", mail.getSenderName())));
        lore.add(Text.of(messages.key("mail.lore.time"), Arg.string("time", formatTime(mail.getSentTime()))));
        lore.add(Text.plain(""));
        lore.add(Text.of(messages.key("mail.lore.content")));
        lore.add(Text.of(messages.key("mail.lore.preview"), Arg.string("preview", preview(mail.getContent()))));
        lore.add(Text.plain(""));
        if (mail.hasItems()) {
            if (mail.isClaimed()) {
                lore.add(Text.of(messages.key("mail.inbox.status.claimed")));
            } else {
                lore.add(Text.of(messages.key("mail.inbox.status.has_items")));
                lore.add(Text.of(messages.key("mail.lore.click_to_claim")));
            }
        }
        if (!mail.isRead()) {
            lore.add(Text.of(messages.key("mail.lore.click_to_read")));
        }
        return ItemSpec.builder(material)
                .name(Text.of(messages.key("mail.gui.mail.name"),
                        Arg.text("status", status), Arg.string("subject", mail.getSubject())))
                .lore(lore)
                .build();
    }

    /**
     * Handles click on a mail item: marks it read, runs attached commands deferred to a later
     * tick, tries to claim items, and repaints the page.
     */
    void handleMailClick(MailData mail) {
        Player player = viewer();
        messages.send(player, messages.key("mail.detail.content"),
                Arg.string("content", java.util.Objects.toString(mail.getContent(), "")));

        // Mark as read
        if (!mail.isRead()) {
            mailService.markAsRead(mail);
        }

        // Execute commands if any (only once). Decided by the executed flag rather than by the first,
        // unread click: when the executed marker could not be written, no command ran and the reader
        // was told to read the mail again - which has to retry here too (UltiKits/UltiMail#31).
        // This runs from a grid action, so attached commands are dispatched on a later tick: a
        // command body runs at the moment it is dispatched (UltiTools-Reborn#541), and an attached
        // command that opens or closes an inventory must not do that inside the click (UltiKits/UltiMail#43).
        // A reader who logs off before that tick gets nothing run and the marker cleared (UltiKits/UltiMail#76).
        if (mail.hasCommands() && !mail.isCommandsExecuted()) {
            mailService.executeMailCommandsDeferred(player, mail);
        }

        // Try to claim items if has unclaimed items
        if (mail.hasItems() && !mail.isClaimed()) {
            // Check inventory space
            int requiredSlots = mailService.getItemCount(mail);
            int emptySlots = countEmptySlots(player);

            if (emptySlots < requiredSlots) {
                messages.send(player, messages.key("mail.claim.inventory_full"),
                    Arg.number("slots", requiredSlots));
            } else {
                MailService.ClaimResult result = mailService.claimAttachment(mail, player);
                if (result.getStatus() == MailService.ClaimResult.Status.CLAIMED) {
                    messages.send(player, messages.key("mail.claim.success"),
                        Arg.number("count", result.getItems().length));
                } else if (result.getStatus() == MailService.ClaimResult.Status.NOT_RECORDED) {
                    // Nothing was handed over; the mail stays claimable (UltiKits/UltiMail#31).
                    messages.send(player, messages.key("mail.claim.not_recorded"));
                }
            }
        }

        // Repaint: the declarative engine sends a fresh snapshot on the next frame.
        setState(() -> { });
    }

    private void addNavigation(Container.Builder root, int pages) {
        var glass = ItemSpec.builder(Material.BLACK_STAINED_GLASS_PANE).name(Text.plain(" ")).build();
        for (int slot = SLOTS_PER_PAGE; slot < 54; slot++) {
            if (slot != 45 && slot != 49 && slot != 53) {
                root.child(ItemDisplay.builder(glass).slot(slot).build());
            }
        }
        if (page > 0) {
            root.child(ItemDisplay.builder(ItemSpec.builder(Material.ARROW)
                    .name(Text.of(messages.key("mail.gui.previous_page"))).build()).slot(45)
                    .onClick(click -> setState(() -> page--)).build());
        }
        root.child(ItemDisplay.builder(ItemSpec.builder(Material.BARRIER)
                .name(Text.of(messages.key("mail.gui.close"))).build()).slot(49)
                .onClick(click -> click.session().close()).build());
        if (page < pages - 1) {
            root.child(ItemDisplay.builder(ItemSpec.builder(Material.ARROW)
                    .name(Text.of(messages.key("mail.gui.next_page"))).build()).slot(53)
                    .onClick(click -> setState(() -> page++)).build());
        }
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

    static String preview(String content) {
        if (content == null) {
            return "";
        }
        return content.length() > 30 ? content.substring(0, 30) + "..." : content;
    }

    public static String formatTime(long epochMillis) {
        return TIME_FORMAT.format(Instant.ofEpochMilli(epochMillis));
    }
}
