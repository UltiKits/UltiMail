package com.ultikits.plugins.mail.commands;

import com.google.common.collect.MapMaker;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.gui.AttachmentSelectorPage;
import com.ultikits.plugins.mail.gui.MailboxGUI;
import com.ultikits.plugins.mail.gui.SentboxGUI;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.abstracts.command.BaseCommandExecutor;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.command.*;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.UiService;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * Mail command executor.
 * <p>
 * Provides commands for inbox, sentbox, reading, claiming, deleting mails,
 * batch operations, and admin broadcast.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@CmdExecutor(
    alias = {"mail", "inbox"},
    description = "mail.command.description"
)
public class MailCommand extends BaseCommandExecutor {

    @Autowired
    private Messages messages;

    @Autowired
    private UiService ui;

    @Autowired
    private Scheduler scheduler;

    private final MailService mailService;

    // Weak identity keys keep numbers local to the player session, even across a quick rejoin.
    private final Map<Player, List<String>> listedIds = new MapMaker().weakKeys().makeMap();

    public MailCommand(MailService mailService) {
        this.mailService = mailService;
    }

    @Autowired
    private RecallCommand recallCommand;

    @CmdMapping(format = "recall <message...>", permission = "ultimail.recall")
    public void recall(@CmdSender CommandSender sender, @CmdParam("message") String[] words) {
        if (words != null && words.length == 1 && "help".equalsIgnoreCase(words[0])) {
            recallCommand.showRecallHelp(sender, "/mail recall");
            return;
        }
        recallCommand.sendRecallWithMessage(sender, words);
    }

    // ==================== GUI Commands ====================

