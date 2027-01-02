package com.ultikits.plugins.mail.service;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.ultikits.plugins.mail.config.BuiltInTexts;
import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.util.ItemReturns;
import com.ultikits.plugins.mail.util.LegacyConfigText;
import com.ultikits.plugins.mail.util.Placeholders;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.PostConstruct;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.mysql.MysqlDataOperator;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Delivery;
import com.ultikits.ultitools.ui.UiService;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.conversations.Conversation;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Service for managing mail system.
 * <p>
 * Provides mail sending, receiving, claiming items, executing commands,
 * and batch operations.
 *
 * @author wisdomme
 * @version 1.1.0
 */
@Service
public class MailService {

    @Autowired
    private UltiToolsPlugin plugin;

    @Autowired
    private MailConfig config;

    @Autowired
    private Messages messages;

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private Clock clock;

    @Autowired
    private UiService ui;

    private DataOperator<MailData> dataOperator;

    // Only the global task and Paper's synchronous tick-end event access this queue.
    private final Queue<Runnable> pendingCommands = new ArrayDeque<>();

    /** Mails whose commands are recorded as executed but have not started, by ID. Whoever removes one handles it. */
    private final Map<String, WaitingCommands> waitingCommands = new ConcurrentHashMap<>();

    private record WaitingCommands(Player player, MailData mail, List<String> commands) {}

    /** Sends whose receiver is being looked up, oldest first, per connection. Used on the server thread only. */
    private final Map<Player, Deque<ReceiverLookup>> receiverLookups = new IdentityHashMap<>();

    private record ReceiverLookup(String name, Consumer<UUID> next, Consumer<Text> refused) {}

    /** Sends whose sender is asked for the mail's text; they can hold an attachment. Server thread only. */
    private final Set<Conversation> openSends = new LinkedHashSet<>();

    /** Broadcasts that are not finished. The module logs them when it stops. */
    private final Set<Broadcast> broadcasts = ConcurrentHashMap.newKeySet();

    // Cooldown tracking
    private final Map<UUID, Long> sendCooldowns = new ConcurrentHashMap<>();

    // Storage may return different objects for the same row. Never block the server thread
    // waiting for expiry, or hold a Java monitor across a scheduler tick.
    private final Set<String> busyMail = Collections.synchronizedSet(new HashSet<>());

    private static final int MYSQL_TEXT_BYTES = 65_535;
    private static final Gson GSON = new Gson();
    private static final Type STRING_LIST_TYPE = new TypeToken<List<String>>(){}.getType();

    /** The sender UUID that recall mails were stored with up to 4.0.0. Players are stored by UUID, never by name. */
    private static final String LEGACY_SYSTEM_SENDER = "SYSTEM";

    /** The slots an attachment can be claimed into: a claim asks for one empty slot per stack. */
    private static final int CLAIM_SLOTS = 36;

    /** The config path of the received-mail notice, for the built-in/operator split. */
    static final String MAIL_RECEIVED_PATH = "messages.mail-received";

    boolean reserveMail(String id) {
        return busyMail.add(id);
    }

    void releaseMail(String id) {
        busyMail.remove(id);
    }

    /**
     * Initialize the mail service.
     */
    @PostConstruct
    public void init() {
        dataOperator = plugin.getDataOperator(MailData.class);
    }

    /**
     * Get the mail configuration.
     */
    public MailConfig getConfig() {
        return config;
    }

    /**
     * Send a mail to a player.
     *
     * @param sender Sender player
     * @param receiverName Receiver name
     * @param subject Mail subject
     * @param content Mail content
     * @param items Attached items (can be null)
     * @return true if sent successfully
     */
    public boolean sendMail(Player sender, String receiverName, String subject, String content, ItemStack[] items) {
        return sendMail(sender, receiverName, subject, content, items, null);
    }

    /**
     * Send a mail to a player with optional commands.
     * This is the full API method for third-party plugins.
     * On MySQL the Gson command array must fit 65,535 UTF-8 bytes, including escaping.
     * Oversize input returns false before insertion. False always means the mail was not stored, so
     * callers may return any items they removed. A {@link DataAccessException} means delivery could not
     * be confirmed: callers must neither refund nor retry before checking the mail named in the server log.
     * <p>
     * A receiver who is neither online nor cached by the server is looked up on the calling thread, which can wait
     * for the network. Use {@link #resolveReceiver} and the overload with a receiver UUID on the server thread.
     *
     * @param sender Sender player
     * @param receiverName Receiver name
     * @param subject Mail subject
     * @param content Mail content
     * @param items Attached items (can be null)
     * @param commands Commands to execute when read (can be null)
     * @return true if the mail is stored, false if it is not
     * @throws DataAccessException if storage could not confirm whether the mail was stored
     */
    public boolean sendMail(Player sender, String receiverName, String subject, String content,
                           ItemStack[] items, List<String> commands) {
        return send(sender, null, receiverName, subject, content, items, commands, text -> sendRaw(sender, text));
    }

    /**
     * {@link #sendMail(Player, String, String, String, ItemStack[], List)} for a receiver whose UUID is known,
     * for example from {@link #resolveReceiver}. It never looks the name up.
     *
     * @param sender Sender player
     * @param receiver Receiver UUID
     * @param receiverName Receiver name, as shown in the mail
     * @param subject Mail subject
     * @param content Mail content
     * @param items Attached items (can be null)
     * @return true if the mail is stored, false if it is not
     * @throws DataAccessException if storage could not confirm whether the mail was stored
     */
    public boolean sendMail(Player sender, UUID receiver, String receiverName, String subject, String content,
                           ItemStack[] items) {
        return sendMail(sender, receiver, receiverName, subject, content, items, text -> sendRaw(sender, text));
    }

    /**
     * {@link #sendMail(Player, UUID, String, String, String, ItemStack[])} that hands the reason for a mail that
     * was not sent, or could not be confirmed, to {@code refused} instead of the sender's chat.
     */
    public boolean sendMail(Player sender, UUID receiver, String receiverName, String subject, String content,
                           ItemStack[] items, Consumer<Text> refused) {
        return send(sender, receiver.toString(), receiverName, subject, content, items, null, refused);
    }

    private boolean send(Player sender, String knownReceiver, String receiverName, String subject, String content,
                         ItemStack[] items, List<String> commands, Consumer<Text> refused) {
        // In chat, every refusal below uses sendRawMessage rather than Messages#send: this method is called
        // from SendMailCommand.ContentPrompt.acceptInput while sender is still inside a modal
        // Bukkit conversation, and Player#sendMessage is a documented no-op in that state (only
        // sendRawMessage always delivers). The component is still rendered by the message engine
        // in the sender's language. Unconditional for every caller, not just the conversation one:
        // outside a conversation the two are behaviourally identical.
        // Check cooldown
        if (isOnCooldown(sender.getUniqueId())) {
            refused.accept(Text.of(messages.key("mail.send.cooldown")));
            return false;
        }

        // Validate subject and content
        if (subject.length() > config.getMaxSubjectLength()) {
            refused.accept(Text.of(messages.key("mail.send.subject_too_long"), Arg.number("max", config.getMaxSubjectLength())));
            return false;
        }
        if (content.length() > config.getMaxContentLength()) {
            refused.accept(Text.of(messages.key("mail.send.content_too_long"), Arg.number("max", config.getMaxContentLength())));
            return false;
        }

        // Get receiver UUID (may be offline)
        String receiverUuid = knownReceiver != null ? knownReceiver : getPlayerUuid(receiverName);
        if (receiverUuid == null) {
            refused.accept(Text.of(messages.key("mail.send.player_not_found"), Arg.string("player", receiverName)));
            return false;
        }

        // Create mail data
        MailData mail;
        try {
            mail = createMailData(sender.getUniqueId().toString(), sender.getName(),
                receiverUuid, receiverName, subject, content, items, commands);
        } catch (AttachmentPreparationFailure failure) {
            refused.accept(Text.of(messages.key(attachmentFailureKey(failure))));
            return false;
        }

        if (mail.getCommands() != null && exceedsTextCapacity(mail.getCommands())) {
            refused.accept(Text.of(messages.key("mail.send.commands_too_large")));
            return false;
        }

        try {
            if (!storeMail(mail)) {
                refused.accept(Text.of(messages.key("mail.sendall.storage_failed")));
                return false;
            }
        } catch (DataAccessException unconfirmed) {
            refused.accept(Text.of(messages.key("mail.send.storage_unknown"), Arg.string("mail", mail.getId())));
            throw unconfirmed;
        }

        // Set cooldown
        sendCooldowns.put(sender.getUniqueId(), clock.millis());

        // Notify receiver if online
        notifyReceiver(knownReceiver == null ? Bukkit.getPlayerExact(receiverName)
            : Bukkit.getPlayer(UUID.fromString(knownReceiver)), sender.getName());

        return true;
    }

    private static final String LOOK_AGAIN =
        " MySQL can finish the write late. Once the database has recovered, look for the mail again";

    private static final String NO_LINE_THAT_THEY_RAN = " or gone, and no log line on any server that shares this "
        + "database says how many of them ran. Run them only once per mail, even if this line appears again: commands=";

