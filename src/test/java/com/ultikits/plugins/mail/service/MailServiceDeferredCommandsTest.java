package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.utils.StoredMails;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.entities.WhereCondition;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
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
import static org.mockito.Mockito.verifyNoInteractions;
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
    private StoredMails rows;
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
        rows = StoredMails.in(operator);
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

    private MailData mailWith(String commandsJson) {
        MailData mail = rows.track(new MailData());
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

        service.executeMailCommandsDeferred(reader, mail);
        MailData deleted = rows.row(mail.getId());
        assertThat(deleted.isCommandsExecuted()).isTrue();
        deleted.setDeletedByReceiver(true);
        rows.put(deleted);
        when(reader.isConnected()).thenReturn(false);
        scheduledTask().run();
        MailData stored = rows.row(mail.getId());

        assertThat(stored.isDeletedByReceiver()).as("later deletion survives rollback").isTrue();
        assertThat(stored.isCommandsExecuted()).isFalse();
        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
        verify(logger).warn(contains("mail.log.commands_mail_deleted"));
    }

    @Test
    void replacementSessionDoesNotReceiveCommands() {
        MailData mail = mailWith("[\"console:reward %player%\",\"reward\"]");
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
        assertThat(rows.row(mail.getId()).isCommandsExecuted()).isTrue();
        doThrow(new DataAccessException("read failed")).when(operator).getById(mail.getId());
        when(reader.isConnected()).thenReturn(false);

        scheduledTask().run();

        assertThat(rows.row(mail.getId()).isCommandsExecuted()).isFalse();
        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
        verify(logger, never()).error(contains("mail.log.commands_rollback_failed"));
        verify(logger).error(contains("mail.log.commands_rollback_unconfirmed"));
    }

    @Test
    void failedRollbackDoesNotPromiseRetry() {
        MailData mail = mailWith("[\"reward\"]");
        service.executeMailCommandsDeferred(reader, mail);
        when(reader.isConnected()).thenReturn(false);
        when(reader.isOnline()).thenReturn(false);
        // The original rollback used the full-row write after recording the marker.
        doThrow(new DataAccessException("write failed")).when(operator).updateIf(any(MailData.class), any(WhereCondition[].class));
        doThrow(new DataAccessException("write failed")).when(operator)
                .update("commands_executed", false, mail.getId());
        scheduledTask().run();

        assertThat(rows.row(mail.getId()).isCommandsExecuted()).as("failed rollback keeps the stored marker").isTrue();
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
        assertThat(rows.row(mail.getId()).isCommandsExecuted()).isTrue();
        verify(operator).updateIf(any(MailData.class), any(WhereCondition[].class));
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
        doThrow(new DataAccessException("connection lost")).when(operator).updateIf(any(MailData.class), any(WhereCondition[].class));
        MailData mail = mailWith("[\"give %player% diamond 1\"]");

        service.executeMailCommandsDeferred(reader, mail);

        assertThat(mail.isCommandsExecuted()).isFalse();
        assertThat(deferred).isEmpty();
        verify(reader, never()).performCommand(anyString());
        verify(reader).sendMessage(contains("[mail.commands.not_recorded]"));
    }

    @Test
    @DisplayName("a stored row that is gone (nothing to write to) schedules nothing and runs nothing, like a refused write (UltiMail#44)")
    void goneRowSchedulesNothing() throws Exception {
        rows.removeAll();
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
        doAnswer(inv -> {
            storedFlags.add(((MailData) inv.getArgument(0)).isCommandsExecuted());
            return rows.updateIf(inv);
        }).when(operator).updateIf(any(MailData.class), any(WhereCondition[].class));
        doAnswer(inv -> {
            storedFlags.add(inv.getArgument(1));
            return rows.updateFlag(inv);
        }).when(operator).update("commands_executed", false, "mail-1");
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
        verify(operator, times(1)).updateIf(any(MailData.class), any(WhereCondition[].class));
        assertThat(mail.isCommandsExecuted()).isTrue();
        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
    }

    @Test
    @DisplayName("a failed write-back of the cleared marker is logged; nothing runs (UltiMail#76)")
    void offlineRollbackWriteFailureIsLogged() {
        MailData mail = mailWith("[\"give %player% diamond 1\"]");
        service.executeMailCommandsDeferred(reader, mail);
        when(reader.isConnected()).thenReturn(false);
        rows.removeAll();

        scheduledTask().run();

        verify(logger, never()).warn(contains("mail.log.commands_reader_offline"));
        verify(reader, never()).performCommand(anyString());
        verify(logger).error(contains("mail.log.commands_rollback_failed"));
    }

    /** Runs whatever the stop left behind, as if it had not been cancelled. */
    private void runLeftovers() {
        List.copyOf(deferred).forEach(Runnable::run);
        deferred.clear();
        service.dispatchPendingCommands();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("a stop before the commands run clears the marker, runs nothing, and the next read runs them once (UltiMail#131)")
    void stopBeforeTheCommandsRunKeepsThemForTheNextRead(boolean globalTaskRan) {
        MailData mail = mailWith("[\"give %player% diamond 1\"]");
        service.executeMailCommandsDeferred(reader, mail);
        if (globalTaskRan) {
            deferred.removeFirst().run();
        }

        service.cancelWaitingCommands();
        runLeftovers();

        verify(reader, never()).performCommand(anyString());
        assertThat(rows.row("mail-1").isCommandsExecuted()).isFalse();
        verify(logger).info(contains("did not run before UltiMail stopped. They run when the mail is read again."));
        verify(logger, never()).error(anyString());

        service.executeMailCommandsDeferred(reader, rows.row("mail-1"));
        scheduledTask().run();
        verify(reader, times(1)).performCommand("give Reader diamond 1");
    }

    @Test
    @DisplayName("commands whose marker cannot be cleared at a stop are named in the log, and the other mails are still handled")
    void stopLogsCommandsWhoseMarkerStays() {
        MailData stuck = mailWith("[\"stuck\"]");
        MailData other = rows.track(new MailData());
        other.setId("mail-2");
        other.setCommands("[\"other\"]");
        service.executeMailCommandsDeferred(reader, stuck);
        service.executeMailCommandsDeferred(reader, other);
        doThrow(new IllegalStateException("storage closed")).when(operator).update("commands_executed", false, "mail-1");

        service.cancelWaitingCommands();
        runLeftovers();

        verify(reader, never()).performCommand(anyString());
        assertThat(rows.row("mail-1").isCommandsExecuted()).isTrue();
        assertThat(rows.row("mail-2").isCommandsExecuted()).isFalse();
        verifyNamedInTheLog("mail-1", "[\"stuck\"]");
        verify(logger, never()).error(contains("mail-2"));
    }

    @Test
    @DisplayName("commands of a mail its receiver deleted since the click are named in the log at a stop")
    void stopLogsCommandsOfADeletedMail() {
        MailData mail = mailWith("[\"reward\"]");
        service.executeMailCommandsDeferred(reader, mail);
        MailData deleted = rows.row("mail-1");
        deleted.setDeletedByReceiver(true);
        rows.put(deleted);

        service.cancelWaitingCommands();

        verifyNamedInTheLog("mail-1", "[\"reward\"]");
        verify(logger, never()).info(anyString());
    }

    @Test
    @DisplayName("a failed look-up after clearing the marker is not mistaken for a cleared marker at a stop")
    void stopLogsCommandsWhenTheLookUpFails() {
        MailData mail = mailWith("[\"reward\"]");
        service.executeMailCommandsDeferred(reader, mail);
        doThrow(new IllegalStateException("storage closed")).when(operator).getById("mail-1");

        service.cancelWaitingCommands();

        verifyNamedInTheLog("mail-1", "[\"reward\"]");
    }

    private void verifyNamedInTheLog(String id, String commands) {
        verify(logger, times(1)).error(argThat((String line) -> line.contains(id) && line.contains(reader.getUniqueId().toString())
            && line.contains("did not run before UltiMail stopped")
            && line.contains("MySQL can finish the write late. Once the database has recovered, look for the mail "
                + "again, and run them only if it is marked as executed, deleted by its receiver or gone, and no log "
                + "line on any server that shares this database says how many of them ran. Run them only once per mail")
            && line.endsWith("commands=" + commands)));
    }

    @Test
    @DisplayName("a stop caused by an attached command leaves the mail that is running alone and cancels the ones behind it")
    void stopFromARunningCommandDoesNotRepeatIt() {
        MailData running = mailWith("[\"stops\",\"after\"]");
        MailData waiting = rows.track(new MailData());
        waiting.setId("mail-2");
        waiting.setCommands("[\"waiting\"]");
        when(reader.performCommand("stops")).thenAnswer(call -> {
            service.cancelWaitingCommands();
            return true;
        });
        service.executeMailCommandsDeferred(reader, running);
        service.executeMailCommandsDeferred(reader, waiting);

        runLeftovers();

        verify(reader, times(1)).performCommand("stops");
        verify(reader, times(1)).performCommand("after");
        verify(reader, never()).performCommand("waiting");
        assertThat(rows.row("mail-1").isCommandsExecuted()).isTrue();
        assertThat(rows.row("mail-2").isCommandsExecuted()).isFalse();
    }

    @Test
    @DisplayName("a stop after the commands ran, or after the scheduler refused them, changes and logs nothing")
    void stopWithNothingWaitingDoesNothing() {
        service.executeMailCommandsDeferred(reader, mailWith("[\"reward\"]"));
        scheduledTask().run();
        MailData refused = rows.track(new MailData());
        refused.setId("mail-2");
        refused.setCommands("[\"refused\"]");
        testScheduler.globalOverride = task -> {
            throw new IllegalPluginAccessException("Plugin attempted to register task while disabled");
        };
        service.executeMailCommandsDeferred(reader, refused);
        clearInvocations(operator, logger);

        service.cancelWaitingCommands();

        verifyNoInteractions(operator, logger);
        assertThat(rows.row("mail-1").isCommandsExecuted()).isTrue();
    }

    @Test
    @DisplayName("a task the scheduler refuses is not claimed as run: the marker is cleared, the failure logged, and nothing ran")
    void refusedSchedulingClearsTheMarker() throws Exception {
        java.util.function.Consumer<Runnable> refusing = task -> {
            throw new IllegalPluginAccessException("Plugin attempted to register task while disabled");
        };
        testScheduler.entityOverride = refusing;
        testScheduler.globalOverride = refusing;
        MailData mail = mailWith("[\"give %player% diamond 1\"]");

        service.executeMailCommandsDeferred(reader, mail);

        assertThat(mail.isCommandsExecuted()).as("a later read must be able to run the commands").isFalse();
        verify(logger).error(contains("mail.log.commands_failed"));
        verify(reader, never()).performCommand(anyString());
        verify(operator).updateIf(any(MailData.class), any(WhereCondition[].class));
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
        verify(operator, never()).updateIf(any(MailData.class), any(WhereCondition[].class));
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
        clearInvocations(operator);
        when(reader.isConnected()).thenReturn(false);
        expiry().purgeExpiredMail();
        verify(operator, never()).getById(mail.getId());
        scheduledTask().run();

        verify(operator, never()).delById(mail.getId());
        assertThat(mail.isCommandsExecuted()).isFalse();

        when(reader.isConnected()).thenReturn(true);
        service.executeMailCommandsDeferred(reader, mail);
        scheduledTask().run();
        verify(reader).performCommand("reward");
        expiry().purgeExpiredMail();
        verify(operator).delById(mail.getId());
    }

    @Test
    void expiryAfterSnapshot() throws Exception {
        MailData mail = oldReward();
        service.executeMailCommandsDeferred(reader, mail);
        when(reader.isConnected()).thenReturn(false);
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
        rows.put(oldReward());
        doAnswer(rows::getById).when(operator).getById(snapshot.getId());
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
        rows.put(stored);

        service.executeMailCommandsDeferred(reader, oldReward());
        MailData copy = oldReward();
        copy.setSenderUuid(stored.getSenderUuid());
        copy.setReceiverUuid(stored.getReceiverUuid());
        copy.setCommandsExecuted(rows.row(stored.getId()).isCommandsExecuted());
        Query<MailData> query = mock(Query.class, RETURNS_SELF);
        when(operator.query()).thenReturn(query);
        when(query.list()).thenReturn(List.of(copy));
        MailData sent = service.getSentMails(sender).getFirst();
        assertThat(sent.isCommandsExecuted()).isTrue();
        assertThat(service.recordDeletion(sent, sender)).isFalse();

        when(reader.isConnected()).thenReturn(false);
        scheduledTask().run();
        assertThat(rows.row(stored.getId()).isCommandsExecuted()).isFalse();
        assertThat(service.recordDeletion(sent, sender)).isTrue();
        assertThat(sent.isDeletedBySender()).isTrue();
        assertThat(sent.isCommandsExecuted()).isFalse();
        assertThat(rows.row(stored.getId()).isDeletedBySender()).isTrue();
        assertThat(rows.row(stored.getId()).isCommandsExecuted()).isFalse();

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
        rows.put(mail);
        doReturn(null).doThrow(new DataAccessException("read failed")).doAnswer(rows::getById)
                .when(operator).getById(mail.getId());

        assertThat(service.recordDeletion(mail, sender)).isFalse();
        assertThat(service.recordDeletion(mail, sender)).isFalse();
        assertThat(mail.isDeletedBySender()).isFalse();
        verify(operator, never()).updateIf(any(MailData.class), any(WhereCondition[].class));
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

        rows.put(oldReward());
        service.executeMailCommandsDeferred(reader, oldReward());
        assertThat(service.recordDeletion(copy, receiver)).isFalse();
        assertThat(service.deleteAllFromInbox(receiver).getNotRecorded()).isOne();
        assertThat(service.deleteReadFromInbox(receiver).getNotRecorded()).isOne();
        copy.setDeletedBySender(true);
        service.deleteMail(copy, receiver);
        assertThat(copy.isDeletedByReceiver()).isFalse();
        verify(query, never()).delete();
        scheduledTask().run();
        rows.put(copy);
        when(query.delete()).thenReturn(1);
        assertThat(service.recordDeletion(copy, receiver)).isTrue();
        verify(query).delete();
    }
}
