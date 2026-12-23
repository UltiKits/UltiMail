package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.Query;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import org.bukkit.Bukkit;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * UltiKits/UltiMail#43: a mail's attached commands, when the mail is clicked in the mailbox, run on the
 * tick after the click instead of inside the {@code InventoryClickEvent} handler.
 * <p>
 * Since UltiTools-Reborn#541 a module command body runs at the moment it is dispatched, so an attached
 * command that opens or closes an inventory ({@code /kits}, another module's menu) would otherwise run inside
 * the click, which Paper does not allow. The executed marker is still written first, in the click, exactly as
 * {@code executeMailCommands} does (UltiKits/UltiMail#31); only the dispatch loop moves.
 */
@DisplayName("MailService#executeMailCommandsDeferred (UltiKits/UltiMail#43)")
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class MailServiceDeferredCommandsTest {

    private UltiToolsPlugin plugin;
    private MailService service;
    private DataOperator<MailData> operator;
    private PluginLogger logger;
    private Player reader;
    private BukkitScheduler scheduler;
    private MockedStatic<Bukkit> bukkit;
    private ConsoleCommandSender console;
    private com.ultikits.plugins.mail.utils.TestScheduler testScheduler;
    private final java.util.List<Runnable> deferred = new java.util.ArrayList<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        plugin = TestHelper.mockUltiToolsPlugin();
        logger = plugin.getLogger();
        operator = mock(DataOperator.class);
        TestHelper.runTransactions(operator);
        when(plugin.getDataOperator(MailData.class)).thenReturn(operator);
        when(operator.updateCounted(any(MailData.class))).thenReturn(1);
        reader = mock(Player.class);
        when(reader.getName()).thenReturn("Reader");
        when(reader.getUniqueId()).thenReturn(UUID.randomUUID());
        when(reader.isConnected()).thenReturn(true);
        scheduler = mock(BukkitScheduler.class);
        console = mock(ConsoleCommandSender.class);
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getScheduler).thenReturn(scheduler);
        bukkit.when(Bukkit::getConsoleSender).thenReturn(console);
        service = new MailService();
        TestHelper.injectField(service, "plugin", plugin);
        TestHelper.injectField(service, "config", new MailConfig());
        TestHelper.injectField(service, "dataOperator", operator);
        TestHelper.injectField(service, "messages",
                com.ultikits.plugins.mail.utils.TestMessages.keysOnly());
        testScheduler = new com.ultikits.plugins.mail.utils.TestScheduler();
        testScheduler.entityOverride = deferred::add;
        testScheduler.globalOverride = deferred::add;
        TestHelper.injectField(service, "scheduler", testScheduler);
        TestHelper.injectField(service, "clock", java.time.Clock.systemUTC());
    }

    @AfterEach
    void tearDown() {
        bukkit.close();
        TestHelper.cleanupMocks();
    }

    private static MailData mailWith(String commandsJson) {
        MailData mail = new MailData();
        mail.setId("mail-1");
        mail.setCommands(commandsJson);
        return mail;
    }

    /** The task the service deferred through the injected 7.x scheduler, or a failure if it deferred none. */
    private Runnable scheduledTask() {
        org.assertj.core.api.Assertions.assertThat(deferred).as("deferred tasks").hasSize(1);
        Runnable globalTask = deferred.removeFirst();
        return () -> {
            globalTask.run();
            service.dispatchPendingCommands();
        };
    }

    @Test
    void disconnectProcessedAfterGlobalTaskPreventsBothCommands() {
        MailData mail = mailWith("[\"console:reward %player%\",\"reward\"]");
        when(reader.isOnline()).thenReturn(true);
        when(reader.isConnected()).thenReturn(true);
        when(operator.getById(mail.getId())).thenReturn(mailWith("[]"));
        service.executeMailCommandsDeferred(reader, mail);

        deferred.removeFirst().run();
        verify(reader, never()).performCommand(anyString());
        bukkit.verify(() -> Bukkit.dispatchCommand(any(), anyString()), never());
        assertThat(mail.isCommandsExecuted()).isTrue();

        // Paper processes the closed connection between the global task and tick end.
        when(reader.isOnline()).thenReturn(false);
        when(reader.isConnected()).thenReturn(false);
        service.dispatchPendingCommands();
        verify(reader, never()).performCommand(anyString());
        bukkit.verify(() -> Bukkit.dispatchCommand(any(), anyString()), never());
        assertThat(mail.isCommandsExecuted()).isFalse();
    }

    @Test
    void laterDeletionSurvivesRollback() {
        MailData mail = mailWith("[\"reward\"]");
        MailData stored = mailWith(mail.getCommands());
        when(operator.updateCounted(mail)).thenAnswer(inv -> {
            stored.setDeletedByReceiver(mail.isDeletedByReceiver());
            stored.setCommandsExecuted(mail.isCommandsExecuted());
            return 1;
        });
        doAnswer(inv -> {
            stored.setCommandsExecuted(false);
            return null;
        }).when(operator).update("commands_executed", false, mail.getId());
        when(operator.getById(mail.getId())).thenReturn(stored);

        service.executeMailCommandsDeferred(reader, mail);
        stored.setDeletedByReceiver(true);
        when(reader.isConnected()).thenReturn(false);
        scheduledTask().run();

        assertThat(stored.isDeletedByReceiver()).as("later deletion survives rollback").isTrue();
        assertThat(stored.isCommandsExecuted()).isFalse();
        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
        verify(logger).warn(contains("mail.log.commands_mail_deleted"));
    }

    @Test
    void replacementSessionDoesNotReceiveCommands() {
        MailData mail = mailWith("[\"console:reward %player%\",\"reward\"]");
        when(operator.getById(mail.getId())).thenReturn(mailWith(mail.getCommands()));
        service.executeMailCommandsDeferred(reader, mail);
        // Paper still finds the UUID online, but the clicking connection is gone.
        when(reader.isOnline()).thenReturn(true);
        when(reader.isConnected()).thenReturn(false);
        scheduledTask().run();

        verify(reader, never()).performCommand(anyString());
        bukkit.verify(() -> Bukkit.dispatchCommand(any(), anyString()), never());
        assertThat(mail.isCommandsExecuted()).isFalse();
    }

    @Test
    void failedReadBackLeavesRollbackUnconfirmed() {
        MailData mail = mailWith("[\"reward\"]");
        service.executeMailCommandsDeferred(reader, mail);
        MailData stored = mailWith(mail.getCommands());
        stored.setCommandsExecuted(mail.isCommandsExecuted());
        doAnswer(inv -> {
            stored.setCommandsExecuted(inv.getArgument(1));
            return null;
        }).when(operator).update("commands_executed", false, mail.getId());
        when(operator.getById(mail.getId())).thenThrow(new DataAccessException("read failed"));
        when(reader.isConnected()).thenReturn(false);

        scheduledTask().run();

        assertThat(stored.isCommandsExecuted()).isFalse();
        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
        verify(logger, never()).error(contains("mail.log.commands_rollback_failed"));
        verify(logger).error(contains("mail.log.commands_rollback_unconfirmed"));
    }

    @Test
    void failedRollbackDoesNotPromiseRetry() {
        MailData mail = mailWith("[\"reward\"]");
        MailData stored = mailWith(mail.getCommands());
        when(operator.updateCounted(mail)).thenAnswer(inv -> {
            stored.setCommandsExecuted(mail.isCommandsExecuted());
            return 1;
        });
        when(operator.getById(mail.getId())).thenReturn(stored);
        service.executeMailCommandsDeferred(reader, mail);
        when(reader.isConnected()).thenReturn(false);
        when(reader.isOnline()).thenReturn(false);
        // The original rollback used the full-row write after recording the marker.
        doThrow(new DataAccessException("write failed")).when(operator).updateCounted(mail);
        doThrow(new DataAccessException("write failed")).when(operator)
                .update("commands_executed", false, mail.getId());
        scheduledTask().run();

        assertThat(stored.isCommandsExecuted()).as("failed rollback keeps the stored marker").isTrue();
        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
        verify(logger).error(contains("mail.log.commands_rollback_failed"));
        verify(operator).update("commands_executed", false, mail.getId());
    }

    @Test
    @DisplayName("the marker is written in the call, no command runs until the scheduled task runs, then each runs once")
    void recordsFirstThenDispatchesInTheTask() throws Exception {
        MailData mail = mailWith("[\"give %player% diamond 1\"]");

        service.executeMailCommandsDeferred(reader, mail);

        assertThat(mail.isCommandsExecuted()).isTrue();
        verify(operator).updateCounted(mail);
        verify(reader, never()).performCommand(anyString());

        scheduledTask().run();

        verify(reader, times(1)).performCommand("give Reader diamond 1");
    }

    @Test
    @DisplayName("player and console commands run in their written order, console: prefix and %player% handled as before")
    void keepsOrderAndPlaceholders() throws Exception {
        List<String> order = new ArrayList<>();
        when(reader.performCommand(anyString())).thenAnswer(inv -> {
            order.add("player:" + inv.getArgument(0));
            return true;
        });
        bukkit.when(() -> Bukkit.dispatchCommand(any(), anyString())).thenAnswer(inv -> {
            assertThat((Object) inv.getArgument(0)).isSameAs(console);
            order.add("console:" + inv.getArgument(1));
            return true;
        });
        MailData mail = mailWith("[\"a %player%\",\"console:b %player%\",\"c\"]");

        service.executeMailCommandsDeferred(reader, mail);
        assertThat(order).as("nothing before the task").isEmpty();
        scheduledTask().run();

        assertThat(order).containsExactly("player:a Reader", "console:b Reader", "player:c");
    }

    @Test
    @DisplayName("a refused marker write runs nothing and schedules nothing, so reading the mail again retries")
    void refusedWriteSchedulesNothing() throws Exception {
        doThrow(new DataAccessException("connection lost")).when(operator).updateCounted(any(MailData.class));
        MailData mail = mailWith("[\"give %player% diamond 1\"]");

        service.executeMailCommandsDeferred(reader, mail);

        assertThat(mail.isCommandsExecuted()).isFalse();
        assertThat(deferred).isEmpty();
        verify(reader, never()).performCommand(anyString());
        verify(reader).sendMessage(contains("[mail.commands.not_recorded]"));
    }

    @Test
    @DisplayName("a stored row that is gone (no row matched the write) schedules nothing and runs nothing, like a refused write (UltiMail#44)")
    void goneRowSchedulesNothing() throws Exception {
        when(operator.updateCounted(any(MailData.class))).thenReturn(0);
        MailData mail = mailWith("[\"give %player% diamond 1\"]");

        service.executeMailCommandsDeferred(reader, mail);

        assertThat(mail.isCommandsExecuted()).isFalse();
        assertThat(deferred).isEmpty();
        verify(reader, never()).performCommand(anyString());
        verify(reader).sendMessage(contains("[mail.commands.not_recorded]"));
    }

    @Test
    @DisplayName("a command the server reports as not run is logged inside the task, naming the mail and the command, and the next still runs")
    void rejectedCommandIsLoggedAndTheRestRun() throws Exception {
        when(reader.performCommand("unknown")).thenReturn(false);
        when(reader.performCommand("next")).thenReturn(true);
        MailData mail = mailWith("[\"unknown\",\"next\"]");

        service.executeMailCommandsDeferred(reader, mail);
        verify(logger, never()).warn(contains("mail.log.command_rejected"));
        scheduledTask().run();

        verify(logger).warn(contains("mail.log.command_rejected"));
        verify(reader).performCommand("next");
    }

    @Test
    @DisplayName("a command that throws is logged and does not stop the commands after it")
    void throwingCommandDoesNotStopTheRest() throws Exception {
        when(reader.performCommand("boom")).thenThrow(new IllegalStateException("handler failed"));
        when(reader.performCommand("after")).thenReturn(true);
        MailData mail = mailWith("[\"boom\",\"after\"]");

        service.executeMailCommandsDeferred(reader, mail);
        scheduledTask().run();

        verify(logger).warn(contains("mail.log.command_failed"));
        verify(reader).performCommand("after");
    }

    @Test
    @DisplayName("The reader disconnects before the next tick: no command runs, the marker is cleared in memory and in storage, and the next read runs them once (UltiMail#76)")
    void quitBeforeTheDeferredTickRollsBackTheMarker() {
        bukkit.when(() -> Bukkit.dispatchCommand(any(), anyString())).thenReturn(true);
        List<Boolean> storedFlags = new ArrayList<>();
        when(operator.updateCounted(any(MailData.class))).thenAnswer(inv -> {
            storedFlags.add(((MailData) inv.getArgument(0)).isCommandsExecuted());
            return 1;
        });
        doAnswer(inv -> {
            storedFlags.add(inv.getArgument(1));
            return null;
        }).when(operator).update("commands_executed", false, "mail-1");
        when(operator.getById("mail-1")).thenReturn(mailWith("[]"));
        MailData mail = mailWith("[\"console:reward %player%\",\"give %player% diamond 1\"]");

        service.executeMailCommandsDeferred(reader, mail);
        assertThat(storedFlags).as("the marker is written before the task").containsExactly(true);

        // The reader logs off before the next tick; the global lane still runs the task.
        when(reader.isConnected()).thenReturn(false);
        scheduledTask().run();

        bukkit.verify(() -> Bukkit.dispatchCommand(any(), anyString()), never());
        verify(reader, never()).performCommand(anyString());
        assertThat(mail.isCommandsExecuted()).as("in memory").isFalse();
        assertThat(storedFlags).as("the cleared marker is written back").containsExactly(true, false);
        verify(logger).warn(contains("mail.log.commands_reader_offline"));

        // The reader comes back and opens the mail again: the commands run, once.
        when(reader.isConnected()).thenReturn(true);
        service.executeMailCommandsDeferred(reader, mail);
        scheduledTask().run();

        bukkit.verify(() -> Bukkit.dispatchCommand(console, "reward Reader"), times(1));
        verify(reader, times(1)).performCommand("give Reader diamond 1");
        assertThat(mail.isCommandsExecuted()).isTrue();
        assertThat(storedFlags).containsExactly(true, false, true);
    }

    @Test
    @DisplayName("an online reader gets each command exactly once and the marker is not touched again by the task (UltiMail#76 control)")
    void onlineReaderRunsOnceWithoutRollback() {
        bukkit.when(() -> Bukkit.dispatchCommand(any(), anyString())).thenReturn(true);
        MailData mail = mailWith("[\"console:reward %player%\",\"give %player% diamond 1\"]");

        service.executeMailCommandsDeferred(reader, mail);
        scheduledTask().run();
        // A second click on the same mail object finds the marker set and schedules nothing.
        service.executeMailCommandsDeferred(reader, mail);

        assertThat(deferred).isEmpty();
        bukkit.verify(() -> Bukkit.dispatchCommand(console, "reward Reader"), times(1));
        verify(reader, times(1)).performCommand("give Reader diamond 1");
        verify(operator, times(1)).updateCounted(mail);
        assertThat(mail.isCommandsExecuted()).isTrue();
        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
    }

    @Test
    @DisplayName("a failed write-back of the cleared marker is logged; nothing runs (UltiMail#76)")
    void offlineRollbackWriteFailureIsLogged() {
        MailData mail = mailWith("[\"give %player% diamond 1\"]");
        service.executeMailCommandsDeferred(reader, mail);
        when(reader.isConnected()).thenReturn(false);

        scheduledTask().run();

        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
        verify(reader, never()).performCommand(anyString());
        verify(logger).error(contains("mail.log.commands_rollback_failed"));
    }

    @Test
    @DisplayName("a task the scheduler refuses is not claimed as run: the marker is cleared, the failure logged, and nothing ran")
    void refusedSchedulingClearsTheMarker() throws Exception {
        java.util.function.Consumer<Runnable> refusing = task -> {
            throw new IllegalPluginAccessException("Plugin attempted to register task while disabled");
        };
        when(operator.getById("mail-1")).thenReturn(mailWith("[]"));
        testScheduler.entityOverride = refusing;
        testScheduler.globalOverride = refusing;
        MailData mail = mailWith("[\"give %player% diamond 1\"]");

        service.executeMailCommandsDeferred(reader, mail);

        assertThat(mail.isCommandsExecuted()).as("a later read must be able to run the commands").isFalse();
        verify(logger).error(contains("mail.log.commands_failed"));
        verify(reader, never()).performCommand(anyString());
        verify(operator).updateCounted(mail);
        verify(operator).update("commands_executed", false, mail.getId());
    }

    @Test
    @DisplayName("nothing is scheduled for a mail without commands, with an empty list, or whose commands already ran")
    void nothingToRunSchedulesNothing() throws Exception {
        MailData none = mailWith(null);
        MailData empty = mailWith("[]");
        MailData done = mailWith("[\"x\"]");
        done.setCommandsExecuted(true);

        service.executeMailCommandsDeferred(reader, none);
        service.executeMailCommandsDeferred(reader, empty);
        service.executeMailCommandsDeferred(reader, done);

        assertThat(deferred).isEmpty();
        verify(operator, never()).updateCounted(any(MailData.class));
    }

    @Test
    @DisplayName("control: executeMailCommands, the typed /mail read path, still runs the commands in the call itself")
    void typedPathStillRunsInline() throws Exception {
        when(reader.performCommand(anyString())).thenReturn(true);
        MailData mail = mailWith("[\"give %player% diamond 1\"]");

        service.executeMailCommands(reader, mail);

        verify(reader).performCommand("give Reader diamond 1");
        assertThat(deferred).isEmpty();
    }

    private MailExpiryService expiry() throws Exception {
        MailConfig config = new MailConfig();
        config.setExpiryRetentionDays(1);
        MailExpiryService expiry = new MailExpiryService(plugin, config, java.time.Clock.systemUTC());
        TestHelper.injectField(expiry, "mailService", service);
        return expiry;
    }

    private MailData oldReward() {
        MailData mail = mailWith("[\"reward\"]");
        mail.setSentTime(1);
        mail.setRead(true);
        return mail;
    }

    @Test
    void expiryDuringRollback() throws Exception {
        MailData mail = oldReward();
        MailData snapshot = oldReward();
        snapshot.setCommandsExecuted(true);
        when(operator.getAll()).thenReturn(List.of(snapshot));
        service.executeMailCommandsDeferred(reader, mail);
        assertThat(mail.isCommandsExecuted()).isTrue();
        when(operator.getById(mail.getId())).thenReturn(snapshot);
        clearInvocations(operator);
        when(reader.isConnected()).thenReturn(false);
        expiry().purgeExpiredMail();
        verify(operator, never()).getById(mail.getId());
        when(operator.getById(mail.getId())).thenReturn(oldReward());
        scheduledTask().run();

        verify(operator, never()).delById(mail.getId());
        assertThat(mail.isCommandsExecuted()).isFalse();

        when(reader.isConnected()).thenReturn(true);
        service.executeMailCommandsDeferred(reader, mail);
        scheduledTask().run();
        verify(reader).performCommand("reward");
        when(operator.getById(mail.getId())).thenReturn(mail);
        expiry().purgeExpiredMail();
        verify(operator).delById(mail.getId());
    }

    @Test
    void expiryAfterSnapshot() throws Exception {
        MailData mail = oldReward();
        service.executeMailCommandsDeferred(reader, mail);
        when(reader.isConnected()).thenReturn(false);
        when(operator.getById(mail.getId())).thenReturn(oldReward());
        when(operator.getAll()).thenAnswer(inv -> {
            MailData snapshot = oldReward();
            snapshot.setCommandsExecuted(mail.isCommandsExecuted());
            scheduledTask().run();
            return List.of(snapshot);
        });
        expiry().purgeExpiredMail();
        assertThat(mail.isCommandsExecuted()).isFalse();
        verify(operator, never()).delById(mail.getId());
    }

    @Test
    void retryDuringExpiryRefreshTellsReaderToTryAgain() throws Exception {
        MailData snapshot = oldReward();
        snapshot.setCommandsExecuted(true);
        MailData rolledBack = oldReward();
        when(operator.getAll()).thenReturn(List.of(snapshot));
        when(operator.getById(snapshot.getId())).thenAnswer(inv -> {
            // A fresh mailbox click arrives while expiry checks its stale snapshot.
            service.executeMailCommandsDeferred(reader, rolledBack);
            return rolledBack;
        });

        expiry().purgeExpiredMail();

        verify(reader).sendMessage(contains("[mail.commands.not_recorded]"));
        assertThat(deferred).isEmpty();
        verify(operator, never()).delById(snapshot.getId());
        doReturn(oldReward()).when(operator).getById(snapshot.getId());
        service.executeMailCommandsDeferred(reader, rolledBack);
        scheduledTask().run();
        verify(reader).performCommand("reward");
    }

    @Test
    @SuppressWarnings("unchecked")
    void senderRetryPreservesRolledBackReward() {
        UUID sender = UUID.randomUUID();
        MailData stored = oldReward();
        stored.setSenderUuid(sender.toString());
        stored.setReceiverUuid(UUID.randomUUID().toString());
        when(operator.getById(stored.getId())).thenReturn(stored);
        when(operator.updateCounted(any(MailData.class))).thenAnswer(inv -> {
            MailData row = inv.getArgument(0);
            stored.setCommandsExecuted(row.isCommandsExecuted());
            stored.setDeletedBySender(row.isDeletedBySender());
            return 1;
        });
        doAnswer(inv -> {
            stored.setCommandsExecuted(false);
            return null;
        }).when(operator).update("commands_executed", false, stored.getId());

        service.executeMailCommandsDeferred(reader, oldReward());
        MailData copy = oldReward();
        copy.setSenderUuid(stored.getSenderUuid());
        copy.setReceiverUuid(stored.getReceiverUuid());
        copy.setCommandsExecuted(stored.isCommandsExecuted());
        Query<MailData> query = mock(Query.class, RETURNS_SELF);
        when(operator.query()).thenReturn(query);
        when(query.list()).thenReturn(List.of(copy));
        MailData sent = service.getSentMails(sender).getFirst();
        assertThat(sent.isCommandsExecuted()).isTrue();
        assertThat(service.recordDeletion(sent, sender)).isFalse();

        when(reader.isConnected()).thenReturn(false);
        scheduledTask().run();
        assertThat(stored.isCommandsExecuted()).isFalse();
        assertThat(service.recordDeletion(sent, sender)).isTrue();
        assertThat(sent.isDeletedBySender()).isTrue();
        assertThat(sent.isCommandsExecuted()).isFalse();
        assertThat(stored.isDeletedBySender()).isTrue();
        assertThat(stored.isCommandsExecuted()).isFalse();

        when(reader.isConnected()).thenReturn(true);
        MailData reread = oldReward();
        reread.setSenderUuid(stored.getSenderUuid());
        reread.setReceiverUuid(stored.getReceiverUuid());
        service.executeMailCommandsDeferred(reader, reread);
        scheduledTask().run();
        verify(reader).performCommand("reward");
    }

    @Test
    void failedRefreshDoesNotWriteTheStaleCopy() {
        UUID sender = UUID.randomUUID();
        MailData mail = oldReward();
        mail.setSenderUuid(sender.toString());
        mail.setReceiverUuid(UUID.randomUUID().toString());
        when(operator.getById(mail.getId())).thenReturn(null)
                .thenThrow(new DataAccessException("read failed")).thenReturn(mail);

        assertThat(service.recordDeletion(mail, sender)).isFalse();
        assertThat(service.recordDeletion(mail, sender)).isFalse();
        assertThat(mail.isDeletedBySender()).isFalse();
        verify(operator, never()).updateCounted(any(MailData.class));
        assertThat(service.recordDeletion(mail, sender)).isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void deletionsDuringDelivery() {
        UUID receiver = UUID.randomUUID();
        MailData copy = oldReward();
        copy.setSenderUuid("system");
        copy.setReceiverUuid(receiver.toString());
        copy.setCommandsExecuted(true);
        Query<MailData> query = mock(Query.class, RETURNS_SELF);
        when(operator.query()).thenReturn(query);
        when(query.list()).thenReturn(List.of(copy));

        service.executeMailCommandsDeferred(reader, oldReward());
        assertThat(service.recordDeletion(copy, receiver)).isFalse();
        assertThat(service.deleteAllFromInbox(receiver).getNotRecorded()).isOne();
        assertThat(service.deleteReadFromInbox(receiver).getNotRecorded()).isOne();
        copy.setDeletedBySender(true);
        service.deleteMail(copy, receiver);
        assertThat(copy.isDeletedByReceiver()).isFalse();
        verify(query, never()).delete();
        scheduledTask().run();
        when(operator.getById(copy.getId())).thenReturn(copy);
        when(query.delete()).thenReturn(1);
        assertThat(service.recordDeletion(copy, receiver)).isTrue();
        verify(query).delete();
    }
}