    private static final int WRITE_ATTEMPTS = 5;

    private enum WriteResult { STORED, NOT_STORED, UNKNOWN, UNCHANGED }

    /** Whether the caller may hand over what a mail carries once: its items or its commands. */
    private enum HandOver { GRANTED, REFUSED, ALREADY_DONE }

    private WriteResult insertMail(MailData mail, String failureLog) {
        return writeInTransaction(() -> dataOperator.insert(mail),
            failure -> plugin.getLogger().error(failure, failureLog));
    }

    /**
     * Runs a write in its own transaction. The framework never commits after a write that throws,
     * so only a failure after the write returned leaves the result unknown.
     */
    private WriteResult writeInTransaction(Runnable write, Consumer<Exception> onFailure) {
        AtomicBoolean readyToCommit = new AtomicBoolean();
        try {
            dataOperator.transaction(() -> {
                write.run();
                readyToCommit.set(true);
                return null;
            });
            return WriteResult.STORED;
        } catch (Exception failure) {
            onFailure.accept(failure);
            return readyToCommit.get() || failure.getSuppressed().length > 0
                ? WriteResult.UNKNOWN : WriteResult.NOT_STORED;
        }
    }

    /**
     * Changes the stored mail instead of the caller's copy, which may be old, and writes it only while none
     * of its flags has changed since it was read. The read stays outside the transaction: on SQLite, a
     * transaction that reads first cannot write once another connection has written.
     *
     * @param change applies the change, or returns {@code false} to leave the mail as it is
     */
    private WriteResult changeStored(MailData mail, Predicate<MailData> change, Consumer<Exception> onFailure) {
        for (int attempt = 0; attempt < WRITE_ATTEMPTS; attempt++) {
            MailData stored;
            try {
                stored = storedMail(mail);
            } catch (RuntimeException failure) {
                onFailure.accept(failure);
                return WriteResult.NOT_STORED;
            }
            WhereCondition[] seen = {
                flag("read_status", stored.isRead()),
                flag("claimed_status", stored.isClaimed()),
                flag("commands_executed", stored.isCommandsExecuted()),
                flag("deleted_by_sender", stored.isDeletedBySender()),
                flag("deleted_by_receiver", stored.isDeletedByReceiver())
            };
            if (!change.test(stored)) {
                return WriteResult.UNCHANGED;
            }
            AtomicBoolean matched = new AtomicBoolean(true);
            WriteResult result = writeInTransaction(() -> matched.set(dataOperator.updateIf(stored, seen)), onFailure);
            if (matched.get()) {
                return result;
            }
        }
        onFailure.accept(new DataAccessException("other writes kept changing mail " + mail.getId()));
        return WriteResult.NOT_STORED;
    }

    private static WhereCondition flag(String column, boolean value) {
        return WhereCondition.builder().column(column).value(value).build();
    }

    private MailData storedMail(MailData mail) {
        MailData stored = dataOperator.getById(mail.getId());
        if (stored == null) {
            throw new DataAccessException("no stored mail with id " + mail.getId());
        }
        return stored;
    }

    /**
     * Stores one mail, looking it up by its ID when the write result is unknown (UltiKits/UltiMail#124).
     *
     * @return whether the mail is stored
     * @throws DataAccessException if that could not be confirmed; the log names the mail and its items
     */
    private boolean storeMail(MailData mail) {
        mail.setId(UUID.randomUUID().toString());
        String route = mail.getId() + " from " + mail.getSenderUuid() + " to " + mail.getReceiverUuid();
        WriteResult result = insertMail(mail, "Mail write failed for mail " + route);
        if (result == WriteResult.UNKNOWN) {
            // Logged before the lookup: that can stall too, and the server may be stopped before it returns.
            logUnconfirmed(mail, "Mail " + route + " may or may not be stored; checking now.",
                "If no result is logged below, or it could not be confirmed, do not restore the items yet.",
                "it is still missing and the sender does not have them");
            result = lookUp(mail, route, stored -> true);
            plugin.getLogger().error(switch (result) {
                case STORED -> "Mail " + route + " was found in storage and counts as sent."
                    + (mail.hasItems() ? " Do not restore its items." : "");
                case NOT_STORED -> "Mail " + route + " is not in storage and was not sent." + (mail.hasItems()
                    ? " Do not restore its items from this log; the sender or the calling plugin still has them." : "");
                default -> "Delivery of mail " + route + " could not be confirmed."
                    + (mail.hasItems() ? " Its items are logged above." : "");
            });
        }
        if (result == WriteResult.UNKNOWN) {
            throw new DataAccessException("Delivery of mail " + mail.getId() + " could not be confirmed");
        }
        return result == WriteResult.STORED;
    }

    /** Records a write that may or may not have taken effect, with any items, so they can be restored by hand. */
    private void logUnconfirmed(MailData mail, String status, String holdItems, String restoreCondition) {
        plugin.getLogger().error(status + (mail.hasItems()
            ? " " + holdItems + LOOK_AGAIN + ", and restore the items only if " + restoreCondition
                + ": itemsBase64=" + encodedItems(mail)
            : " It has no items." + LOOK_AGAIN + " before sending it again."));
    }

    private static String encodedItems(MailData mail) {
        return mail.getItems().replaceAll("\\s", "");
    }

    private WriteResult lookUp(MailData mail, String route, Predicate<MailData> written) {
        try {
            MailData stored = dataOperator.getById(mail.getId());
            if (stored != null && written.test(stored)) {
                return WriteResult.STORED;
            }
        } catch (DataAccessException failure) {
            plugin.getLogger().error(failure, "Lookup failed for mail " + route);
            return WriteResult.UNKNOWN;
        }
        // A MySQL server can still finish a commit after the client stopped waiting for its reply, so a
        // missing write proves nothing there. SQLite and JSON commit in this process: a failed commit is over.
        return dataOperator instanceof MysqlDataOperator<?> ? WriteResult.UNKNOWN : WriteResult.NOT_STORED;
    }

    /**
     * Send mail to all players (broadcast).
     *
     * @param sender Sender player
     * @param content Mail content
     * @param items Attached items (can be null, will be cloned for each player)
     */
    public void sendToAll(Player sender, String content, ItemStack[] items) {
        Broadcast broadcast = newBroadcast(sender, content);
        if (broadcast == null) {
            return;
        }
        startBroadcast(broadcast, () -> {
            try {
                broadcast.payload = prepareAttachmentPayload(items);
            } catch (AttachmentPreparationFailure failure) {
                broadcasts.remove(broadcast);
                tell(sender, attachmentFailureKey(failure));
                return;
            }
            continueBroadcast(broadcast, null);
        });
    }

    /**
     * Sends the items to all other players and takes custody of them: when this method returns, they are either in
     * a stored mail or back with the sender. The first mail is stored before it returns, so that a server stop
     * cannot lose them (UltiKits/UltiMail#143); the others are stored asynchronously. Call it on the server thread.
     *
     * @return {@code true} if the items were taken; {@code false} if nothing was sent and they were given back,
     *     because there is no other player, they cannot be attached or storage rejected the first mail. If storage
     *     could not confirm that mail, the items count as taken and the server log names them.
     */
    public boolean trySendToAll(Player sender, String content, ItemStack[] items) {
        ItemStack[] taken = items == null ? new ItemStack[0] : items;
        Broadcast broadcast = newBroadcast(sender, content);
        if (broadcast == null) {
            // The selector COMMITted these items to the module before the callback ran, so the
            // decision point that refuses the send owns the refund -- a caller-side else was
            // dropped once already and can be dropped again (P1-1, UltiKits/UltiMail#75 review).
            giveBack(sender, taken);
            return false;
        }
        try {
            broadcast.payload = prepareAttachmentPayload(taken);
        } catch (AttachmentPreparationFailure failure) {
            messages.send(sender, messages.key(attachmentFailureKey(failure)));
            giveBack(sender, taken);
            return false;
        }
        OfflinePlayer first = broadcast.waiting.peek();
        WriteResult result = broadcast.storeNext();
        if (result == WriteResult.NOT_STORED) {
            messages.send(sender, messages.key("mail.sendall.storage_failed"));
            giveBack(sender, taken);
            return false;
        }
        // From here on a mail holds the items, or may hold them. Nothing may give them back or throw.
        if (result == WriteResult.STORED) {
            startBroadcast(broadcast, () -> continueBroadcast(broadcast, first));
        }
        return true;
    }

    /** One broadcast. A mail is stored and counted under this object's lock, so a stop sees both or neither. */
    private final class Broadcast {
        private final Player sender;
        private final String senderUuid;
        private final String senderName;
        private final String subject;
        private final String content;
        private final Deque<OfflinePlayer> waiting;
        private final int recipients;
        /** Every known player, the sender included: the total that the progress line shows. */
        private final int known;
        private String payload;
        private int sent;
        private volatile boolean stopped;

