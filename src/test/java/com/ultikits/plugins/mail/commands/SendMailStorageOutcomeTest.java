package com.ultikits.plugins.mail.commands;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.utils.MockBukkitHelper;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.data.mysql.MysqlDataOperator;
import com.ultikits.ultitools.ui.UiService;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** An attachment must exist exactly once after a send whose storage write reports an error (UltiMail#124). */
@DisplayName("Attachments when storing a mail reports an error")
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class SendMailStorageOutcomeTest {

    /** What storage does with the write. Outside a transaction the insert itself is the commit. */
    private enum Fault {
        /** The insert is refused; nothing is stored. */
        INSERT_REJECTED,
        /** The row is stored, but the caller only sees an error. */
        STORED_BUT_FAILED,
        /** The commit fails and the row is not there. */
        COMMIT_FAILED,
        /** As {@link #COMMIT_FAILED}, and the row cannot be looked up either. */
        COMMIT_AND_LOOKUP_FAILED
    }

    private final Map<String, MailData> stored = new LinkedHashMap<>();
    private final List<MailData> staged = new ArrayList<>();
    private boolean inTransaction;
    private Fault fault;
    /** How many commits succeed before {@link #fault} applies. */
    private int healthyCommits;
    private DataOperator<MailData> operator;

    private ServerMock server;
    private PlayerMock sender;
    private UltiToolsPlugin plugin;
    private MailService service;
    private SendMailCommand command;

    @BeforeEach
    void setUp() throws Exception {
        server = MockBukkitHelper.bootstrapServer();
        server.addSimpleWorld("world");
        sender = server.addPlayer("sender");
        server.addPlayer("ReceiverName");
        plugin = TestHelper.mockUltiToolsPlugin();
    }

    @AfterEach
    void tearDown() {
        TestHelper.cleanupMocks();
        MockBukkitHelper.safeUnmock();
    }

    @SuppressWarnings("unchecked")
    private void storage(boolean mysql, Fault configured) throws Exception {
        fault = configured;
        operator = mysql ? mock(MysqlDataOperator.class) : mock(DataOperator.class);
        lenient().doAnswer(call -> {
            MailData mail = call.getArgument(0);
            if (fault == Fault.INSERT_REJECTED) {
                throw new DataAccessException("insert rejected");
            }
            if (mail.getId() == null) {
                mail.setId(UUID.randomUUID().toString());
            }
            staged.add(mail);
            if (!inTransaction) {
                commit();
            }
            return null;
        }).when(operator).insert(any(MailData.class));
        lenient().doAnswer(call -> {
            inTransaction = true;
            Object result;
            try {
                result = call.<Callable<Object>>getArgument(0).call();
            } catch (Exception failure) {
                staged.clear();
                throw failure;
            } finally {
                inTransaction = false;
            }
            commit();
            return result;
        }).when(operator).transaction(any(Callable.class));
        lenient().doAnswer(call -> {
            if (fault == Fault.COMMIT_AND_LOOKUP_FAILED) {
                throw new DataAccessException("connection lost");
            }
            return stored.get(call.<String>getArgument(0));
        }).when(operator).getById(any());
        lenient().when(plugin.getDataOperator(MailData.class)).thenReturn(operator);

        service = new MailService();
        TestHelper.injectField(service, "plugin", plugin);
        TestHelper.injectField(service, "messages", TestMessages.keysOnly());
        TestHelper.injectField(service, "scheduler", new TestScheduler());
        TestHelper.injectField(service, "clock", java.time.Clock.systemUTC());
        TestHelper.injectField(service, "config", new MailConfig());
        service.init();
        TestHelper.injectField(service, "ui", TestHelper.droppingUi());
        command = new SendMailCommand(service, MockBukkit.createMockPlugin());
        TestHelper.injectField(command, "messages", TestMessages.keysOnly());
        TestHelper.injectField(command, "scheduler", new TestScheduler());
        TestHelper.injectField(command, "ui", mock(UiService.class));
    }

    private void commit() {
        if (healthyCommits > 0) {
            healthyCommits--;
            finishCommit();
            return;
        }
        if (fault == Fault.COMMIT_FAILED || fault == Fault.COMMIT_AND_LOOKUP_FAILED) {
            throw new DataAccessException("commit failed");
        }
        finishCommit();
        if (fault == Fault.STORED_BUT_FAILED) {
            throw new DataAccessException("Read timed out");
        }
    }

    /** Stores what was sent, as a MySQL server may still do after the client stopped waiting. */
    private void finishCommit() {
        staged.forEach(mail -> stored.put(mail.getId(), mail));
        staged.clear();
    }

    /** Sends five diamonds, then leaves the conversation if the send did not end it. */
    private String sendFiveDiamonds() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        command.sendMailWithItems(sender, "ReceiverName", "Gift");
        assertThat(sender.isConversing()).isTrue();
        assertThat(diamondsWithSender()).isZero();
        type("Enjoy");
        if (sender.isConversing()) {
            type("cancel");
        }
        assertThat(sender.isConversing()).isFalse();
        return messages();
    }

    /** Paper logs an exception thrown while handling conversation input and keeps the conversation open. */
    private void type(String input) {
        try {
            sender.acceptConversationInput(input);
        } catch (DataAccessException logged) {
            assertThat(sender.isConversing()).isTrue();
        }
    }

    private String messages() {
        StringBuilder seen = new StringBuilder();
        for (Component next = sender.nextComponentMessage(); next != null; next = sender.nextComponentMessage()) {
            seen.append(PlainTextComponentSerializer.plainText().serialize(next)).append('\n');
        }
        return seen.toString();
    }

    private int diamondsWithSender() {
        int total = 0;
        for (ItemStack stack : sender.getInventory().getContents()) {
            total += stack != null && stack.getType() == Material.DIAMOND ? stack.getAmount() : 0;
        }
        for (Item item : sender.getWorld().getEntitiesByClass(Item.class)) {
            total += item.getItemStack().getType() == Material.DIAMOND ? item.getItemStack().getAmount() : 0;
        }
        return total;
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    @DisplayName("a mail found in storage counts as sent and keeps the items")
    void storedMailKeepsTheItems(boolean mysql) throws Exception {
        storage(mysql, Fault.STORED_BUT_FAILED);

        String seen = sendFiveDiamonds();

        assertThat(stored).hasSize(1);
        assertThat(stored.values().iterator().next().hasItems()).isTrue();
        assertThat(diamondsWithSender()).as("the stored mail already holds the diamonds").isZero();
        assertThat(seen).contains("[mail.sent.confirmation]").doesNotContain("[mail.send.cancelled]");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    @DisplayName("a refused insert returns the items and tells the sender why")
    void refusedInsertReturnsTheItems(boolean mysql) throws Exception {
        storage(mysql, Fault.INSERT_REJECTED);

        String seen = sendFiveDiamonds();

        assertThat(stored).isEmpty();
        assertThat(diamondsWithSender()).isEqualTo(5);
        assertThat(seen).contains("[mail.sendall.storage_failed]").doesNotContain("[mail.send.cancelled]");
    }

    @Test
    @DisplayName("a failed local commit that left no mail returns the items")
    void failedLocalCommitReturnsTheItems() throws Exception {
        storage(false, Fault.COMMIT_FAILED);

        String seen = sendFiveDiamonds();

        assertThat(stored).isEmpty();
        assertThat(diamondsWithSender()).isEqualTo(5);
        assertThat(seen).contains("[mail.sendall.storage_failed]").doesNotContain("[mail.send.cancelled]");
    }

    @Test
    @DisplayName("a MySQL commit that finishes after the lookup does not duplicate the items")
    void lateMysqlCommitDoesNotDuplicateTheItems() throws Exception {
        storage(true, Fault.COMMIT_FAILED);

        String seen = sendFiveDiamonds();
        String id = staged.get(0).getId();
        String payload = staged.get(0).getItems().replaceAll("\\s", "");
        finishCommit();

        assertThat(stored).hasSize(1);
        assertThat(diamondsWithSender()).as("the late mail holds the diamonds").isZero();
        assertThat(seen).contains("[mail.send.storage_unknown]").contains(id)
            .doesNotContain("[mail.send.cancelled]");
        verify(plugin.getLogger()).error(argThat((String line) -> line.contains(id) && line.contains(payload)));
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    @DisplayName("a failed lookup leaves the result unknown and keeps the items out of play")
    void failedLookupIsUnknown(boolean mysql) throws Exception {
        storage(mysql, Fault.COMMIT_AND_LOOKUP_FAILED);

        String seen = sendFiveDiamonds();

        assertThat(diamondsWithSender()).isZero();
        assertThat(seen).contains("[mail.send.storage_unknown]").doesNotContain("[mail.send.cancelled]");
    }

    @ParameterizedTest
    @CsvSource({
        "true, STORED_BUT_FAILED, was found in storage",
        "false, COMMIT_FAILED, is not in storage",
        "true, COMMIT_FAILED, could not be confirmed",
        "true, COMMIT_AND_LOOKUP_FAILED, could not be confirmed"
    })
    @DisplayName("the items are logged before the lookup, which can stall, and the result after it")
    void itemsAreLoggedBeforeTheLookup(boolean mysql, Fault configured, String result) throws Exception {
        storage(mysql, configured);

        sendFiveDiamonds();

        ArgumentCaptor<MailData> written = ArgumentCaptor.forClass(MailData.class);
        verify(operator).insert(written.capture());
        String id = written.getValue().getId();
        String payload = written.getValue().getItems().replaceAll("\\s", "");
        InOrder order = inOrder(plugin.getLogger(), operator);
        order.verify(plugin.getLogger()).error(argThat((String line) -> line.contains(id)
            && line.contains(payload) && line.contains("Once the database has recovered")));
        order.verify(operator).getById(id);
        order.verify(plugin.getLogger()).error(argThat((String line) -> line.contains(id)
            && line.contains(result) && !line.contains(payload)));
    }

    @ParameterizedTest
    @CsvSource({"true, COMMIT_FAILED", "true, STORED_BUT_FAILED", "false, COMMIT_FAILED"})
    @DisplayName("an unconfirmed broadcast logs the items it does not return (UltiMail#126)")
    void unconfirmedBroadcastLogsTheItems(boolean mysql, Fault configured) throws Exception {
        storage(mysql, configured);

        assertThat(service.trySendToAll(sender, "Gifts", new ItemStack[]{new ItemStack(Material.DIAMOND, 5)})).isTrue();

        MailData written = writtenMails(1).get(0);
        assertThat(diamondsWithSender()).isZero();
        assertThat(messages()).contains("[mail.sendall.storage_unknown]").contains(written.getId());
        verify(operator, never()).getById(any());
        verify(plugin.getLogger()).error(argThat((String line) -> line.contains(written.getId())
            && line.contains(sender.getUniqueId().toString()) && line.contains(written.getReceiverUuid())
            && line.contains("itemsBase64=" + payloadOf(written))
            && line.contains("Once the database has recovered, look for the mail again")
            && line.contains("only if it is still missing and the sender does not have them")));
    }

    @Test
    @DisplayName("after earlier deliveries the logged items are for the recipient, not the sender (UltiMail#126)")
    void unconfirmedLaterBroadcastMailLogsWhoseItemsTheyAre() throws Exception {
        server.addPlayer("Third");
        storage(true, Fault.COMMIT_FAILED);
        healthyCommits = 1;

        service.trySendToAll(sender, "Gifts", new ItemStack[]{new ItemStack(Material.DIAMOND, 5)});

        MailData unconfirmed = writtenMails(2).get(1);
        assertThat(stored).hasSize(1).doesNotContainKey(unconfirmed.getId());
        assertThat(diamondsWithSender()).isZero();
        verify(plugin.getLogger()).error(argThat((String line) -> line.contains(unconfirmed.getId())
            && line.contains("itemsBase64=" + payloadOf(unconfirmed))
            && line.contains("only if it is still missing, and give them to the recipient")));
    }

    @Test
    @DisplayName("control: a broadcast that storage refused returns the items and does not log them")
    void refusedBroadcastReturnsTheItemsWithoutLoggingThem() throws Exception {
        storage(true, Fault.INSERT_REJECTED);

        service.trySendToAll(sender, "Gifts", new ItemStack[]{new ItemStack(Material.DIAMOND, 5)});

        assertThat(diamondsWithSender()).isEqualTo(5);
        verify(plugin.getLogger(), never()).error(argThat((String line) -> line.contains("itemsBase64=")));
    }

    @ParameterizedTest
    @EnumSource(value = Fault.class, names = "INSERT_REJECTED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("an unconfirmed mail without items is logged without advice to restore items (UltiMail#126)")
    void unconfirmedTextMailLogsNothingToRestore(Fault configured) throws Exception {
        for (boolean broadcast : new boolean[]{true, false}) {
            for (boolean mysql : new boolean[]{true, false}) {
                clearInvocations(plugin.getLogger());
                storage(mysql, configured);

                if (broadcast) {
                    service.sendToAll(sender, "News", null);
                } else {
                    try {
                        service.sendMail(sender, "ReceiverName", "News", "Text", null, null);
                    } catch (DataAccessException unknown) {
                        assertThat(unknown).hasMessageContaining("could not be confirmed");
                    }
                }

                String id = writtenMails(1).get(0).getId();
                verify(plugin.getLogger()).error(argThat((String line) -> line.contains(id)
                    && line.contains("may or may not be stored") && line.contains("It has no items.")
                    && line.contains("Once the database has recovered, look for the mail again")));
                verify(plugin.getLogger(), never()).error(argThat((String line) ->
                    line.contains("itemsBase64") || line.contains("restore") || line.contains("Its items")));
            }
        }
    }

    private List<MailData> writtenMails(int count) {
        ArgumentCaptor<MailData> written = ArgumentCaptor.forClass(MailData.class);
        verify(operator, times(count)).insert(written.capture());
        return written.getAllValues();
    }

    private static String payloadOf(MailData mail) {
        return mail.getItems().replaceAll("\\s", "");
    }

    @ParameterizedTest
    @EnumSource(Fault.class)
    @DisplayName("API sends return the known result and throw only when it is unknown")
    void apiSendsReportTheResult(Fault configured) throws Exception {
        storage(true, configured);
        ItemStack[] items = {new ItemStack(Material.DIAMOND, 5)};
        List<Callable<Boolean>> sends = List.of(
            () -> service.sendMailInternal(sender.getUniqueId(), "sender", "ReceiverName", "Gift", "Enjoy", items),
            () -> service.sendMail(sender, "ReceiverName", "Gift", "Enjoy", items, null));

        for (Callable<Boolean> send : sends) {
            switch (configured) {
                case STORED_BUT_FAILED -> assertThat(send.call()).isTrue();
                case INSERT_REJECTED -> assertThat(send.call()).isFalse();
                default -> assertThatThrownBy(send::call).isInstanceOf(DataAccessException.class)
                    .hasMessageContaining("could not be confirmed");
            }
        }
    }
}
