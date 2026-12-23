package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.utils.StoredMails;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.exceptions.ErrorCode;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.mysql.MysqlDataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Attached commands run at most once, whatever the write of their executed marker reports (UltiMail#129). */
@DisplayName("Attached commands when storing the executed marker reports an error")
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class MailCommandStorageOutcomeTest {

    private static final String COMMANDS = "[\"reward %player%\",\"bonus\"]";

    private final List<String> ran = new ArrayList<>();
    /** For each write of a whole row, whether it was made inside a transaction. */
    private final List<Boolean> writesInTransaction = new ArrayList<>();
    private final List<Integer> conditionsPerWrite = new ArrayList<>();
    private static final String SENDER = UUID.randomUUID().toString();
    private final UUID readerId = UUID.randomUUID();
    private DataOperator<MailData> operator;
    private StoredMails rows;
    private MailService service;
    private PluginLogger logger;
    private Player reader;
    private boolean inTransaction;
    private int failingWrites;
    private int failingCommits;
    /** Whether a commit that reports an error has taken effect by the time anyone looks. */
    private boolean failedCommitStores;

    @BeforeEach
    void setUp() {
        reader = mock(Player.class);
        lenient().when(reader.getName()).thenReturn("Reader");
        lenient().when(reader.getUniqueId()).thenReturn(readerId);
        lenient().when(reader.isConnected()).thenReturn(true);
        lenient().when(reader.performCommand(anyString())).thenAnswer(call -> ran.add(call.getArgument(0)));
    }

    @AfterEach
    void tearDown() {
        TestHelper.cleanupMocks();
    }

    private static MailData mail() {
        MailData mail = new MailData();
        mail.setId("mail-129");
        mail.setSenderUuid(SENDER);
        mail.setReceiverUuid(UUID.randomUUID().toString());
        mail.setCommands(COMMANDS);
        return mail;
    }

    @SuppressWarnings("unchecked")
    private void storage(boolean mysql) throws Exception {
        operator = mysql ? mock(MysqlDataOperator.class) : mock(DataOperator.class);
        rows = StoredMails.in(operator);
        rows.put(mail());
        lenient().doAnswer(call -> {
            writesInTransaction.add(inTransaction);
            conditionsPerWrite.add(call.getArguments().length - 1);
            if (failingWrites-- > 0) {
                // The framework's cause quotes the statement with its parameters.
                throw new DataAccessException(ErrorCode.DATA_OPERATION_FAILED, "Failed to update entity",
                    new SQLException("Parameters: [" + COMMANDS + "]"));
            }
            return rows.updateIf(call);
        }).when(operator).updateIf(any(MailData.class), any(WhereCondition[].class));
        lenient().doAnswer(call -> {
            inTransaction = true;
            Runnable rollback = rows.savepoint();
            Object result;
            try {
                result = call.<Callable<Object>>getArgument(0).call();
            } finally {
                inTransaction = false;
            }
            boolean fails = failingCommits-- > 0;
            if (fails && !failedCommitStores) {
                rollback.run();
            }
            if (fails) {
                throw new DataAccessException("Failed to commit transaction");
            }
            return result;
        }).when(operator).transaction(any(Callable.class));

        var plugin = TestHelper.mockUltiToolsPlugin();
        logger = plugin.getLogger();
        service = new MailService();
        TestHelper.injectField(service, "plugin", plugin);
        TestHelper.injectField(service, "config", new MailConfig());
        TestHelper.injectField(service, "dataOperator", operator);
        TestHelper.injectField(service, "messages", TestMessages.keysOnly());
        TestHelper.injectField(service, "scheduler", new TestScheduler());
        TestHelper.injectField(service, "clock", java.time.Clock.systemUTC());
    }

    private void read(MailData mail, boolean fromMailbox) {
        if (fromMailbox) {
            service.executeMailCommandsDeferred(reader, mail);
            service.dispatchPendingCommands();
        } else {
            service.executeMailCommands(reader, mail);
        }
    }

    private void assertRan(int times) {
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < times; i++) {
            expected.addAll(List.of("reward Reader", "bonus"));
        }
        assertThat(ran).isEqualTo(expected);
        verify(logger, times(times)).info(argThat((String line) -> line.contains("mail-129")
            && line.contains(readerId.toString()) && line.contains("2 of 2 attached commands ran. Do not run them again.")));
    }

    private void verifyCommandsLogged(int lines) {
        verify(logger, times(lines)).error(argThat((String line) -> line.contains("mail-129")
            && line.contains(readerId.toString()) && line.contains("commands=" + COMMANDS)
            && line.contains(
                "only if it is marked as executed or gone, and no log line on any server that shares this "
                    + "database says how many of them ran. Run them only once per mail, even if this line "
                    + "appears again: commands=")));
    }

    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    @DisplayName("an error before the commit runs and logs no commands; reading again runs them once")
    void anErrorBeforeTheCommitIsAKnownRefusal(boolean mysql, boolean fromMailbox) throws Exception {
        storage(mysql);
        failingWrites = 1;
        MailData mail = mail();

        read(mail, fromMailbox);
        assertRan(0);
        assertThat(mail.isCommandsExecuted()).isFalse();
        verify(reader).sendMessage(contains("[mail.commands.not_recorded]"));
        verify(logger).error(argThat((String line) -> line.contains("mail.log.commands_failed")
            && line.contains("mail-129") && line.contains(readerId.toString())));

        read(mail, fromMailbox);
        read(mail, fromMailbox);
        assertRan(1);
        verify(logger, never()).error(contains("reward"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("a MySQL commit that was lost runs nothing and logs the commands; reading again runs them once")
    void aLostMysqlCommitCanBeRetried(boolean fromMailbox) throws Exception {
        storage(true);
        failingCommits = 1;
        MailData mail = mail();

        read(mail, fromMailbox);
        assertRan(0);
        verifyCommandsLogged(1);
        verify(reader).sendMessage(contains("[mail.commands.not_recorded]"));

        read(mail, fromMailbox);
        read(mail, fromMailbox);
        assertRan(1);
        verifyCommandsLogged(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("a MySQL commit that lands late leaves the commands to the administrator, also in an open mailbox")
    void aLateMysqlCommitIsNotRunByALaterRead(boolean fromMailbox) throws Exception {
        storage(true);
        failingCommits = 1;
        failedCommitStores = true;
        MailData openMailbox = mail();

        read(openMailbox, fromMailbox);
        verifyCommandsLogged(1);
        read(openMailbox, fromMailbox);
        read(operator.getById("mail-129"), fromMailbox);

        assertRan(0);
        assertThat(rows.row("mail-129").isCommandsExecuted()).isTrue();
        assertThat(openMailbox.isCommandsExecuted()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("SQLite and JSON finish a commit in this process, so the stored marker decides after an error")
    void aLocalCommitErrorIsDecidedByTheStoredMarker(boolean recorded) throws Exception {
        storage(false);
        failingCommits = 1;
        failedCommitStores = recorded;

        read(mail(), true);

        assertRan(recorded ? 1 : 0);
        assertThat(rows.row("mail-129").isCommandsExecuted()).isEqualTo(recorded);
        verifyCommandsLogged(0);
    }

    @Test
    @DisplayName("an old copy of a mail whose commands already ran does not run them again")
    void anOldCopyDoesNotRunThemAgain() throws Exception {
        storage(false);
        MailData oldCopy = mail();
        read(mail(), true);
        read(oldCopy, true);
        assertRan(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    @DisplayName("the line for commands that ran counts them, and does not say to leave out the ones that did not run")
    void rejectedCommandsAreNotCountedAsRun(int accepted) throws Exception {
        storage(false);
        lenient().when(reader.performCommand(anyString())).thenReturn(false);
        lenient().when(reader.performCommand("reward Reader")).thenReturn(accepted == 1);

        read(mail(), false);

        verify(logger).info(argThat((String line) -> line.contains(accepted + " of 2 attached commands ran. The warnings above "
            + "name the others; check them before running any by hand.") && !line.contains("Do not run")));
        verify(logger, times(2 - accepted)).warn(contains("mail.log.command_rejected"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("no write can put back older flags: a row is written on conditions in a transaction, the read mark alone")
    void rowWritesCannotPutBackOlderFlags(boolean mysql) throws Exception {
        storage(mysql);
        MailData mail = mail();
        service.markAsRead(mail);
        verify(operator).update("read_status", true, mail.getId());
        assertThat(writesInTransaction).isEmpty();

        assertThat(service.recordDeletion(mail, UUID.fromString(SENDER))).isTrue();
        read(mail, false);
        assertThat(writesInTransaction).containsExactly(true, true);
        assertThat(conditionsPerWrite).as("all five flags are compared").containsExactly(5, 5);
        verify(operator, never()).updateCounted(any(MailData.class));
        verify(operator, never()).update(any(MailData.class));
        MailData stored = rows.row(mail.getId());
        assertThat(stored.isRead() && stored.isDeletedBySender() && stored.isCommandsExecuted()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"true,mail.log.commands_rollback_unconfirmed", "false,mail.log.commands_rollback_failed"})
    @DisplayName("a reader who left: only an unknown MySQL commit leaves the reset of the marker unconfirmed")
    void aResetWhoseResultIsUnknownSaysSo(boolean commitFails, String key) throws Exception {
        storage(true);
        lenient().when(reader.isConnected()).thenReturn(false);
        MailData mail = mail();
        service.executeMailCommandsDeferred(reader, mail);
        if (commitFails) {
            failingCommits = 1;
        } else {
            lenient().doThrow(new DataAccessException("connection lost"))
                .when(operator).update(eq("commands_executed"), eq(false), any());
        }
        service.dispatchPendingCommands();

        assertRan(0);
        verify(logger).error(argThat((String line) -> line.contains(key) && line.contains("mail-129")));
        verify(logger, times(1)).error(anyString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("on MySQL, an unconfirmed clearing of the marker at a stop names the commands in the log and runs none")
    void anUnconfirmedMysqlClearingAtAStopLogsTheCommands(boolean cleared) throws Exception {
        storage(true);
        List<Runnable> tasks = new ArrayList<>();
        TestScheduler scheduler = new TestScheduler();
        scheduler.globalOverride = tasks::add;
        TestHelper.injectField(service, "scheduler", scheduler);
        service.executeMailCommandsDeferred(reader, mail());
        failingCommits = 1;
        failedCommitStores = cleared;

        service.cancelWaitingCommands();
        tasks.forEach(Runnable::run);
        service.dispatchPendingCommands();

        assertThat(ran).isEmpty();
        assertThat(rows.row("mail-129").isCommandsExecuted()).isEqualTo(!cleared);
        verify(logger, times(1)).error(argThat((String line) -> line.contains("mail-129")
            && line.contains("did not run before UltiMail stopped") && line.endsWith("commands=" + COMMANDS)));
        verify(logger, never()).info(anyString());
    }
}