        private Broadcast(Player sender, String subject, String content, List<OfflinePlayer> recipients, int known) {
            this.sender = sender;
            this.senderUuid = sender.getUniqueId().toString();
            this.senderName = sender.getName();
            this.subject = subject;
            this.content = content;
            this.waiting = new ArrayDeque<>(recipients);
            this.recipients = recipients.size();
            this.known = known;
        }

        /** Stores the mail of the first waiting recipient, or returns {@code UNCHANGED} if the module has stopped. */
        private synchronized WriteResult storeNext() {
            if (stopped) {
                return WriteResult.UNCHANGED;
            }
            OfflinePlayer recipient = waiting.element();
            MailData mail = createMailWithPayload(senderUuid, senderName, recipient.getUniqueId().toString(),
                recipient.getName() != null ? recipient.getName() : "Unknown", subject, content, payload, null);
            mail.setId(UUID.randomUUID().toString());
            String route = mail.getId() + " from " + senderUuid + " to " + mail.getReceiverUuid()
                + " (confirmed deliveries: " + sent + "/" + recipients + ")";
            WriteResult result = insertMail(mail, "Broadcast write failed for mail " + route);
            if (result == WriteResult.STORED) {
                sent++;
            } else if (result == WriteResult.UNKNOWN) {
                logUnconfirmed(mail, "Broadcast mail " + route + " may or may not be stored, and the "
                    + "broadcast stopped.", "Do not restore the items yet.",
                    sent == 0 ? "it is still missing and the sender does not have them"
                        : "it is still missing, and give them to the recipient: the earlier recipients "
                            + "already have their copies");
                tell(sender, "mail.sendall.storage_unknown",
                    Arg.number("sent", sent), Arg.string("mail", mail.getId()));
            }
            if (result != WriteResult.NOT_STORED) {
                waiting.remove();
            }
            return result;
        }

        /** Ends the broadcast after the write in progress. The first call logs who did not get a mail. */
        private synchronized void end() {
            if (!broadcasts.remove(this) || waiting.isEmpty()) {
                return;
            }
            plugin.getLogger().warn("The broadcast of " + senderName + " (" + senderUuid + ") ended early: " + sent
                + " of " + recipients + " mails are confirmed as stored." + (sent > 0 && payload != null
                    ? " Do not return its items to the sender: the stored mails hold them." : "")
                + (sent > 0 ? " Players without a mail: " + waiting.stream()
                    .map(player -> player.getUniqueId().toString()).collect(Collectors.joining(", ")) : ""));
        }
    }

    /** Returns null, and tells the sender, if there is no other player. */
    private Broadcast newBroadcast(Player sender, String content) {
        UUID senderId = sender.getUniqueId();
        OfflinePlayer[] players = Bukkit.getOfflinePlayers();
        List<OfflinePlayer> recipients = Arrays.stream(players)
            .filter(offline -> !senderId.equals(offline.getUniqueId())).toList();
        if (recipients.isEmpty()) {
            messages.send(sender, messages.key("mail.sendall.no_recipients"));
            return null;
        }
        // The stored subject is plain text rendered once in the sender's language, as in 6.x --
        // every recipient's copy carries the same subject.
        String subject = PlainTextComponentSerializer.plainText()
            .serialize(messages.render(messages.key("mail.sendall.subject"), sender));
        return new Broadcast(sender, subject, content, recipients, players.length);
    }

    private void startBroadcast(Broadcast broadcast, Runnable work) {
        broadcasts.add(broadcast);
        try {
            scheduler.async().run(work);
        } catch (RejectedExecutionException | IllegalPluginAccessException stopped) {
            broadcast.end();
        }
    }

    /**
     * Stores the mails that are still waiting. Runs on a worker.
     *
     * @param stored the recipient whose mail is stored already but who is not told yet, or null
     */
    private void continueBroadcast(Broadcast broadcast, OfflinePlayer stored) {
        try {
            if (stored != null) {
                announce(broadcast, stored);
            }
            OfflinePlayer next;
            while ((next = broadcast.waiting.peek()) != null) {
                WriteResult result = broadcast.storeNext();
                if (result == WriteResult.STORED) {
                    announce(broadcast, next);
                    continue;
                }
                if (result == WriteResult.NOT_STORED && broadcast.sent > 0) {
                    tell(broadcast.sender, "mail.sendall.storage_partial",
                        Arg.number("sent", broadcast.sent), Arg.number("total", broadcast.recipients));
                } else if (result == WriteResult.NOT_STORED) {
                    tell(broadcast.sender, "mail.sendall.storage_failed");
                }
                return;
            }
            tell(broadcast.sender, "mail.sendall.sent");
        } finally {
            broadcast.end();
        }
    }

    private void announce(Broadcast broadcast, OfflinePlayer recipient) {
        if (recipient.isOnline()) {
            Player onlinePlayer = recipient.getPlayer();
            if (onlinePlayer != null) {
                notifyReceiver(onlinePlayer.getName(), broadcast.senderName);
            }
        }
        // Progress update every 50 players
        if (broadcast.sent % 50 == 0) {
            tell(broadcast.sender, "mail.sendall.progress",
                Arg.number("sent", broadcast.sent), Arg.number("total", broadcast.known));
        }
    }

    /** Sends a message on the player's next tick. After the module has stopped there is none, and none is sent. */
    private void tell(Player player, String noticeKey, Arg... args) {
        try {
            scheduler.entity(player).run(() -> messages.send(player, messages.key(noticeKey), args));
        } catch (RejectedExecutionException | IllegalPluginAccessException stopped) {
            // The stop must not end the worker before the broadcast is settled.
        }
    }

    /**
     * Ends every unfinished broadcast and logs how many of its mails are stored and who did not get one. Waits for
     * the write in progress, so that the log is right. The module calls this when it stops: storage is still open.
     */
    public void stopBroadcasts() {
        List<Broadcast> unfinished = List.copyOf(broadcasts);
        unfinished.forEach(broadcast -> broadcast.stopped = true);
        unfinished.forEach(Broadcast::end);
    }

    /**
     * Gives items to a player: into the inventory, else on the ground. Items that reach neither, because another
     * plugin refuses the drop or the player has left, are sent to the player as a mail (UltiKits/UltiMail#135).
     * {@link #claimAttachment} does not use this: it stores what does not fit as a mail at once.
     * Call it on the server thread.
     */
    public void giveBack(Player player, ItemStack... items) {
        List<ItemStack> rest = ItemReturns.addToInventory(player, items);
        if (rest.isEmpty()) {
            return;
        }
        CompletionStage<Delivery> delivery;
        try {
            delivery = ui.deliver(player, rest);
        } catch (RuntimeException | LinkageError failure) {
            plugin.getLogger().error(failure, "The framework could not deliver items to " + player.getName());
            keepInMailbox(player, rest);
            return;
        }
        delivery.thenAccept(result -> {
            if (!result.undelivered().isEmpty()) {
                keepInMailbox(player, result.undelivered());
            }
        });
    }

    /**
     * Stores the items as mail to their owner, in halves if they are too many or too large for one mail. Drops
     * them if no mail can be made, for example because the server is stopping and has closed the framework.
     */
    private void keepInMailbox(Player player, List<ItemStack> items) {
        MailData mail = null;
        if (items.size() <= CLAIM_SLOTS) {
            try {
                mail = createMailData(null, "System", player.getUniqueId().toString(), player.getName(),
                    plain(messages.render(messages.key("mail.returned.subject"), player)),
                    plain(messages.render(messages.key("mail.returned.content"), player)),
                    items.toArray(new ItemStack[0]), null);
            } catch (AttachmentPreparationFailure failure) {
                plugin.getLogger().warn(items.size() + " returned stacks of " + player.getName()
                    + " do not fit in one mail: " + failure.getMessage());
            } catch (RuntimeException | LinkageError failure) {
                plugin.getLogger().error(failure, "No mail could be made for returned items of " + player.getName());
                dropOrLog(player, items, "none");
                return;
            }
        }
        if (mail == null) {
            if (items.size() > 1) {
                int half = items.size() / 2;
                keepInMailbox(player, items.subList(0, half));
                keepInMailbox(player, items.subList(half, items.size()));
            } else {
                dropOrLog(player, items, "none");
            }
            return;
        }

        mail.setId(UUID.randomUUID().toString());
        try {
            storeReturned(player, items, mail);
        } catch (RuntimeException | Error failure) {
            // The mail may be stored or the items may be on the ground, so neither is tried again.
            plugin.getLogger().error(failure, "Returning items as mail " + routeOf(mail, player) + " failed. Check "
                + "the player's mailbox and the ground before restoring any by hand: itemsBase64="
                + encodedItems(mail));
        }
    }

