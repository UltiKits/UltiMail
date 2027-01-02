package com.ultikits.plugins.mail.commands;

import com.ultikits.plugins.mail.gui.AttachmentSelectorPage;
import com.ultikits.plugins.mail.gui.ComposePage;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.abstracts.command.BaseCommandExecutor;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.command.*;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.ui.UiService;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.conversations.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.Arrays;
import java.util.UUID;

/**
 * Send mail command executor.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@CmdTarget(CmdTarget.CmdTargetType.PLAYER)
@CmdExecutor(
    alias = {"sendmail", "sm"},
    permission = "ultimail.send",
    description = "mail.command.sendmail.description"
)
public class SendMailCommand extends BaseCommandExecutor {

    private static final String ADMIN_PERMISSION = "ultimail.admin.multiattach";

    /** The word that ends the content prompt without sending, in any capitalisation. */
    private static final String CANCEL_WORD = "cancel";

    /**
     * Session key under which the conversation holds the attachment while it asks for the mail's
     * content.
     * <p>
     * <b>This entry is the conversation's custody of those items, and clearing it is how custody
     * is transferred.</b> It is set when the conversation starts, cleared by
     * {@link ContentPrompt#acceptInput} the moment the mail has accepted the items, and read by
     * {@link #settleEndedConversation} -- which hands back whatever is still here -- when the
     * conversation ends by any route at all.
     */
    private static final String SESSION_ATTACHMENT = "attachItems";

    /** Session key holding the {@link MailService} this conversation sends through. */
    private static final String SESSION_MAIL_SERVICE = "mailService";

    /** Session key holding the module's message service this conversation renders text with. */
    private static final String SESSION_MESSAGES = "messages";

    /**
     * Session key set once the sender has been told the outcome of their send -- whether the mail
     * went out or the service refused it. Its only job is to keep
     * {@link #settleEndedConversation} from reporting a send that reached a decision as
     * "cancelled": a refusal has already been explained to the sender by
     * {@code MailService#sendMail}, and a success has already been confirmed.
     */
    private static final String SESSION_OUTCOME_REPORTED = "outcomeReported";

    @Autowired
    private Messages messages;

    @Autowired
    private UiService ui;

    @Autowired
    private Scheduler scheduler;

    private final MailService mailService;
    private final Plugin plugin;

    public SendMailCommand(MailService mailService, Plugin plugin) {
        this.mailService = mailService;
        this.plugin = plugin;
    }

    /** In place of the receiver: asks for the text in chat, for a client that cannot show the page. */
    private static final String CHAT = "--chat";

    /**
     * {@code /sendmail <player> [<subject> [attach]]} opens the page that writes a mail, with these values filled in.
     * {@code /sendmail --chat <player> <subject> [attach]} asks for the text in chat. The subject may hold several words. A final word
     * {@code attach} takes the attachment path and the words before it are the subject (see
     * {@link TrailingFlag}); an empty subject starts nothing and shows the help.
     */
    @CmdMapping(format = "<player> <subject...>")
    public void sendMailFreeText(@CmdSender Player sender, @CmdParam("player") String receiver,
                                 @CmdParam("subject") String[] words) {
        boolean chat = CHAT.equalsIgnoreCase(receiver);
        if (chat) {
            if (words == null || words.length < 2) {
                handleHelp(sender);
                return;
            }
            receiver = words[0];
            words = Arrays.copyOfRange(words, 1, words.length);
        }
        if (!chat && (words == null || words.length == 0)) {
            compose(sender, new ComposePage.Draft(receiver, "", ""), false);
            return;
        }
        TrailingFlag parsed = TrailingFlag.split(words, "attach");
        if (parsed.getText().isEmpty()) {
            handleHelp(sender);
            return;
        }
        if (!chat) {
            compose(sender, new ComposePage.Draft(receiver, parsed.getText(), ""), parsed.isFlagged());
            return;
        }
        // A client that cannot show the page may still have one open on the server, with an item in it.
        ComposePage.cancel(sender);
        if (parsed.isFlagged()) {
            sendMailWithItems(sender, receiver, parsed.getText());
        } else {
            sendMail(sender, receiver, parsed.getText());
        }
    }

    private void compose(Player sender, ComposePage.Draft draft, boolean attach) {
        var page = new ComposePage(ui, scheduler, messages, sender, mailService);
        if (attach && sender.hasPermission(ADMIN_PERMISSION)) {
            page.openSelector(draft);
        } else if (attach) {
            ItemStack held = sender.getInventory().getItemInMainHand();
            if (held == null || held.getType().isAir()) {
                messages.send(sender, messages.key("mail.send.no_item_in_hand"));
                return;
            }
            ItemStack attachment = held.clone();
            sender.getInventory().setItemInMainHand(null);
            page.open(draft, attachment);
        } else {
            page.open(draft);
        }
        // The server cannot tell whether a client shows dialogs when a proxy or plugin translates its version.
        String command = "/sendmail " + CHAT + " " + (draft.receiver().isEmpty() ? ""
            : draft.receiver() + " " + (draft.subject().isEmpty() ? "" : draft.subject() + (attach ? " attach" : "")));
        sender.sendMessage(messages.render(messages.key("mail.compose.chat_hint"), sender)
            .clickEvent(ClickEvent.suggestCommand(command)));
    }

    /** A text mail; reached through {@link #sendMailFreeText}. */
    public void sendMail(Player sender, String receiver, String subject) {
        // Exactly the same conversation as the attachment path, carrying no attachment. Building
        // it here a second time was how the two paths came to differ (UltiKits/UltiMail#27:
        // only one of the two ever returned items).
        mailService.resolveReceiver(sender, receiver,
            receiverUuid -> startContentConversation(sender, receiverUuid, receiver, subject, null));
    }

    /** A mail with attachments; reached through {@link #sendMailFreeText}. */
    public void sendMailWithItems(Player sender, String receiver, String subject) {
        // Check if admin has multi-attach permission
        if (sender.hasPermission(ADMIN_PERMISSION)) {
            mailService.resolveReceiver(sender, receiver,
                receiverUuid -> openAttachmentSelector(sender, receiverUuid, receiver, subject));
            return;
        }

        // Regular players: use main hand item only
        ItemStack held = sender.getInventory().getItemInMainHand();
        if (held == null || held.getType().isAir()) {
            messages.send(sender, messages.key("mail.send.no_item_in_hand"));
            return;
        }
        // The lookup can take several ticks. The item stays in the sender's hand until it is over, and only the
        // item they held when they ran the command is taken (UltiKits/UltiMail#136).
        ItemStack attachment = held.clone();
        mailService.resolveReceiver(sender, receiver, receiverUuid -> {
            if (!attachment.equals(sender.getInventory().getItemInMainHand())) {
                messages.send(sender, messages.key("mail.send.item_changed"));
                return;
            }
            sender.getInventory().setItemInMainHand(null);
            startContentConversation(sender, receiverUuid, receiver, subject, new ItemStack[]{attachment});
        });
    }

    /** Opens the multi-attachment GUI for admins. */
    private void openAttachmentSelector(Player sender, UUID receiverUuid, String receiver, String subject) {
        messages.send(sender, messages.key("mail.gui.selector.hint"));

        // The configured limit, which the send is checked against, so the selector's own
        // confirm-time cap refuses exactly what the send would (UltiKits/UltiMail#32).
        int maxItems = mailService.getConfig().getMaxItems();
        AttachmentSelectorPage gui = new AttachmentSelectorPage(ui, scheduler, messages,
            sender, maxItems,
            items -> {
                // Filter out null items
                if (items == null) {
                    startContentConversation(sender, receiverUuid, receiver, subject, null);
                    return;
                }
                ItemStack[] validItems = Arrays.stream(items)
                    .filter(item -> item != null && !item.getType().isAir())
                    .toArray(ItemStack[]::new);

                // Without a selected item, send without attachment
                startContentConversation(sender, receiverUuid, receiver, subject,
                    validItems.length == 0 ? null : validItems);
            },
            () -> messages.send(sender, messages.key("mail.send.cancelled")),
            mailService::giveBack);
        gui.open();
    }

    /**
     * Starts the conversation that asks for the mail's content, holding {@code items} (which may
     * be {@code null}) in the conversation's own session data until either the mail takes them or
     * the conversation ends.
     *
     * @param sender   the player sending the mail
     * @param receiverUuid the receiver's UUID, so that the send does not look the name up again
     * @param receiver the receiver's name, as typed
     * @param subject  the mail's subject, as typed
     * @param items    the attachment this send is carrying, or {@code null} for none
     */
    private void startContentConversation(Player sender, UUID receiverUuid, String receiver, String subject,
                                          ItemStack[] items) {
        ConversationFactory factory = new ConversationFactory(plugin)
            .withFirstPrompt(new ContentPrompt(receiverUuid, receiver, subject))
            .withEscapeSequence(CANCEL_WORD)
            .withTimeout(120)
            .thatExcludesNonPlayersWithMessage(PlainTextComponentSerializer.plainText().serialize(
                messages.render(messages.key("mail.error.player_only"), Audience.empty())))
            .addConversationAbandonedListener(this::settleEndedConversation);

        Conversation conversation = factory.buildConversation(sender);
        conversation.getContext().setSessionData(SESSION_MAIL_SERVICE, mailService);
        conversation.getContext().setSessionData(SESSION_MESSAGES, messages);
        conversation.getContext().setSessionData(SESSION_ATTACHMENT, items);
        mailService.beginSend(conversation);
    }

    /**
     * Settles a content conversation that has ended, whatever ended it.
     * <p>
     * <b>The invariant this method exists to hold:</b> if a conversation that is holding an
     * attachment ends without the mail having taken it, the attachment goes back to its owner.
     * Nothing here asks <em>why</em> the conversation ended, and that is deliberate. The previous
     * shape returned the items only when {@code ConversationAbandonedEvent#gracefulExit()} was
     * false -- that method is literally {@code return canceller == null} -- which made the return
     * depend on which of the module's two independent "the sender cancelled" decisions had fired:
     * the escape sequence, which Bukkit implements as a case-SENSITIVE
     * {@code ExactMatchConversationCanceller}, or {@link ContentPrompt#acceptInput}'s own
     * case-INSENSITIVE test. Typing {@code Cancel} took the second, which abandons through
     * {@code Conversation#outputNextPrompt}'s no-canceller constructor, so
     * {@code gracefulExit()} was true and the attachment was destroyed
     * ({@code UltiKits/UltiMail#27}).
     * <p>
     * Wiring the return to the conversation ENDING instead covers every route at once, including
     * routes neither cancel decision knows about: the 120 s inactivity timeout, the owner
     * disconnecting, and another plugin calling {@code Conversation#abandon()}. All of them reach
     * {@code Conversation#abandon(ConversationAbandonedEvent)}, which notifies this listener and
     * is guarded by its own {@code abandoned} field, so this method runs at most once per
     * conversation. Custody is tracked in the session data rather than in a flag:
     * {@link #SESSION_ATTACHMENT} holds what the conversation still owes the sender, and the only
     * thing that clears it is the mail actually accepting the items.
     * <p>
     * Anything the sender's inventory can no longer hold -- they may well have filled it while
     * typing -- is dropped at their feet, or kept in their mailbox if it cannot be dropped, see
     * {@link MailService#giveBack}.
     *
     * @param event the abandonment event Bukkit raised for the ended conversation
     */
    private void settleEndedConversation(ConversationAbandonedEvent event) {
        ConversationContext context = event.getContext();
        ItemStack[] held = (ItemStack[]) context.getSessionData(SESSION_ATTACHMENT);
        context.setSessionData(SESSION_ATTACHMENT, null);
        if (held != null && context.getForWhom() instanceof Player player) {
            ((MailService) context.getSessionData(SESSION_MAIL_SERVICE)).giveBack(player, held);
        }
        if (context.getSessionData(SESSION_OUTCOME_REPORTED) == null) {
            // sendRawMessage, not sendMessage: see ContentPrompt.acceptInput's own note. A
            // conversation can be abandoned from inside Conversation.acceptInput, while the
            // sender is still counted as conversing modally.
            Messages m = (Messages) context.getSessionData(SESSION_MESSAGES);
            if (context.getForWhom() instanceof Player player) {
                player.sendRawMessage(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                    .legacySection().serialize(m.render(m.key("mail.send.cancelled"), player)));
            } else {
                context.getForWhom().sendRawMessage(PlainTextComponentSerializer.plainText().serialize(
                    m.render(m.key("mail.send.cancelled"), Audience.empty())));
            }
        }
    }

    @CmdMapping(format = "")
    public void compose(@CmdSender Player player) {
        compose(player, ComposePage.Draft.BLANK, false);
    }

    @Override
    protected void handleHelp(CommandSender sender) {
        messages.send(sender, messages.key("mail.help.sendmail.header"));
        messages.send(sender, messages.key("mail.help.sendmail.compose"));
        messages.send(sender, messages.key("mail.help.sendmail.text"));
        messages.send(sender, messages.key("mail.help.sendmail.attach"));
        messages.send(sender, messages.key("mail.help.sendmail.chat"));
        messages.send(sender, messages.key("mail.help.cancel_hint"));
    }

    /**
     * Content input prompt.
     */
    private static class ContentPrompt extends StringPrompt {
        private final UUID receiverUuid;
        private final String receiver;
        private final String subject;

        public ContentPrompt(UUID receiverUuid, String receiver, String subject) {
            this.receiverUuid = receiverUuid;
            this.receiver = receiver;
            this.subject = subject;
        }

        @Override
        public String getPromptText(ConversationContext context) {
            Messages m = (Messages) context.getSessionData(SESSION_MESSAGES);
            if (context.getForWhom() instanceof Player player) {
                return PlainTextComponentSerializer.plainText().serialize(
                    m.render(m.key("mail.input.content_prompt"), player));
            }
            return PlainTextComponentSerializer.plainText().serialize(
                m.render(m.key("mail.input.content_prompt"), Audience.empty()));
        }

        @Override
        public Prompt acceptInput(ConversationContext context, String input) {
            if (input == null || input.equalsIgnoreCase(CANCEL_WORD)) {
                // Deliberately does nothing else. Ending the conversation is what gives the
                // attachment back and what tells the sender they cancelled, in
                // SendMailCommand#settleEndedConversation -- so this branch cannot get either
                // of those wrong, and neither can the escape sequence, which never reaches here.
                return Prompt.END_OF_CONVERSATION;
            }

            Player sender = (Player) context.getForWhom();
            MailService service = (MailService) context.getSessionData(SESSION_MAIL_SERVICE);
            ItemStack[] items = (ItemStack[]) context.getSessionData(SESSION_ATTACHMENT);
            Messages m = (Messages) context.getSessionData(SESSION_MESSAGES);

            boolean success;
            try {
                success = service.sendMail(sender, receiverUuid, receiver, subject, input, items);
            } catch (DataAccessException unconfirmed) {
                // The mail may hold the items, or may still get them, so returning them could duplicate
                // them (UltiKits/UltiMail#124). sendMail already told the sender and logged the items.
                context.setSessionData(SESSION_ATTACHMENT, null);
                context.setSessionData(SESSION_OUTCOME_REPORTED, Boolean.TRUE);
                return Prompt.END_OF_CONVERSATION;
            }

            // Either way the sender now knows the outcome: a success is confirmed just below, and
            // a refusal has already been explained from inside MailService.sendMail(...). Recording
            // that stops settleEndedConversation from also calling this send "cancelled".
            context.setSessionData(SESSION_OUTCOME_REPORTED, Boolean.TRUE);

            if (success) {
                // The mail owns the attachment now, so drop the conversation's custody of it --
                // this is what stops settleEndedConversation handing a second copy back when
                // this conversation ends a moment later. None of MailService.sendMail's refusal
                // branches (cooldown, subject/content too long, too many items,
                // unserializable attachment, storage failure) touches `items`, which is why custody is
                // kept on a false return: the settlement returns them, dropping whatever no longer fits.
                // The GUI attachment path offers 45 slots while MailConfig.maxItems defaults to 27,
                // so selecting more than the limit hits the confirm-time cap.
                context.setSessionData(SESSION_ATTACHMENT, null);

                // sendMessage(...) is a documented no-op while the player is still inside this
                // modal conversation (acceptInput runs before Prompt.END_OF_CONVERSATION is
                // processed) -- matching settleEndedConversation's own use of sendRawMessage, and
                // required here for the same reason.
                sender.sendRawMessage(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                    .legacySection().serialize(m.render(
                        m.key("mail.sent.confirmation"), sender, Arg.string("receiver", receiver))));
            }

            return Prompt.END_OF_CONVERSATION;
        }
    }
}