    /**
     * Open inbox GUI.
     */
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "read", permission = "ultimail.use")
    public void openInboxGUI(@CmdSender Player player) {
        new MailboxGUI(ui, scheduler, messages, player, mailService).open();
    }

    /**
     * Open sentbox GUI.
     */
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "sentgui", permission = "ultimail.use")
    public void openSentboxGUI(@CmdSender Player player) {
        new SentboxGUI(ui, scheduler, messages, player, mailService).open();
    }

    // ==================== Text Commands ====================

    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "inbox", permission = "ultimail.use")
    public void inbox(@CmdSender Player player) {
        List<MailData> mails = mailService.getInbox(player.getUniqueId());

        listedIds.put(player, mails.stream().map(MailData::getId).toList());
        if (mails.isEmpty()) {
            messages.send(player, messages.key("mail.inbox.empty"));
            return;
        }

        messages.send(player, messages.key("mail.inbox.header"), Arg.number("count", mails.size()));
        int index = 1;
        for (MailData mail : mails) {
            messages.send(player, messages.key("mail.inbox.entry"),
                Arg.string("index", Integer.toString(index++)),
                Arg.text("status", Text.of(messages.key(mail.isRead()
                    ? "mail.inbox.status.read" : "mail.inbox.status.unread"))),
                Arg.string("subject", mail.getSubject()),
                Arg.text("has_items", mail.hasItems()
                    ? Text.literal(messages.render(messages.key(mail.isClaimed()
                        ? "mail.inbox.status.claimed" : "mail.inbox.status.has_items"), player)
                        .append(Component.space()))
                    : Text.plain("")),
                Arg.string("sender", mail.getSenderName()));
        }
        messages.send(player, messages.key("mail.inbox.hint"));
    }

    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "sent", permission = "ultimail.use")
    public void sent(@CmdSender Player player) {
        List<MailData> mails = mailService.getSentMails(player.getUniqueId());

        if (mails.isEmpty()) {
            messages.send(player, messages.key("mail.sent.empty"));
            return;
        }

        messages.send(player, messages.key("mail.sent.header"), Arg.number("count", mails.size()));
        int index = 1;
        for (MailData mail : mails) {
            messages.send(player, messages.key("mail.sent.entry"),
                Arg.number("index", index++),
                Arg.text("status", Text.of(messages.key(mail.isRead()
                    ? "mail.sent.status.read" : "mail.sent.status.unread"))),
                Arg.string("subject", mail.getSubject()),
                Arg.text("to_label", Text.of(messages.key("mail.sent.to_label"))),
                Arg.string("receiver", mail.getReceiverName()));
        }
    }

    private MailData listedMail(Player player, int index) {
        List<String> ids = listedIds.get(player);
        if (ids != null && index > 0 && index <= ids.size()) {
            String id = ids.get(index - 1);
            // The current inbox filters by recipient and deletion status and has fresh claim flags.
            for (MailData mail : mailService.getInbox(player.getUniqueId())) {
                if (id != null && id.equals(mail.getId())) {
                    return mail;
                }
            }
        }
        messages.send(player, messages.key("mail.error.invalid_index"));
        messages.send(player, messages.key("mail.help.inbox"));
        return null;
    }

    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "read <index>", permission = "ultimail.use")
    public void readByIndex(@CmdSender Player player, @CmdParam("index") int index) {
        MailData mail = listedMail(player, index);
        if (mail == null) {
            return;
        }

        mailService.markAsRead(mail);

        boolean dispatchCommands = mail.hasCommands() && !mail.isCommandsExecuted();
        if (dispatchCommands) {
            mailService.executeMailCommands(player, mail);
        }

        messages.send(player, messages.key("mail.detail.header"));
        messages.send(player, messages.key("mail.detail.sender"),
            Arg.string("sender", mail.getSenderName()));
        messages.send(player, messages.key("mail.detail.subject"),
            Arg.string("subject", mail.getSubject()));
        messages.send(player, messages.key("mail.detail.time"),
            Arg.string("time", com.ultikits.plugins.mail.gui.MailboxGUI.formatTime(mail.getSentTime())));
        messages.send(player, messages.key("mail.detail.content_label"));
        messages.send(player, messages.key("mail.detail.content"),
            Arg.string("content", mail.getContent()));

        if (dispatchCommands) {
            // Paper can queue nested commands until this handler returns. Resolve the number
            // on the reader's next tick, after any nested inbox listing has been displayed.
            scheduler.entity(player).run(() -> {
                int currentIndex = listedIds.get(player).indexOf(mail.getId()) + 1;
                sendActionHints(player, mail, currentIndex);
            });
        } else {
            sendActionHints(player, mail, index);
        }
    }

    private void sendActionHints(Player player, MailData mail, int index) {
        if (index == 0) {
            messages.send(player, messages.key("mail.help.inbox"));
            return;
        }

        if (mail.hasItems()) {
            if (mail.isClaimed()) {
                messages.send(player, messages.key("mail.detail.items_claimed"));
            } else {
                messages.send(player, messages.key("mail.detail.items_hint"),
                    Arg.string("index", Integer.toString(index)));
            }
        }

        messages.send(player, messages.key("mail.detail.delete_hint"), Arg.string("index", Integer.toString(index)));
    }

    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "claim <index>", permission = "ultimail.use")
    public void claim(@CmdSender Player player, @CmdParam("index") int index) {
        MailData mail = listedMail(player, index);
        if (mail == null) {
            return;
        }

        if (mail.isClaimed()) {
            messages.send(player, messages.key("mail.claim.already_claimed"));
            return;
        }

        if (!mail.hasItems()) {
            messages.send(player, messages.key("mail.claim.no_items"));
            return;
        }

        // Check inventory space
        int requiredSlots = mailService.getItemCount(mail);
        int emptySlots = countEmptySlots(player);

        if (emptySlots < requiredSlots) {
            messages.send(player, requiredSlots == 1 ? messages.key("mail.claim.inventory_full_one")
                    : messages.key("mail.claim.inventory_full"),
                Arg.number("slots", requiredSlots));
            return;
        }

        MailService.ClaimResult result = mailService.claimAttachment(mail, player);
        switch (result.getStatus()) {
            case CLAIMED:
                messages.send(player, result.getItems().length == 1 ? messages.key("mail.claim.success_one")
                        : messages.key("mail.claim.success"),
                    Arg.number("count", result.getItems().length));
                break;
            case NOT_RECORDED:
                // Nothing was handed over; the mail stays claimable (UltiKits/UltiMail#31).
                messages.send(player, messages.key("mail.claim.not_recorded"));
                break;
            default:
                // Either an earlier claim was recorded after the check above, or the attachment could not
                // be read and there is nothing to hand over.
                if (mail.isClaimed()) {
                    messages.send(player, messages.key("mail.claim.already_claimed"));
                } else {
                    messages.send(player, messages.key("mail.claim.no_items"));
                }
                break;
        }
    }

    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "delete <index>", permission = "ultimail.use")
    public void delete(@CmdSender Player player, @CmdParam("index") int index) {
        MailData mail = listedMail(player, index);
        if (mail == null) {
            return;
        }

        // Check if has unclaimed items
        if (mail.hasItems() && !mail.isClaimed()) {
            messages.send(player, messages.key("mail.delete.claim_first"));
            return;
        }

        if (!mailService.recordDeletion(mail, player.getUniqueId())) {
            messages.send(player, messages.key("mail.delete.not_recorded"));
            return;
        }
        messages.send(player, messages.key("mail.delete.success"));
    }

    // ==================== Batch Operations ====================

    /**
     * Delete all mails.
     */
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "delall", permission = "ultimail.use")
    public void deleteAll(@CmdSender Player player) {
        MailService.DeleteResult result = mailService.deleteAllFromInbox(player.getUniqueId());
        messages.send(player, result.getKept() > 0 ? messages.key("mail.delete.deleted")
                : messages.key("mail.delete.all_success"),
            Arg.number("count", result.getDeleted()));
        reportRemaining(player, result);
    }

    /**
     * Delete all read mails.
     */
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "delread", permission = "ultimail.use")
    public void deleteRead(@CmdSender Player player) {
        MailService.DeleteResult result = mailService.deleteReadFromInbox(player.getUniqueId());
        messages.send(player, result.getKept() > 0 ? messages.key("mail.delete.deleted")
                : messages.key("mail.delete.read_success"),
            Arg.number("count", result.getDeleted()));
        reportRemaining(player, result);
    }

    /**
     * Tells the player how many mails are still in the inbox after a batch delete, because their
     * attachments are unclaimed or the storage could not record the deletion (UltiKits/UltiMail#38).
     */
    private void reportRemaining(Player player, MailService.DeleteResult result) {
        if (result.getKept() > 0) {
            messages.send(player, messages.key("mail.delete.kept"), Arg.number("count", result.getKept()));
        }
        if (result.getNotRecorded() > 0) {
            messages.send(player, messages.key("mail.delete.batch_not_recorded"),
                    Arg.number("count", result.getNotRecorded()));
        }
    }

    // ==================== Admin Commands ====================

    /**
     * {@code /mail sendall <content> [items]}: broadcast mail whose content may hold several words. A final word
     * {@code items} opens the attachment selector and the words before it are the content (see
     * {@link TrailingFlag}); an empty content sends nothing and shows the usage line.
     */
    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "sendall <content...>", permission = "ultimail.admin.sendall")
    public void sendAllFreeText(@CmdSender Player player, @CmdParam("content") String[] words) {
        if (!player.hasPermission("ultimail.use")) {
            messages.send(player, messages.key("mail.recall.no_permission"));
            return;
        }
        TrailingFlag parsed = TrailingFlag.split(words, "items");
        if (parsed.getText().isEmpty()) {
            messages.send(player, messages.key("mail.help.sendall"));
            return;
        }
        if (parsed.isFlagged()) {
            sendAllWithItems(player, parsed.getText());
        } else {
            sendAll(player, parsed.getText());
        }
    }

    /**
     * Send mail to all players (text only). Reached through {@link #sendAllFreeText}.
     */
    public void sendAll(Player player, String content) {
        mailService.sendToAll(player, content, null);
    }

    /**
     * Send mail to all players with attachments from GUI. Reached through {@link #sendAllFreeText}.
     */
    public void sendAllWithItems(Player player, String content) {
        int maxItems = mailService.getConfig().getMaxItems();

        new AttachmentSelectorPage(ui, scheduler, messages, player, maxItems,
            items -> {
                if (items != null && items.length > 0) {
                    if (mailService.trySendToAll(player, content, items)) {
                        messages.send(player, messages.key("mail.send.attachment_added"),
                            Arg.number("count", items.length));
                    }
                } else {
                    mailService.sendToAll(player, content, null);
                }
            },
            () -> messages.send(player, messages.key("mail.send.cancelled")),
            mailService::giveBack
        ).open();
    }

    // ==================== Help ====================

    @CmdTarget(CmdTarget.CmdTargetType.PLAYER)
    @CmdMapping(format = "", permission = "ultimail.use")
    public void help(@CmdSender Player player) {
        handleHelp(player);
    }

    @Override
    protected void handleHelp(CommandSender sender) {
        messages.send(sender, messages.key("mail.help.header"));
        messages.send(sender, messages.key("mail.help.read"));
        messages.send(sender, messages.key("mail.help.inbox"));
        messages.send(sender, messages.key("mail.help.sent"));
        messages.send(sender, messages.key("mail.help.sentgui"));
        messages.send(sender, messages.key("mail.help.read_index"));
        messages.send(sender, messages.key("mail.help.claim"));
        messages.send(sender, messages.key("mail.help.delete"));
        messages.send(sender, messages.key("mail.help.delall"));
        messages.send(sender, messages.key("mail.help.delread"));
        messages.send(sender, messages.key("mail.help.sendmail.line"));

        if (sender.hasPermission("ultimail.admin.sendall")) {
            messages.send(sender, messages.key("mail.help.sendall"));
        }
    }

    // ==================== Utilities ====================

    private int countEmptySlots(Player player) {
        int count = 0;
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item == null || item.getType() == Material.AIR) {
                count++;
            }
        }
        return count;
    }
}