    private void storeReturned(Player player, List<ItemStack> items, MailData mail) {
        String route = routeOf(mail, player);
        WriteResult result = insertMail(mail, "Mail write failed for returned items, mail " + route);
        if (result == WriteResult.UNKNOWN) {
            logUnconfirmed(mail, "Mail " + route + " with returned items may or may not be stored; checking now.",
                "If no result is logged below, do not restore the items yet.", "it is still missing");
            result = lookUp(mail, route, stored -> true);
            plugin.getLogger().error("Mail " + route + switch (result) {
                case STORED -> " was found in storage. Do not restore its items.";
                case NOT_STORED -> " is not in storage. The next line says where its items went.";
                default -> " could not be confirmed. Its items are logged above.";
            });
        }
        if (result == WriteResult.NOT_STORED) {
            dropOrLog(player, items, mail.getId());
        } else if (result != WriteResult.STORED) {
            tellReturnFailed(player, mail.getId());
        } else if (player.isOnline()) {
            sendRaw(player, "mail.returned.kept", Arg.number("count", items.size()));
        }
    }

    /** The last resort for items no mail could hold: the ground, else the server log. */
    private void dropOrLog(Player player, List<ItemStack> items, String mailId) {
        List<ItemStack> refused = ItemReturns.dropNow(player, items);
        String status = "Returned items of " + player.getName() + " (" + player.getUniqueId()
            + ") could not be stored as mail " + mailId + ". ";
        if (refused.isEmpty()) {
            plugin.getLogger().error(status + "They were dropped at the player's location; do not restore them.");
            return;
        }
        String details;
        try {
            details = "itemsBase64=" + serializeItems(refused.toArray(new ItemStack[0])).replaceAll("\\s", "");
        } catch (RuntimeException | LinkageError failure) {
            details = "items=" + refused;
        }
        plugin.getLogger().error(status + "The player does not have these; restore them by hand: " + details);
        tellReturnFailed(player, mailId);
    }

    private void tellReturnFailed(Player player, String mailId) {
        if (player.isOnline()) {
            sendRaw(player, "mail.returned.failed", Arg.string("mail", mailId));
        }
    }

    private static String plain(Component text) {
        return PlainTextComponentSerializer.plainText().serialize(text);
    }

    private static String attachmentFailureKey(AttachmentPreparationFailure failure) {
        if (failure.issue == AttachmentIssue.SIZE) {
            return "mail.send.attachments_too_large";
        }
        return failure.issue == AttachmentIssue.LIMIT
            ? "mail.send.items_too_many"
            : "mail.send.attachment_failed";
    }

    private enum AttachmentIssue { LIMIT, SIZE, SERIALIZATION }

    private static final class AttachmentPreparationFailure extends RuntimeException {
        private final AttachmentIssue issue;

        private AttachmentPreparationFailure(AttachmentIssue issue, Throwable cause) {
            super(issue.name(), cause);
            this.issue = issue;
        }
    }

    /**
     * Creates a MailData object with the given parameters.
     */
    private MailData createMailData(String senderUuid, String senderName,
                                    String receiverUuid, String receiverName,
                                    String subject, String content,
                                    ItemStack[] items, List<String> commands) {
        return createMailWithPayload(senderUuid, senderName, receiverUuid, receiverName,
            subject, content, prepareAttachmentPayload(items), commands);
    }

    private MailData createMailWithPayload(String senderUuid, String senderName,
                                          String receiverUuid, String receiverName,
                                          String subject, String content, String payload, List<String> commands) {
        MailData mail = new MailData();
        mail.setSenderUuid(senderUuid);
        mail.setSenderName(senderName);
        mail.setReceiverUuid(receiverUuid);
        mail.setReceiverName(receiverName);
        mail.setSubject(subject);
        mail.setContent(content);
        mail.setSentTime(clock.millis());
        mail.setItems(payload);

        // Serialize commands if any
        if (commands != null && !commands.isEmpty()) {
            mail.setCommands(GSON.toJson(commands));
        }

        return mail;
    }

    private String prepareAttachmentPayload(ItemStack[] items) {
        if (items == null || items.length == 0) {
            return null;
        }
        List<ItemStack> validItems = new ArrayList<>();
        for (ItemStack item : items) {
            if (item != null && item.getType() != Material.AIR) {
                validItems.add(item);
            }
        }
        if (validItems.size() > config.getMaxItems()) {
            throw new AttachmentPreparationFailure(AttachmentIssue.LIMIT, null);
        }
        if (validItems.isEmpty()) {
            return null;
        }
        String payload = serializeItems(validItems.toArray(new ItemStack[0]));
        if (exceedsTextCapacity(payload)) {
            throw new AttachmentPreparationFailure(AttachmentIssue.SIZE, null);
        }
        return payload;
    }

    private boolean exceedsTextCapacity(String value) {
        return dataOperator instanceof MysqlDataOperator<?>
            && value.getBytes(StandardCharsets.UTF_8).length > MYSQL_TEXT_BYTES;
    }

    /**
     * Notify receiver about new mail.
     * <p>
     * The configured notice follows the message catalogue while it is still built-in text (each
     * recipient sees it in their own language); an operator-edited value is used as written, its
     * {@code &} colour codes and {@code {SENDER}} placeholder included.
     */
    private void notifyReceiver(String receiverName, String senderName) {
        notifyReceiver(Bukkit.getPlayerExact(receiverName), senderName);
    }

    private void notifyReceiver(Player receiver, String senderName) {
        if (receiver != null && receiver.isOnline()) {
            String configured = config.getMailReceivedMessage();
            if (BuiltInTexts.isBuiltIn(MAIL_RECEIVED_PATH, configured)) {
                messages.send(receiver, messages.key(BuiltInTexts.catalogueKey(MAIL_RECEIVED_PATH)),
                    Arg.string("sender", senderName));
            } else {
                receiver.sendMessage(LegacyConfigText.text(
                    Placeholders.fill(configured, "{SENDER}", senderName)));
            }
        }
    }

    /**
     * Get inbox mails for a player.
     *
     * @param playerUuid Player UUID
     * @return List of received mails
     */
    public List<MailData> getInbox(UUID playerUuid) {
        List<MailData> mails = dataOperator.query()
            .where("receiver_uuid").eq(playerUuid.toString())
            .list();

        // Filter out deleted
        List<MailData> result = new ArrayList<>();
        for (MailData mail : mails) {
            if (!mail.isDeletedByReceiver()) {
                result.add(mail);
            }
        }

        // Sort by time descending
        result.sort((a, b) -> Long.compare(b.getSentTime(), a.getSentTime()));
        return result;
    }

    /**
     * Get sent mails for a player.
     *
     * @param playerUuid Player UUID
     * @return List of sent mails
     */
    public List<MailData> getSentMails(UUID playerUuid) {
        List<MailData> mails = dataOperator.query()
            .where("sender_uuid").eq(playerUuid.toString())
            .list();

        // Filter out deleted
        List<MailData> result = new ArrayList<>();
        for (MailData mail : mails) {
            if (!mail.isDeletedBySender()) {
                result.add(mail);
            }
        }

        result.sort((a, b) -> Long.compare(b.getSentTime(), a.getSentTime()));
        return result;
    }

    /**
     * Get unread mail count.
     */
    public int getUnreadCount(UUID playerUuid) {
        List<MailData> inbox = getInbox(playerUuid);
        int count = 0;
        for (MailData mail : inbox) {
            if (!mail.isRead()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Mark mail as read.
     */
    public void markAsRead(MailData mail) {
        mail.setRead(true);
        // A read flag is not a one-time hand-over, so a failed write is logged and the read goes on.
        // It must not throw: both hand-overs run right after it, and their refusal replies are what the
        // reader needs to see during a storage outage (UltiKits/UltiMail#31).
        // Only this column is written, so an old copy cannot put back the claimed or executed flag.
        try {
            storedMail(mail);
            dataOperator.update("read_status", true, mail.getId());
        } catch (DataAccessException failure) {
            logError("mail.log.mark_read_failed", Arg.string("error", String.valueOf(failure.getMessage())));
        }
    }

    /**
     * Get number of items in a mail.
     */
    public int getItemCount(MailData mail) {
        if (!mail.hasItems()) {
            return 0;
        }
        ItemStack[] items = deserializeItems(mail.getItems());
        return items != null ? items.length : 0;
    }

    /** Freshly decoded stacks for display only. Claiming always reads the payload again. */
    public ItemStack[] attachmentPreview(MailData mail) {
        return mail.hasItems() ? deserializeItems(mail.getItems()) : new ItemStack[0];
    }

    /**
     * Outcome of claiming a mail's attachment.
     * <p>
     * Typed because the caller must tell the player three different things: the items arrived; there
     * was nothing to claim; or the claim was refused because it could not be recorded - in which case
     * nothing was given and the player may try again (UltiKits/UltiMail#31). An empty array could not
     * tell the last two apart, and the command reported a refused claim as a success.
     * <p>
     * 领取附件的结果：已领取、没有可领取的物品、或因记录无法写入而被拒绝（未发放任何物品）。
     */
    public static final class ClaimResult {

        /** What happened to the claim. */
        public enum Status {
            /** The claimed flag was written and the attachment handed over. */
            CLAIMED,
            /** Already claimed, no attachment, or an attachment that could not be read. */
            NOTHING_TO_CLAIM,
            /** The claimed flag could not be written, so nothing was handed over. */
            NOT_RECORDED
        }

        private static final ItemStack[] NONE = new ItemStack[0];
        private static final ClaimResult NOTHING = new ClaimResult(Status.NOTHING_TO_CLAIM, NONE);
        private static final ClaimResult REFUSED = new ClaimResult(Status.NOT_RECORDED, NONE);

        private final Status status;
        private final ItemStack[] items;

        private ClaimResult(Status status, ItemStack[] items) {
            this.status = status;
            this.items = items;
        }

        /** The attachment was recorded as claimed and handed over. */
        public static ClaimResult claimed(ItemStack[] items) {
            return new ClaimResult(Status.CLAIMED, items);
        }

        /** There was nothing to claim. */
        public static ClaimResult nothingToClaim() {
            return NOTHING;
        }

        /** The claim could not be recorded; nothing was handed over. */
        public static ClaimResult notRecorded() {
            return REFUSED;
        }

        public Status getStatus() {
            return status;
        }

        /** The items of the claimed mail, as it stored them, or an empty array unless claimed. */
        public ItemStack[] getItems() {
            return items;
        }
    }

    /**
     * Claims a mail's attachment: records it as claimed first, and hands it over only once that
     * record was written.
     * <p>
     * The order is the maintainer's decision of 2026-09-24 for a one-time claim whose record cannot be
     * written - write the record first and refuse the claim when the write fails. The previous order
     * handed the items over first and only logged a failed write, and because {@link #getInbox}
     * re-reads the table on every command the same attachment could then be claimed again at once
     * (UltiKits/UltiMail#31). On a failed write the in-memory flag is restored, nothing is handed over,
     * and the result tells the caller so. The write has its own transaction, so an error before the commit
     * means the claim was not recorded. If only the commit reports an error on MySQL, the items are logged,
     * and every hand-over is logged too, so that a later successful retry can be told from items that are
     * still owed (UltiKits/UltiMail#128). A failed write is caught: the unchecked
     * {@link DataAccessException} the relational backends throw on any SQL error, and a mail that is no
     * longer stored is a failure too (UltiKits/UltiMail#44).
     * <p>
     * Does NOT check for inventory space. What does not fit is stored in the player's own mailbox as an
     * unclaimed mail {@code Returned items}, and the player is told. The result is still {@code CLAIMED},
     * and {@link ClaimResult#getItems()} still names every item of the mail. Only if storage rejects that
     * mail are the items dropped at the player's location, where only this player can pick them up. Call
     * it on the server thread.
     * <p>
     * 先写入「已领取」记录，写入成功后才发放附件；写入失败时拒绝领取，不发放任何物品。背包放不下的部分存入玩家自己的邮箱
     * （一封未领取的「退还的物品」邮件）并提示玩家，结果仍为 {@code CLAIMED}。请在主线程调用。
     *
     * @return the outcome, never null / 结果，不为 null
     */
    public ClaimResult claimAttachment(MailData mail, Player player) {
        if (mail.isClaimed() || mail.getItems() == null || mail.getItems().isEmpty()) {
            return ClaimResult.nothingToClaim();
        }

        ItemStack[] items = deserializeItems(mail.getItems());
        if (items == null || items.length == 0) {
            return ClaimResult.nothingToClaim();
        }

        // The inventory of a player who has left is no longer saved: anything put there is lost.
        if (!player.isConnected()) {
            return ClaimResult.notRecorded();
        }

        String route = routeOf(mail, player);
        HandOver claim = recordOnce(mail, route, "mail.log.claim_failed", MailData::isClaimed,
            MailData::setClaimed, () ->
            logUnconfirmed(mail, "The claim of mail " + route + " may or may not be recorded, and its items were "
                + "not handed over.", "Do not restore the items yet: the player may still claim them.",
                "it is marked as claimed or gone, and no log line on any server that shares this database says "
                    + "that its items were handed over. Restore them only once per mail, even if this line appears "
                    + "again"));
        if (claim == HandOver.ALREADY_DONE) {
            return ClaimResult.nothingToClaim();
        }
        if (claim == HandOver.REFUSED) {
            return ClaimResult.notRecorded();
        }

        // Hand the attachment over through ItemReturns, the single place this module hands items back. It
        // also skips the null and air entries a stored Base64 payload round-trips faithfully -- passing
        // those straight to Inventory#addItem threw out of this method and aborted the whole claim.
        try {
            // Copies: Paper's addItem changes the amount of a stack that fits only in part.
            List<ItemStack> rest = ItemReturns.addToInventory(player, Arrays.stream(items)
                .filter(Objects::nonNull).map(ItemStack::clone).toArray(ItemStack[]::new));
            if (!rest.isEmpty()) {
                keepInMailbox(player, rest);
            }
        } catch (RuntimeException failure) {
            // Some items may have arrived, so the claim must not become repeatable.
            plugin.getLogger().error("The claim of mail " + route + " was recorded, but handing over its items "
                + "failed. Check which items the player received before restoring any: itemsBase64="
                + encodedItems(mail));
            throw failure;
        }
        // Tells an earlier unconfirmed claim that was retried from one whose items are still owed.
        plugin.getLogger().info("The claim of mail " + route + " was recorded and its items were handed over. "
            + "Do not restore them, unless a line about returned items of this player says so.");
        return ClaimResult.claimed(items);
    }

    private static String routeOf(MailData mail, Player player) {
        return mail.getId() + " by " + player.getName() + " (" + player.getUniqueId() + ")";
    }

    /**
     * Writes the flag that lets a mail's items or commands be handed over, in its own transaction
     * (UltiKits/UltiMail#128, #129). The stored mail decides whether that already happened. The flag is set
     * on {@code mail} too, unless the result is {@code REFUSED}.
     *
     * @param whenUnknown logs what was not handed over; called if MySQL can still store the flag later
     */
    private HandOver recordOnce(MailData mail, String route, String failureKey, Predicate<MailData> done,
                                BiConsumer<MailData, Boolean> setDone, Runnable whenUnknown) {
        WriteResult result = changeStored(mail, stored -> {
            boolean first = !done.test(stored);
            setDone.accept(stored, true);
            return first;
        }, failure -> // Without its cause, whose text can list every column value, items and commands included.
            logError(failureKey, Arg.string("error", "mail " + route + ": " + failure.getMessage())));
        if (result == WriteResult.UNKNOWN && !(dataOperator instanceof MysqlDataOperator<?>)) {
            result = lookUp(mail, route, done);
        }
        if (result == WriteResult.UNKNOWN) {
            whenUnknown.run();
        }
        if (result != WriteResult.STORED && result != WriteResult.UNCHANGED) {
            return HandOver.REFUSED;
        }
        setDone.accept(mail, true);
        return result == WriteResult.STORED ? HandOver.GRANTED : HandOver.ALREADY_DONE;
    }

    /**
     * Claims a mail's attachment, returning what was handed over.
     * <p>
     * Kept with its original signature for plugins compiled against an earlier version: this class is
     * advertised to other plugins, and changing the return type would change the method's descriptor.
     * It is {@link #claimAttachment} with the outcome reduced to the items: a claim refused because it
     * could not be recorded returns an empty array and hands nothing over, exactly like a claim with
     * nothing to claim. Call {@link #claimAttachment} to tell the two apart.
     * <p>
     * 保留原签名以兼容按旧版本编译的插件；需要区分「无可领取」与「记录失败被拒绝」时请使用 {@link #claimAttachment}。
     *
     * @return the items handed over, or an empty array / 已发放的物品，或空数组
     */
    public ItemStack[] claimItems(MailData mail, Player player) {
        return claimAttachment(mail, player).getItems();
    }

    /**
     * Execute commands attached to a mail.
     * Supports mixed mode: normal commands run as player, console: prefixed commands run as console.
     * Supports %player% placeholder.
     * <p>
     * The commands are a one-time hand-over like an attachment, so they follow the same decision
     * (UltiKits/UltiMail#31): the executed marker is written <b>before</b> any command runs. When it
     * cannot be written, no command runs and the reader is told, so reading the mail again retries.
     * After a successful write each command runs in its own guard: one that throws, or that the server
     * reports as not run ({@code false}: an unknown command, or one whose handler reported failure), is logged at WARNING,
     * naming the mail and the command, and is not retried - the marker is already written - and it
     * does not stop the commands after it. Before, the marker was written after every command
     * had run, so a failed write or a command that threw part-way ran the earlier commands again on
     * the next read.
     * <p>
     * 附带命令先写入「已执行」标记再执行；标记写入失败则不执行任何命令并提示读者。
     */
    public void executeMailCommands(Player player, MailData mail) {
        List<String> commands = recordCommandsExecuted(player, mail, () -> {});
        if (commands != null) {
            dispatchCommands(player, mail, commands);
        }
    }

    @FunctionalInterface
    private interface GlobalTasks {
        void run(Runnable task);
    }

    /** Keep the timing of the global task independent of the reader check and rollback. */
    private record TickEndScheduler(GlobalTasks global) {}

    /** Paper processes closed connections after global tasks and before tick end (#108). */
    public void dispatchPendingCommands() {
        Runnable task;
        while ((task = pendingCommands.poll()) != null) {
            task.run();
        }
    }

    /**
     * {@link #executeMailCommands}, with the commands run at the end of the next server tick
     * (UltiKits/UltiMail#43). The inbox shows the message before dispatch so that
     * a command opening its own screen can replace the message.
     * <p>
     * Everything that decides whether the commands run is still done in this call, exactly as in
     * {@link #executeMailCommands}: the commands are parsed and the executed marker is written
     * <b>before</b> anything is scheduled, and when it cannot be written nothing is scheduled and the
     * reader is told (UltiKits/UltiMail#31). Only the dispatch loop moves, with its per-command guard and
     * its rejected-command log line unchanged. When the scheduler refuses the task (the module is
     * unloaded, so no server tick is left to run it) no command ran, so the marker is cleared again and
     * the failure logged: the mail's commands run when it is read again, rather than being recorded as
     * run and lost.
     * <p>
     * <b>The task runs on the GLOBAL context, like 6.x's {@code Bukkit.getScheduler().runTask}.
     * A task owned by the reader's ENTITY context ends RETIRED, unrun, when the reader logs off
     * before its tick (7.8.0 {@code Scheduler#entity} javadoc), while the executed marker is
     * already stored — the reward commands would then be recorded as run and never replayed
     * (75 review P2-1). On the global context the tick arrives whatever the reader did.
     * <p>
     * Dispatch requires the original connection, even if the same account has rejoined.
     * On disconnect, clear only the executed marker so later edits survive (UltiMail#78).
     * A failed rollback is logged without promising a retry.
     * <p>
     * 与 {@link #executeMailCommands} 相同，但命令本身推迟到下一个服务器 tick 执行，供在背包点击处理中调用。
     *
     * @param player the reader the commands run for
     * @param mail   the mail whose attached commands are run
     */
    public void executeMailCommandsDeferred(Player player, MailData mail) {
        executeMailCommandsDeferred(player, mail, () -> {});
    }

    /** Also notify the open reader when recording is refused, before returning. */
    public void executeMailCommandsDeferred(Player player, MailData mail, Runnable onRefused) {
        List<String> commands = reserveAndRecordCommands(player, mail, onRefused);
        if (commands == null) {
            return;
        }
        var scheduler = new TickEndScheduler(task ->
            this.scheduler.global().run(() -> pendingCommands.add(task)));
        waitingCommands.put(mail.getId(), new WaitingCommands(player, mail, commands));
        try {
            scheduler.global().run(() -> dispatchIfStillConnected(player, mail, commands));
        } catch (RuntimeException e) {
            waitingCommands.remove(mail.getId());
            try {
                clearCommandMarker(mail);
            } finally {
                releaseMail(mail.getId());
            }
            logError("mail.log.commands_failed", Arg.string("error", String.valueOf(e.getMessage())));
        }
    }

    /**
     * Clears the executed marker of every mail whose commands have not started, so that they run at the next
     * read (UltiKits/UltiMail#131). The module calls this when it stops: storage is still open then, and no
     * later tick runs the commands. Commands that cannot be read again are logged instead.
     */
    public void cancelWaitingCommands() {
        for (String id : List.copyOf(waitingCommands.keySet())) {
            WaitingCommands waiting = waitingCommands.remove(id);
            if (waiting == null) {
                continue;
            }
            String status = "The attached commands of mail " + routeOf(waiting.mail(), waiting.player())
                + " did not run before UltiMail stopped.";
            MailData stored = clearCommandMarker(waiting.mail());
            releaseMail(id);
            if (stored != null && !stored.isDeletedByReceiver()) {
                plugin.getLogger().info(status + " They run when the mail is read again.");
            } else {
                plugin.getLogger().error(status + " Do not run them by hand yet: the player may still read the mail "
                    + "again." + LOOK_AGAIN + ", and run them only if it is marked as executed, deleted by its "
                    + "receiver" + NO_LINE_THAT_THEY_RAN + GSON.toJson(waiting.commands()));
            }
        }
    }

    private List<String> reserveAndRecordCommands(Player player, MailData mail, Runnable onRefused) {
        if (!reserveMail(mail.getId())) {
            if (mail.hasCommands() && !mail.isCommandsExecuted()) {
                messages.send(player, messages.key("mail.commands.not_recorded"));
                onRefused.run();
            }
            return null;
        }
        List<String> commands = null;
        try {
            commands = recordCommandsExecuted(player, mail, onRefused);
            return commands;
        } finally {
            if (commands == null) {
                releaseMail(mail.getId());
            }
        }
    }

    private void dispatchIfStillConnected(Player player, MailData mail, List<String> commands) {
        if (waitingCommands.remove(mail.getId()) == null) {
            return;
        }
        try {
            completeDelivery(player, mail, commands);
        } finally {
            releaseMail(mail.getId());
        }
    }

    private void completeDelivery(Player player, MailData mail, List<String> commands) {
        if (player.isConnected()) {
            dispatchCommands(player, mail, commands);
            return;
        }
        MailData stored = clearCommandMarker(mail);
        if (stored == null) {
            return;
        }
        if (stored.isDeletedByReceiver()) {
            logWarn("mail.log.commands_mail_deleted", Arg.string("mail", String.valueOf(mail.getId())));
        } else {
            logWarn("mail.log.commands_reader_offline",
                Arg.string("player", String.valueOf(player.getName())),
                Arg.string("mail", String.valueOf(mail.getId())));
        }
    }

    /** Returns the stored row after a confirmed reset, or null if the reset could not be confirmed. */
    private MailData clearCommandMarker(MailData mail) {
        AtomicReference<String> error = new AtomicReference<>();
        WriteResult result = writeInTransaction(
            () -> dataOperator.update("commands_executed", false, mail.getId()),
            failure -> error.set(String.valueOf(failure.getMessage())));
        String key = "mail.log.commands_rollback_failed";
        if (result == WriteResult.UNKNOWN && dataOperator instanceof MysqlDataOperator<?>) {
            key = "mail.log.commands_rollback_unconfirmed";
        } else if (result != WriteResult.NOT_STORED) {
            // The single-column update returns no row count, even when the row is gone.
            try {
                MailData stored = dataOperator.getById(mail.getId());
                if (stored != null && !stored.isCommandsExecuted()) {
                    mail.setCommandsExecuted(false);
                    return stored;
                }
                error.set(stored == null ? "mail no longer exists" : "marker still set");
            } catch (RuntimeException e) {
                key = "mail.log.commands_rollback_unconfirmed";
                error.set(String.valueOf(e.getMessage()));
            }
        }
        logError(key, Arg.string("mail", String.valueOf(mail.getId())), Arg.string("error", error.get()));
        return null;
    }

    /**
     * Parses a mail's attached commands and writes the executed marker, before any command runs.
     *
     * @return the commands to run, or {@code null} when there is nothing to run or the marker could not be
     *         written (the failure is logged and, for an unwritable marker, the reader is told)
     */
    private List<String> recordCommandsExecuted(Player player, MailData mail, Runnable onRefused) {
        if (!mail.hasCommands() || mail.isCommandsExecuted()) {
            return null;
        }

        List<String> commands = parseCommands(mail);
        if (commands == null || commands.isEmpty()) {
            return null;
        }

        String route = routeOf(mail, player);
        HandOver run = recordOnce(mail, route, "mail.log.commands_failed", MailData::isCommandsExecuted,
            MailData::setCommandsExecuted, () ->
            plugin.getLogger().error("The attached commands of mail " + route + " may or may not be recorded as "
                + "executed, and none of them ran. Do not run them by hand yet: the player may still read the mail "
                + "again." + LOOK_AGAIN + ", and run them only if it is marked as executed" + NO_LINE_THAT_THEY_RAN
                + GSON.toJson(commands)));
        if (run == HandOver.REFUSED) {
            messages.send(player, messages.key("mail.commands.not_recorded"));
            onRefused.run();
        }
        return run == HandOver.GRANTED ? commands : null;
    }

    private List<String> parseCommands(MailData mail) {
        try {
            return GSON.fromJson(mail.getCommands(), STRING_LIST_TYPE);
        } catch (RuntimeException e) {
            logError("mail.log.commands_failed", Arg.string("error", String.valueOf(e.getMessage())));
            return null;
        }
    }

    /** Runs the commands in order, each in its own guard, once the marker is written. */
    private void dispatchCommands(Player player, MailData mail, List<String> commands) {
        int accepted = 0;
        try {
            for (String command : commands) {
                if (dispatchCommand(player, mail, command)) {
                    accepted++;
                }
            }
        } finally {
            // Tells an earlier unconfirmed marker that was retried from commands that never ran.
            plugin.getLogger().info("Mail " + routeOf(mail, player) + ": " + accepted + " of " + commands.size()
                + " attached commands ran. " + (accepted == commands.size() ? "Do not run them again."
                    : "The warnings above name the others; check them before running any by hand."));
        }
    }

    /** Returns whether the server ran the command; the reason is logged if it did not. */
    private boolean dispatchCommand(Player player, MailData mail, String command) {
        // Everything per command is inside the guard - a null entry from an API caller included - so
        // one bad entry can neither stop the commands after it nor escape after the marker was
        // written.
        String processedCmd = String.valueOf(command);
        try {
            // Replace placeholders
            processedCmd = command.replace("%player%", player.getName());
            // Check if console command
            boolean ran;
            if (processedCmd.toLowerCase().startsWith("console:")) {
                String consoleCmd = processedCmd.substring(8).trim();
                ran = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), consoleCmd);
            } else {
                ran = player.performCommand(processedCmd);
            }
            // The server answers false for an unknown command, or one whose handler reported failure,
            // instead of throwing; it is not retried either, so it is logged the same way. A command
            // that runs and fails without reporting it (a denied permission) answers true.
            if (!ran) {
                logWarn("mail.log.command_rejected",
                    Arg.string("mail", String.valueOf(mail.getId())),
                    Arg.string("command", processedCmd));
            }
            return ran;
        } catch (RuntimeException e) {
            logWarn("mail.log.command_failed",
                Arg.string("mail", String.valueOf(mail.getId())),
                Arg.string("command", processedCmd),
                Arg.string("error", String.valueOf(e.getMessage())));
            return false;
        }
    }

    /**
     * Delete mail (soft delete).
     * <p>
     * Kept with its original signature for plugins compiled against an earlier version; call
     * {@link #recordDeletion} to learn whether the deletion was recorded.
     */
    public void deleteMail(MailData mail, UUID playerUuid) {
        recordDeletion(mail, playerUuid);
    }

    /**
     * Deletes a mail for {@code playerUuid}. System mail has no sender mailbox, so recipient
     * deletion removes the row permanently and is refused while items remain unclaimed.
     * <p>
     * A write the storage cannot make is caught, logged with {@code mail.log.update_failed} and
     * reported as not recorded, and the mail keeps the flags it had, so it is still there and can be
     * deleted again. A failed write is caught: the unchecked {@link DataAccessException} the relational
     * backends throw on any SQL error, which used to escape and abort {@code /mail delete},
     * {@code delall} and {@code delread} part-way (UltiKits/UltiMail#38). A mail that is no longer
     * stored is a failure too: the mail is already gone, which is reported as not recorded rather than
     * special-cased, because every delete path re-reads the inbox in the same command, so this only
     * happens when another writer removes the row between that read and this write (UltiKits/UltiMail#44).
     * <p>
     * 存储无法写入时记录日志并返回「未记录」，邮件保持原状态，不再抛出异常中断命令。
     *
     * @return whether the deletion was recorded / 删除是否已记录
     */
    public boolean recordDeletion(MailData mail, UUID playerUuid) {
        String player = playerUuid.toString();
        if (holdsUnclaimedItems(mail, player)) {
            return false;
        }
        if (!reserveMail(mail.getId())) {
            return false;
        }
        try {
            return deleteReservedMail(mail, player);
        } finally {
            releaseMail(mail.getId());
        }
    }

    private boolean deleteReservedMail(MailData mail, String player) {
        AtomicReference<MailData> latest = new AtomicReference<>();
        WriteResult result = changeStored(mail, stored -> {
            latest.set(stored);
            if (holdsUnclaimedItems(stored, player)) {
                return false;
            }
            stored.setDeletedBySender(stored.isDeletedBySender() || player.equals(stored.getSenderUuid()));
            stored.setDeletedByReceiver(stored.isDeletedByReceiver() || player.equals(stored.getReceiverUuid()));
            return !isUnneeded(stored);
        }, failure -> logError("mail.log.update_failed", Arg.string("error", String.valueOf(failure.getMessage()))));
        MailData stored = latest.get();
        if (result == WriteResult.UNCHANGED && isUnneeded(stored)) {
            String failure = deleteFailure(stored);
            if (failure != null) {
                logError("mail.log.update_failed", Arg.string("error", failure));
                return false;
            }
        } else if (result != WriteResult.STORED) {
            return false;
        }
        mail.setDeletedBySender(stored.isDeletedBySender());
        mail.setDeletedByReceiver(stored.isDeletedByReceiver());
        mail.setCommandsExecuted(stored.isCommandsExecuted());
        return true;
    }

    /** Whether {@code player}'s deletion would lose items: a sender's own mailbox does not show them. */
    private static boolean holdsUnclaimedItems(MailData mail, String player) {
        return mail.hasItems() && !mail.isClaimed()
            && (isSystemMail(mail) || player.equals(mail.getReceiverUuid()));
    }

    /** Whether no mailbox shows the mail any more, so that its row can go. */
    private static boolean isUnneeded(MailData mail) {
        return (isSystemMail(mail) || mail.isDeletedBySender()) && mail.isDeletedByReceiver();
    }

    /** Whether no player sent the mail, so that no sender has to delete it (UltiKits/UltiMail#137). */
    private static boolean isSystemMail(MailData mail) {
        return mail.getSenderUuid() == null || LEGACY_SYSTEM_SENDER.equals(mail.getSenderUuid());
    }

    /**
     * Removes a mail for good and returns {@code null}, or the failure's message instead of throwing.
     */
    private String deleteFailure(MailData mail) {
        try {
            if (dataOperator.query().where("id").eq(mail.getId()).delete() == 0) {
                return "no stored mail with id " + mail.getId() + " to delete";
            }
            return null;
        } catch (DataAccessException e) {
            return String.valueOf(e.getMessage());
        }
    }

    /**
     * What a batch delete did: how many mails it deleted, and how many it could not record.
     */
    public static final class DeleteResult {
        private final int deleted;
        private final int notRecorded;
        private final int kept;

        public DeleteResult(int deleted, int notRecorded) {
            this(deleted, notRecorded, 0);
        }

        /** @param kept the number of mails left alone because their attachments are unclaimed */
        public DeleteResult(int deleted, int notRecorded, int kept) {
            this.deleted = deleted;
            this.notRecorded = notRecorded;
            this.kept = kept;
        }

        /** @return the number of mails deleted */
        public int getDeleted() {
            return deleted;
        }

        /** @return the number of mails whose deletion could not be recorded; they are still there */
        public int getNotRecorded() {
            return notRecorded;
        }

        /** @return the number of mails left alone because their attachments are unclaimed */
        public int getKept() {
            return kept;
        }
    }

    /**
     * Delete all mails for a player (receiver side).
     *
     * @return number of mails deleted
     */
    public int deleteAllByReceiver(UUID playerUuid) {
        return deleteAllFromInbox(playerUuid).getDeleted();
    }

    /**
     * Deletes every inbox mail of a player that has no unclaimed attachment.
     *
     * @return how many were deleted, could not be recorded and were kept
     */
    public DeleteResult deleteAllFromInbox(UUID playerUuid) {
        return deleteFromInbox(playerUuid, false);
    }

    /**
     * Delete all read mails for a player (receiver side).
     *
     * @return number of mails deleted
     */
    public int deleteReadByReceiver(UUID playerUuid) {
        return deleteReadFromInbox(playerUuid).getDeleted();
    }

    /**
     * Deletes every read inbox mail of a player that has no unclaimed attachment.
     *
     * @return how many were deleted, could not be recorded and were kept
     */
    public DeleteResult deleteReadFromInbox(UUID playerUuid) {
        return deleteFromInbox(playerUuid, true);
    }

    private DeleteResult deleteFromInbox(UUID playerUuid, boolean readOnly) {
        List<MailData> mails = getInbox(playerUuid);
        int deleted = 0;
        int notRecorded = 0;
        int kept = 0;

        for (MailData mail : mails) {
            if (readOnly && !mail.isRead()) {
                continue;
            }
            // Skip if has unclaimed items
            if (mail.hasItems() && !mail.isClaimed()) {
                kept++;
                continue;
            }
            if (recordDeletion(mail, playerUuid)) {
                deleted++;
            } else {
                notRecorded++;
            }
        }

        return new DeleteResult(deleted, notRecorded, kept);
    }

    /**
     * Get mail by ID.
     */
    public MailData getMail(String id) {
        return dataOperator.getById(id);
    }

    /**
     * Internal method for sending mail programmatically without player sender.
     * Used by GameMailService integration for cross-module mail.
     * <p>
     * A receiver who is neither online nor cached by the server is looked up on the calling thread, which can wait
     * for the network.
     *
     * @param senderUuid Sender UUID (can be null for system mail)
     * @param senderName Sender name
     * @param receiverName Receiver name
     * @param subject Mail subject
     * @param content Mail content
     * @param items Attached items (can be null)
     * @return true if the mail is stored, false if it is not
     * @throws DataAccessException if storage could not confirm whether the mail was stored; callers must
     *     neither refund nor retry before checking the mail named in the server log
     */
    public boolean sendMailInternal(UUID senderUuid, String senderName, String receiverName,
                                    String subject, String content, ItemStack[] items) {
        // Get receiver UUID (may be offline)
        String receiverUuid = getPlayerUuid(receiverName);
        if (receiverUuid == null) {
            return false;
        }

        // Create mail data
        MailData mail;
        try {
            mail = createMailData(senderUuid != null ? senderUuid.toString() : null, senderName,
                receiverUuid, receiverName, subject, content, items, null);
        } catch (AttachmentPreparationFailure failure) {
            // No player to tell: serializeItems already logged the reason when the payload failed,
            // and the caller (GameMailService) keeps its items. Same silence as 6.x.
            return false;
        }

        if (!storeMail(mail)) {
            return false;
        }

        // Notify receiver if online
        notifyReceiver(receiverName, senderName);

        return true;
    }

    /**
     * Check if player is on send cooldown.
     */
    private boolean isOnCooldown(UUID playerUuid) {
        Long lastSend = sendCooldowns.get(playerUuid);
        if (lastSend == null) {
            return false;
        }
        return clock.millis() - lastSend < config.getSendCooldown() * 1000L;
    }

    /**
     * Finds the player a mail is addressed to and continues with their UUID on the server thread. Call it there.
     * <p>
     * An online or cached name is handled before this method returns. Any other name can need a network request, so
     * a worker looks it up (UltiKits/UltiMail#136). Later calls for the same sender wait for it: the sends of one
     * player continue in the order they were made. If the name is not found, or the module stops first, the sender
     * is told and {@code next} is not called. If the sender leaves first, it is not called either.
     *
     * @param sender the player who sends the mail
     * @param name   the receiver's name
     * @param next   continues the send; nothing may be taken from the sender before it runs
     */
    public void resolveReceiver(Player sender, String name, Consumer<UUID> next) {
        resolve(sender, new ReceiverLookup(name, next, null));
    }

    /**
     * {@link #resolveReceiver(Player, String, Consumer)} that hands the reason for a receiver that was not found
     * to {@code refused} instead of the sender's chat.
     */
    public void resolveReceiver(Player sender, String name, Consumer<UUID> next, Consumer<Text> refused) {
        resolve(sender, new ReceiverLookup(name, next, refused));
    }

    private void resolve(Player sender, ReceiverLookup lookup) {
        String name = lookup.name();
        Deque<ReceiverLookup> earlier = receiverLookups.get(sender);
        if (earlier != null) {
            earlier.add(lookup);
            return;
        }
        Player online = Bukkit.getPlayerExact(name);
        OfflinePlayer known = online != null ? online : Bukkit.getOfflinePlayerIfCached(name);
        if (known != null) {
            continueSend(sender, lookup, knownUuid(known));
            return;
        }
        receiverLookups.put(sender, new ArrayDeque<>(List.of(lookup)));
        startLookup(sender, lookup);
    }

    private void startLookup(Player sender, ReceiverLookup lookup) {
        if (lookup.refused() == null) {
            messages.send(sender, messages.key("mail.send.looking_up"), Arg.string("player", lookup.name()));
        }
        scheduler.async().run(() -> {
            Runnable answer;
            try {
                String uuid = getPlayerUuid(lookup.name());
                answer = () -> continueSend(sender, lookup, uuid);
            } catch (RuntimeException failure) {
                plugin.getLogger().error(failure, "Looking up the player " + lookup.name() + " failed");
                answer = () -> refuse(sender, lookup, Text.of(messages.key("mail.send.lookup_failed"),
                    Arg.string("player", lookup.name())));
            }
            Runnable next = answer;
            try {
                scheduler.global().run(() -> finishLookup(sender, lookup, next));
            } catch (RejectedExecutionException stopped) {
                // The module stopped, and cancelReceiverLookups has told the sender.
                return;
            }
        });
    }

    private void finishLookup(Player sender, ReceiverLookup lookup, Runnable answer) {
        Deque<ReceiverLookup> waiting = receiverLookups.get(sender);
        if (waiting == null || waiting.peek() != lookup) {
            return;
        }
        if (Bukkit.getPlayer(sender.getUniqueId()) != sender) {
            receiverLookups.remove(sender);
            return;
        }
        waiting.remove();
        try {
            answer.run();
        } finally {
            if (waiting.isEmpty()) {
                receiverLookups.remove(sender);
            } else {
                startLookup(sender, waiting.peek());
            }
        }
    }

    private void continueSend(Player sender, ReceiverLookup lookup, String uuid) {
        if (uuid == null) {
            refuse(sender, lookup, Text.of(messages.key("mail.send.player_not_found"),
                Arg.string("player", lookup.name())));
        } else {
            lookup.next().accept(UUID.fromString(uuid));
        }
    }

    private void refuse(Player sender, ReceiverLookup lookup, Text reason) {
        if (lookup.refused() == null) {
            messages.send(sender, reason);
        } else {
            lookup.refused().accept(reason);
        }
    }

    /** Ends every send that waits for its receiver, and tells its sender. The module calls this when it stops. */
    public void cancelReceiverLookups() {
        Map<Player, Deque<ReceiverLookup>> cancelled = new IdentityHashMap<>(receiverLookups);
        receiverLookups.clear();
        cancelled.forEach((sender, waiting) ->
            waiting.forEach(lookup -> refuse(sender, lookup, Text.of(messages.key("mail.send.cancelled")))));
    }

    /** Begins a send that asks for the mail's text, so that {@link #cancelOpenSends()} can end it. */
    public void beginSend(Conversation send) {
        openSends.add(send);
        send.addConversationAbandonedListener(ended -> openSends.remove(send));
        send.begin();
    }

    /**
     * Ends every send that still waits for its text, which returns its attachment. The module calls this when it
     * stops: a server stop disconnects the players only after the framework and the storage are closed.
     */
    public void cancelOpenSends() {
        List.copyOf(openSends).forEach(Conversation::abandon);
    }

    /**
     * Get player UUID by name (handles offline players). For a name that is not cached this can wait for the network.
     */
    private String getPlayerUuid(String name) {
        // Check online first
        Player player = Bukkit.getPlayerExact(name);
        if (player != null) {
            return player.getUniqueId().toString();
        }

        // Check offline
        @SuppressWarnings("deprecation")
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return knownUuid(offline);
    }

    private static String knownUuid(OfflinePlayer player) {
        return player.hasPlayedBefore() || player.isOnline() ? player.getUniqueId().toString() : null;
    }

    /**
     * Serialize ItemStack array to Base64.
     * <p>
     * The module's own {@code BukkitObjectOutputStream} format is unchanged from 6.x, and
     * {@code LegacyMailPaperIT} proves a payload written by the released 6.x UltiMail on Paper
     * 1.21.11 reads back item-for-item (type, count, name/lore, enchantments, damage, PDC, book,
     * shulker contents) on Paper 26.3. What 7.x WRITES is not promised to be readable by 6.x: a
     * stack serialised by a newer server carries its data version, which older servers reject —
     * back up before upgrading, and restore that backup to roll back (75 review P1-3).
     */
    private String serializeItems(ItemStack[] items) {
        try {
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
            BukkitObjectOutputStream dataOutput = new BukkitObjectOutputStream(outputStream);

            dataOutput.writeInt(items.length);
            for (ItemStack item : items) {
                dataOutput.writeObject(item);
            }
            dataOutput.close();

            return Base64Coder.encodeLines(outputStream.toByteArray());
        } catch (Exception e) {
            logWarn("mail.log.serialize_failed", Arg.string("error", String.valueOf(e.getMessage())));
            throw new AttachmentPreparationFailure(AttachmentIssue.SERIALIZATION, e);
        }
    }

    /**
     * Deserialize ItemStack array from Base64.
     */
    private ItemStack[] deserializeItems(String data) {
        try {
            ByteArrayInputStream inputStream = new ByteArrayInputStream(Base64Coder.decodeLines(data));
            BukkitObjectInputStream dataInput = new BukkitObjectInputStream(inputStream);

            int length = dataInput.readInt();
            ItemStack[] items = new ItemStack[length];
            for (int i = 0; i < length; i++) {
                items[i] = (ItemStack) dataInput.readObject();
            }
            dataInput.close();

            return items;
        } catch (Exception e) {
            logWarn("mail.log.deserialize_failed", Arg.string("error", String.valueOf(e.getMessage())));
            return new ItemStack[0];
        }
    }

    /**
     * Sends a rendered catalogue line with {@code sendRawMessage} (delivers inside conversations).
     * Paper 26.3's {@code Player#sendRawMessage} takes a legacy string, so the rendered component
     * is serialised with the section-code serialiser; the colours still show, as with the 6.x
     * {@code ChatColor.RED + ...} strings this replaces.
     */
    private void sendRaw(Player player, String key, Arg... args) {
        sendRaw(player, Text.of(messages.key(key), args));
    }

    private void sendRaw(Player player, Text text) {
        player.sendRawMessage(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
            .legacySection().serialize(messages.render(text, player)));
    }

    private void logError(String key, Arg... args) {
        plugin.getLogger().error(renderLog(key, args));
    }

    private void logWarn(String key, Arg... args) {
        plugin.getLogger().warn(renderLog(key, args));
    }

    /** Renders a console-log catalogue line to plain text in the fallback language. */
    private String renderLog(String key, Arg... args) {
        return PlainTextComponentSerializer.plainText()
            .serialize(messages.render(messages.key(key), Audience.empty(), args));
    }

}
