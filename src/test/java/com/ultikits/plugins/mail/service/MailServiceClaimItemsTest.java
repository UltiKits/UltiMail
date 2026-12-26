package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.utils.MockBukkitHelper;
import com.ultikits.plugins.mail.utils.StoredMails;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.impl.data.mysql.MysqlDataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import com.ultikits.ultitools.ui.Delivery;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Hand-over tests for {@link MailService#claimItems}.
 * <p>
 * <b>Why this is a separate class from {@link MailServiceTest}.</b> That class is pure Mockito by
 * design and bootstraps no server, so {@code MailService}'s Base64 item serialization cannot run
 * there at all -- its own {@code serializeItems} tests record that it fails without a live Bukkit.
 * Every existing {@code claimItems} test therefore covers only the three early returns (already
 * claimed, null items, empty string): not one of them reaches the hand-over. This class stands up a
 * real MockBukkit server so a mail can carry genuinely serialized attachments and the hand-over can
 * be asserted against a real inventory and real dropped entities.
 * <p>
 * What was wrong: {@code claimItems} performed the {@code addItem} then {@code
 * dropItemNaturally(overflow)} sequence by hand, duplicating {@code ItemReturns#addToInventory} --
 * whose own javadoc claims to be "the single place this module hands items back to a player".
 * The declaration and the code disagreed; these tests keep them in agreement.
 */
@DisplayName("MailService#claimItems 交付测试 (UltiKits/UltiMail#27)")
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class MailServiceClaimItemsTest {

    private ServerMock server;
    private PlayerMock receiver;
    private boolean connected = true;
    private boolean worldFails;
    private boolean inventoryFails;
    private org.bukkit.inventory.PlayerInventory inventory;
    private MailService mailService;
    private DataOperator<MailData> dataOperator;
    private StoredMails rows;

    @BeforeEach
    void setUp() throws Exception {
        server = MockBukkitHelper.bootstrapServer();
        // An attachment that no longer fits is dropped at the claimer's location.
        server.addSimpleWorld("world");
        receiver = new PlayerMock(server, "claimer") {
            // MockBukkit does not implement isConnected().
            @Override
            public boolean isConnected() {
                return connected;
            }

            @Override
            public WorldMock getWorld() {
                if (worldFails) {
                    throw new IllegalStateException("world unavailable");
                }
                return super.getWorld();
            }

            @Override
            public org.bukkit.inventory.PlayerInventory getInventory() {
                if (inventoryFails) {
                    throw new IllegalStateException("inventory unavailable");
                }
                return inventory != null ? inventory : super.getInventory();
            }
        };
        server.addPlayer(receiver);

        UltiToolsPlugin plugin = TestHelper.mockUltiToolsPlugin();
        @SuppressWarnings("unchecked")
        DataOperator<MailData> operator = mock(DataOperator.class);
        dataOperator = operator;
        lenient().when(plugin.getDataOperator(any())).thenReturn((DataOperator) dataOperator);
        rows = StoredMails.in(dataOperator);
        TestHelper.runTransactions(dataOperator);

        mailService = new MailService();
        TestHelper.injectField(mailService, "plugin", plugin);
        TestHelper.injectField(mailService, "config", new MailConfig());
        TestHelper.injectField(mailService, "messages",
                com.ultikits.plugins.mail.utils.TestMessages.keysOnly());
        TestHelper.injectField(mailService, "scheduler",
                new com.ultikits.plugins.mail.utils.TestScheduler());
        TestHelper.injectField(mailService, "clock", java.time.Clock.systemUTC());
        TestHelper.injectField(mailService, "ui", TestHelper.droppingUi());
        mailService.init();
    }

    @AfterEach
    void tearDown() {
        TestHelper.cleanupMocks();
        MockBukkitHelper.safeUnmock();
    }

    /**
     * Builds the Base64 payload {@code claimItems} reads, through {@code MailService}'s own private
     * serializer -- so the attachment under test is byte-identical to one a real send produced, and
     * this test cannot pass against a payload shape the production code never writes.
     */
    @SuppressWarnings("PMD.AvoidAccessibilityAlteration")
    private MailData mailCarrying(ItemStack... items) throws Exception {
        Method serialize = MailService.class.getDeclaredMethod("serializeItems", ItemStack[].class);
        serialize.setAccessible(true);
        String payload = (String) serialize.invoke(mailService, (Object) items);
        assertThat(payload)
                .as("the attachment payload must really have serialized, otherwise claimItems would "
                        + "take its empty-items early return and this test would prove nothing")
                .isNotNull();

        MailData mail = rows.track(new MailData());
        mail.setId(UUID.randomUUID().toString());
        mail.setReceiverUuid(receiver.getUniqueId().toString());
        mail.setReceiverName(receiver.getName());
        mail.setItems(payload);
        mail.setClaimed(false);
        return mail;
    }

    private int countInInventory(Material material) {
        int total = 0;
        for (ItemStack stack : receiver.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private int countDropped(Material material) {
        int total = 0;
        for (Item item : receiver.getWorld().getEntitiesByClass(Item.class)) {
            if (item.getItemStack().getType() == material) {
                total += item.getItemStack().getAmount();
            }
        }
        return total;
    }

    private void fillInventory() {
        receiver.getInventory().clear();
        for (int slot = 0; slot < receiver.getInventory().getSize(); slot++) {
            receiver.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
        }
    }

    @Test
    @DisplayName("领取附件应把物品真正交到领取者手上")
    void claimingHandsTheAttachmentToTheClaimer() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        assertThat(countInInventory(Material.DIAMOND))
                .as("the claimer must not already hold the item under test")
                .isZero();

        ItemStack[] claimed = mailService.claimAttachment(mail, receiver).getItems();

        assertThat(claimed).hasSize(1);
        assertThat(countInInventory(Material.DIAMOND))
                .as("claiming a mail with a diamond attached must put that diamond in the claimer's "
                        + "inventory")
                .isEqualTo(2);
        assertThat(mail.isClaimed()).isTrue();
    }

    @Test
    @DisplayName("背包已满时领取的附件应存入邮箱，不经过框架的发放")
    void claimingWithAFullInventoryStoresTheAttachmentAsMail() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 3));
        fillInventory();
        UiService ui = mock(UiService.class);
        TestHelper.injectField(mailService, "ui", ui);
        assertThat(receiver.getInventory().firstEmpty())
                .as("the inventory must really be full for this path to be reached")
                .isEqualTo(-1);

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.CLAIMED);

        verify(dataOperator).insert(any(MailData.class));
        verify(ui, never()).deliver(any(), any());
        assertThat(countInInventory(Material.DIAMOND) + countDropped(Material.DIAMOND)).isZero();
    }

    @Test
    @DisplayName("只放得下一部分时，结果仍是邮件里的全部物品，邮箱里是放不下的部分")
    void theResultNamesAllItemsWhenOnlyAPartFits() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 60));
        // Unlike MockBukkit's inventory, Paper's sets the amount of the given stack to what did not fit.
        inventory = mock(org.bukkit.inventory.PlayerInventory.class);
        when(inventory.addItem(any(ItemStack[].class))).thenAnswer(call -> {
            ItemStack given = call.getArgument(0);
            given.setAmount(16);
            return new java.util.HashMap<>(java.util.Map.of(0, given));
        });

        ItemStack[] claimed = mailService.claimAttachment(mail, receiver).getItems();

        inventory = null;
        assertThat(claimed).singleElement().satisfies(item -> assertThat(item.getAmount()).isEqualTo(60));
        ArgumentCaptor<MailData> kept = ArgumentCaptor.forClass(MailData.class);
        verify(dataOperator).insert(kept.capture());
        assertThat(mailService.claimAttachment(rows.track(kept.getValue()), receiver).getItems())
                .singleElement().satisfies(item -> assertThat(item.getAmount()).isEqualTo(16));
    }

    /**
     * The property routing through {@link com.ultikits.plugins.mail.util.ItemReturns#addToInventory}
     * adds, and the reason this is not merely a cosmetic de-duplication: a mail whose stored
     * attachment array contains a {@code null} -- which the Base64 payload round-trips faithfully,
     * and which any mail written before the send path started filtering air can hold -- is now
     * given to the claimer without that entry. The hand-written sequence passed the raw array
     * straight to {@code Inventory#addItem}.
     */
    @Test
    @DisplayName("附件数组中的空位不应被交给领取者，而是跳过")
    void aNullEntryInTheStoredAttachmentIsSkippedRatherThanHandedOver() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 1), null,
                new ItemStack(Material.GOLD_INGOT, 1));

        ItemStack[] claimed = mailService.claimAttachment(mail, receiver).getItems();

        assertThat(claimed)
                .as("claimItems still reports what the mail stored, nulls included -- callers such "
                        + "as MailCommand#claim count that array")
                .hasSize(3);
        assertThat(countInInventory(Material.DIAMOND)).isEqualTo(1);
        assertThat(countInInventory(Material.GOLD_INGOT)).isEqualTo(1);
        assertThat(countDropped(Material.DIAMOND) + countDropped(Material.GOLD_INGOT))
                .as("both real items fitted, so neither should have been dropped")
                .isZero();
    }

    // ==================== record before hand-over (UltiKits/UltiMail#31) ====================

    /**
     * The maintainer's answer of 2026-09-24 for a one-time claim whose record cannot be written:
     * write the record first, hand over only after it was written, and refuse the claim when it
     * fails. Before, the attachment was handed over first and a failed write was only logged, and
     * because the inbox is re-read from storage on every command the attachment could be claimed
     * again at once (UltiKits/UltiMail#31). Asserted on the real inventory, the dropped items and
     * the mail's own flag.
     */
    @Test
    @DisplayName("the claimed flag cannot be written (unchecked database error): nothing is given and the mail stays claimable")
    void aFailedClaimedWriteGivesNothing() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        doThrow(new DataAccessException("connection lost")).when(dataOperator).updateIf(any(MailData.class), any(WhereCondition[].class));

        MailService.ClaimResult result = mailService.claimAttachment(mail, receiver);

        assertThat(result.getStatus()).isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);
        assertThat(result.getItems()).isEmpty();
        assertThat(countInInventory(Material.DIAMOND)).isZero();
        assertThat(countDropped(Material.DIAMOND)).isZero();
        assertThat(mail.isClaimed()).isFalse();
    }

    @Test
    @DisplayName("the claimed flag cannot be written (IllegalAccessException): nothing is given and the mail stays claimable")
    void aCheckedFailureOfTheClaimedWriteGivesNothing() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        doThrow(new DataAccessException(com.ultikits.ultitools.exceptions.ErrorCode.DATA_ENTITY_INVALID, "Failed to access entity fields", new IllegalAccessException("field not accessible"))).when(dataOperator).updateIf(any(MailData.class), any(WhereCondition[].class));

        MailService.ClaimResult result = mailService.claimAttachment(mail, receiver);

        assertThat(result.getStatus()).isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);
        assertThat(countInInventory(Material.DIAMOND)).isZero();
        assertThat(mail.isClaimed()).isFalse();
    }

    @Test
    @DisplayName("the stored row is gone (nothing to write to): nothing is given, the mail stays unclaimed, and the failure is logged (UltiMail#44)")
    void aClaimOfAGoneRowGivesNothing() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        rows.removeAll();

        MailService.ClaimResult result = mailService.claimAttachment(mail, receiver);

        assertThat(result.getStatus()).isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);
        assertThat(result.getItems()).isEmpty();
        assertThat(countInInventory(Material.DIAMOND)).isZero();
        assertThat(countDropped(Material.DIAMOND)).isZero();
        assertThat(mail.isClaimed()).isFalse();
        verify(TestHelper.getMockPlugin().getLogger()).error(org.mockito.ArgumentMatchers.contains("mail.log.claim_failed"));
    }

    @Test
    @DisplayName("control: the same claim with its row present hands the attachment over")
    void aClaimOfAPresentRowGivesTheItems() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.CLAIMED);
        assertThat(countInInventory(Material.DIAMOND)).isEqualTo(2);
    }

    @Test
    @DisplayName("the claimed flag is written before the attachment is handed over")
    void theClaimedFlagIsWrittenBeforeTheHandOver() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        List<Integer> diamondsAtWrite = new ArrayList<>();
        List<Boolean> claimedAtWrite = new ArrayList<>();
        doAnswer(inv -> {
            diamondsAtWrite.add(countInInventory(Material.DIAMOND));
            claimedAtWrite.add(((MailData) inv.getArgument(0)).isClaimed());
            return rows.updateIf(inv);
        }).when(dataOperator).updateIf(any(MailData.class), any(WhereCondition[].class));

        MailService.ClaimResult result = mailService.claimAttachment(mail, receiver);

        assertThat(result.getStatus()).isEqualTo(MailService.ClaimResult.Status.CLAIMED);
        assertThat(diamondsAtWrite).containsExactly(0);
        assertThat(claimedAtWrite).containsExactly(true);
        assertThat(countInInventory(Material.DIAMOND)).isEqualTo(2);
    }

    @Test
    @DisplayName("across a failed write the attachment is handed over exactly once")
    void theAttachmentIsHandedOverExactlyOnce() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        doThrow(new DataAccessException("connection lost")).doAnswer(rows::updateIf)
                .when(dataOperator).updateIf(any(MailData.class), any(WhereCondition[].class));

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);
        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.CLAIMED);
        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOTHING_TO_CLAIM);

        assertThat(countInInventory(Material.DIAMOND) + countDropped(Material.DIAMOND)).isEqualTo(2);
    }

    // ==================== claims whose result is unknown (UltiKits/UltiMail#128) ====================

    /** Replaces the storage, and makes the next commits report an error, after storing the update or not. */
    @SuppressWarnings("unchecked")
    private void storage(boolean mysql, int failingCommits, boolean failedCommitStores) throws Exception {
        dataOperator = mysql ? mock(MysqlDataOperator.class) : mock(DataOperator.class);
        rows = StoredMails.in(dataOperator);
        int[] left = {failingCommits};
        lenient().doAnswer(call -> {
            Runnable rollback = rows.savepoint();
            Object result = call.<Callable<Object>>getArgument(0).call();
            if (left[0]-- > 0) {
                if (!failedCommitStores) {
                    rollback.run();
                }
                throw new DataAccessException("Failed to commit transaction");
            }
            return result;
        }).when(dataOperator).transaction(any(Callable.class));
        TestHelper.injectField(mailService, "dataOperator", dataOperator);
    }

    private static PluginLogger log() {
        return TestHelper.getMockPlugin().getLogger();
    }

    private void verifyHandOverLogged(MailData mail, int lines) {
        verify(log(), times(lines)).info(argThat((String line) -> line.contains(mail.getId())
                && line.contains(receiver.getUniqueId().toString()) && line.contains("were handed over")));
    }

    private void verifyItemsLogged(MailData mail, int lines) {
        verify(log(), times(lines)).error(argThat((String line) -> line.contains(mail.getId())
                && line.contains(receiver.getUniqueId().toString())
                && line.contains("itemsBase64=" + mail.getItems().replaceAll("\\s", ""))));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("an error before the commit gives and logs no items; the retry hands them over and logs that")
    void anErrorBeforeTheCommitIsAKnownRefusal(boolean mysql) throws Exception {
        storage(mysql, 0, false);
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        // The framework's cause quotes the statement with its parameters.
        doThrow(new DataAccessException(com.ultikits.ultitools.exceptions.ErrorCode.DATA_OPERATION_FAILED,
                "Failed to update entity", new java.sql.SQLException("Parameters: [" + mail.getItems() + "]")))
                .doAnswer(rows::updateIf).when(dataOperator).updateIf(any(MailData.class), any(WhereCondition[].class));

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);
        assertThat(countInInventory(Material.DIAMOND)).isZero();
        assertThat(mail.isClaimed()).isFalse();
        verifyHandOverLogged(mail, 0);
        verify(log()).error(argThat((String line) -> line.contains("mail.log.claim_failed")
                && line.contains(mail.getId()) && line.contains(receiver.getUniqueId().toString())));

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.CLAIMED);
        assertThat(countInInventory(Material.DIAMOND)).isEqualTo(2);
        verifyHandOverLogged(mail, 1);
        verify(log(), never()).error(argThat((String line) -> line.contains(mail.getItems())
                || line.contains("itemsBase64")));
    }

    @Test
    @DisplayName("a MySQL commit that reports an error gives nothing and logs the items once; a retry logs the hand-over")
    void anUnconfirmedMysqlCommitLogsTheItems() throws Exception {
        storage(true, 1, false);
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);
        assertThat(countInInventory(Material.DIAMOND) + countDropped(Material.DIAMOND)).isZero();
        assertThat(mail.isClaimed()).isFalse();
        verifyItemsLogged(mail, 1);
        verify(log()).error(argThat((String line) ->
                line.contains(
                "only if it is marked as claimed or gone, and no log line on any server that shares this "
                    + "database says that its items were handed over. Restore them only once per mail, even if "
                    + "this line appears again: itemsBase64=")));
        verifyHandOverLogged(mail, 0);
        verify(dataOperator, times(1)).getById(any());

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.CLAIMED);
        assertThat(countInInventory(Material.DIAMOND)).isEqualTo(2);
        verifyItemsLogged(mail, 1);
        verifyHandOverLogged(mail, 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("SQLite and JSON finish a commit in this process, so the stored row decides after an error")
    void aLocalCommitErrorIsDecidedByTheStoredRow(boolean recorded) throws Exception {
        storage(false, 1, recorded);
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));

        MailService.ClaimResult result = mailService.claimAttachment(mail, receiver);

        assertThat(result.getStatus()).isEqualTo(recorded
                ? MailService.ClaimResult.Status.CLAIMED : MailService.ClaimResult.Status.NOT_RECORDED);
        assertThat(countInInventory(Material.DIAMOND)).isEqualTo(recorded ? 2 : 0);
        assertThat(mail.isClaimed()).isEqualTo(recorded);
        verifyHandOverLogged(mail, recorded ? 1 : 0);
        verifyItemsLogged(mail, 0);
    }

    @Test
    @DisplayName("a local commit error whose row cannot be read either gives nothing and logs the items")
    void aLocalCommitErrorWithoutALookupLogsTheItems() throws Exception {
        storage(false, 1, true);
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        doAnswer(rows::getById).doThrow(new DataAccessException("disk gone"))
                .when(dataOperator).getById(mail.getId());

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);
        assertThat(countInInventory(Material.DIAMOND)).isZero();
        verifyItemsLogged(mail, 1);
    }

    @Test
    @DisplayName("an old copy of a mail that is already claimed gives nothing (UltiMail#129)")
    void anOldCopyOfAClaimedMailGivesNothing() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        mail.setClaimed(true);
        rows.put(mail);
        mail.setClaimed(false);

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOTHING_TO_CLAIM);

        assertThat(countInInventory(Material.DIAMOND)).isZero();
        assertThat(mail.isClaimed()).isTrue();
        verify(dataOperator, never()).updateIf(any(MailData.class), any(WhereCondition[].class));
    }

    @Test
    @DisplayName("a mail whose flags change on every try gives nothing, logs why, and stays claimable")
    void aMailThatKeepsChangingGivesNothing() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        doAnswer(call -> {
            Object read = rows.getById(call);
            MailData changed = rows.row(mail.getId());
            changed.setDeletedBySender(!changed.isDeletedBySender());
            rows.put(changed);
            return read;
        }).when(dataOperator).getById(mail.getId());

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);

        assertThat(countInInventory(Material.DIAMOND)).isZero();
        assertThat(mail.isClaimed()).isFalse();
        assertThat(rows.row(mail.getId()).isClaimed()).isFalse();
        verify(log()).error(argThat((String line) -> line.contains("mail.log.claim_failed")
                && line.contains("kept changing") && line.contains(mail.getId())));

        doAnswer(rows::getById).when(dataOperator).getById(mail.getId());
        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.CLAIMED);
        assertThat(countInInventory(Material.DIAMOND)).isEqualTo(2);
    }

    @Test
    @DisplayName("a player who is no longer connected claims nothing, and the mail stays claimable")
    void aDisconnectedPlayerClaimsNothing() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        connected = false;

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOT_RECORDED);

        assertThat(mail.isClaimed()).isFalse();
        assertThat(countInInventory(Material.DIAMOND)).isZero();
        verify(dataOperator, never()).updateIf(any(MailData.class), any(WhereCondition[].class));
    }

    @Test
    @DisplayName("a hand-over that fails after the claim was recorded logs the items and is not repeatable")
    void aFailedHandOverLogsTheItems() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        fillInventory();
        inventoryFails = true;

        assertThatThrownBy(() -> mailService.claimAttachment(mail, receiver))
                .isInstanceOf(IllegalStateException.class).hasMessage("inventory unavailable");

        inventoryFails = false;
        verifyItemsLogged(mail, 1);
        verifyHandOverLogged(mail, 0);
        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.NOTHING_TO_CLAIM);
    }

    // ==================== items that could not be delivered (UltiKits/UltiMail#135) ====================

    /** Claims two diamonds with a full inventory. */
    private void claimWithAFullInventory() throws Exception {
        MailData mail = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        fillInventory();

        assertThat(mailService.claimAttachment(mail, receiver).getStatus())
                .isEqualTo(MailService.ClaimResult.Status.CLAIMED);
    }

    private List<String> messagesToReceiver() {
        List<String> lines = new ArrayList<>();
        for (String line = receiver.nextMessage(); line != null; line = receiver.nextMessage()) {
            lines.add(line);
        }
        return lines;
    }

    private String loggedErrors() {
        ArgumentCaptor<String> errors = ArgumentCaptor.forClass(String.class);
        verify(TestHelper.getMockPlugin().getLogger(), org.mockito.Mockito.atLeast(0)).error(errors.capture());
        return String.join("\n", errors.getAllValues());
    }

    @Test
    @DisplayName("undelivered items are stored as an unclaimed mail without a sender, and the player is told")
    void undeliveredItemsAreStoredAsMail() throws Exception {
        claimWithAFullInventory();

        ArgumentCaptor<MailData> kept = ArgumentCaptor.forClass(MailData.class);
        verify(dataOperator).insert(kept.capture());
        assertThat(kept.getValue().getSenderUuid()).isNull();
        assertThat(kept.getValue().getReceiverUuid()).isEqualTo(receiver.getUniqueId().toString());
        assertThat(kept.getValue().isClaimed()).isFalse();
        assertThat(mailService.getItemCount(kept.getValue())).isOne();
        assertThat(countDropped(Material.DIAMOND)).isZero();
        assertThat(messagesToReceiver()).containsExactly("[mail.returned.kept] count=1");
    }

    @Test
    @DisplayName("undelivered items the storage refuses are dropped rather than lost")
    void undeliveredItemsTheStorageRefusesAreDropped() throws Exception {
        doThrow(new DataAccessException("disk full")).when(dataOperator).insert(any(MailData.class));
        List<UUID> ownersAtSpawn = new ArrayList<>();
        server.getPluginManager().registerEvents(new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler
            public void onSpawn(org.bukkit.event.entity.ItemSpawnEvent event) {
                ownersAtSpawn.add(event.getEntity().getOwner());
            }
        }, MockBukkit.createMockPlugin("DropOwners"));

        claimWithAFullInventory();

        assertThat(countDropped(Material.DIAMOND)).isEqualTo(2);
        assertThat(ownersAtSpawn).as("the drop belongs to the player before it appears")
                .containsExactly(receiver.getUniqueId());
        assertThat(loggedErrors()).contains("They were dropped").doesNotContain("itemsBase64=");
        assertThat(messagesToReceiver()).isEmpty();
    }

    @Test
    @DisplayName("items that can be neither stored nor dropped are logged once, and the player is told")
    void itemsThatCannotBeStoredOrDroppedAreLogged() throws Exception {
        doThrow(new DataAccessException("disk full")).when(dataOperator).insert(any(MailData.class));
        worldFails = true;

        claimWithAFullInventory();

        worldFails = false;
        assertThat(countDropped(Material.DIAMOND)).isZero();
        assertThat(loggedErrors()).containsOnlyOnce("itemsBase64=").contains("restore them by hand");
        assertThat(messagesToReceiver()).singleElement().asString().startsWith("[mail.returned.failed] mail=");
    }

    @Test
    @DisplayName("a commit that reports an error is looked up: a stored mail is not dropped as well")
    void anUnconfirmedReturnMailIsNotDroppedAsWell() throws Exception {
        List<MailData> inserted = new ArrayList<>();
        doAnswer(call -> inserted.add(call.getArgument(0))).when(dataOperator).insert(any(MailData.class));
        claimWithFailingCommit(inserted, true);

        assertThat(inserted).hasSize(1);
        assertThat(countDropped(Material.DIAMOND)).isZero();
        assertThat(loggedErrors()).contains("was found in storage. Do not restore its items.");
        assertThat(messagesToReceiver()).containsExactly("[mail.returned.kept] count=1");
    }

    @Test
    @DisplayName("a commit that failed before storing the mail drops the items")
    void aReturnMailThatIsNotStoredIsDropped() throws Exception {
        claimWithFailingCommit(new ArrayList<>(), false);

        assertThat(countDropped(Material.DIAMOND)).isEqualTo(2);
        assertThat(loggedErrors()).contains("is not in storage");
    }

    @Test
    @DisplayName("MySQL can still store the mail later, so the items are logged and not dropped")
    void anUnconfirmedMysqlReturnMailIsLogged() throws Exception {
        dataOperator = mock(MysqlDataOperator.class);
        rows = StoredMails.in(dataOperator);
        TestHelper.injectField(mailService, "dataOperator", dataOperator);

        claimWithFailingCommit(new ArrayList<>(), false);

        assertThat(countDropped(Material.DIAMOND)).isZero();
        assertThat(loggedErrors()).containsOnlyOnce("itemsBase64=").contains("could not be confirmed");
        assertThat(messagesToReceiver()).singleElement().asString().startsWith("[mail.returned.failed] mail=");
    }

    /** The claim commits, and the commit of the returned items' mail reports an error. */
    private void claimWithFailingCommit(List<MailData> inserted, boolean found) throws Exception {
        java.util.concurrent.atomic.AtomicInteger commits = new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call -> {
            Object result = call.<java.util.concurrent.Callable<Object>>getArgument(0).call();
            if (commits.incrementAndGet() > 1) {
                throw new DataAccessException("Read timed out");
            }
            return result;
        }).when(dataOperator).transaction(any(java.util.concurrent.Callable.class));
        doAnswer(call -> {
            Object row = rows.getById(call);
            return row != null || !found || inserted.isEmpty() ? row : inserted.get(0);
        }).when(dataOperator).getById(any());
        claimWithAFullInventory();
    }

    /** After a server stop closed the framework, whatever needs one more of its classes fails (UltiMail#140). */
    private void closeTheFramework(boolean deliveryFails) throws Exception {
        UiService closed = mock(UiService.class);
        if (deliveryFails) {
            when(closed.deliver(any(), any())).thenThrow(new IllegalStateException("zip file closed"));
        } else {
            when(closed.deliver(any(), any())).thenAnswer(call -> CompletableFuture.completedStage(
                    new Delivery(List.of(), List.of(), call.getArgument(1))));
        }
        TestHelper.injectField(mailService, "ui", closed);
        TestHelper.injectField(mailService, "messages",
                mock(com.ultikits.ultitools.text.Messages.class, call -> {
                    throw new NoClassDefFoundError("zip file closed");
                }));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("items returned after the framework closed are dropped rather than lost")
    void itemsReturnedAfterTheFrameworkClosedAreDropped(boolean deliveryFails) throws Exception {
        fillInventory();
        closeTheFramework(deliveryFails);

        mailService.giveBack(receiver, new ItemStack(Material.DIAMOND, 2));

        assertThat(countDropped(Material.DIAMOND)).isEqualTo(2);
        verify(dataOperator, never()).insert(any(MailData.class));
    }

    @Test
    @DisplayName("a delivery that fails while the storage still works keeps the items as mail")
    void aFailingDeliveryKeepsTheItems() throws Exception {
        fillInventory();
        UiService failing = mock(UiService.class);
        when(failing.deliver(any(), any())).thenThrow(new IllegalStateException("no delivery"));
        TestHelper.injectField(mailService, "ui", failing);

        mailService.giveBack(receiver, new ItemStack(Material.DIAMOND, 2));

        verify(dataOperator).insert(any(MailData.class));
        assertThat(countDropped(Material.DIAMOND)).isZero();
    }

    @Test
    @DisplayName("an Error while the mail is written is logged with the items, which are not dropped as well")
    void anErrorWhileStoringLogsTheItems() throws Exception {
        doThrow(new NoClassDefFoundError("zip file closed")).when(dataOperator).insert(any(MailData.class));

        claimWithAFullInventory();

        assertThat(countDropped(Material.DIAMOND)).isZero();
        ArgumentCaptor<String> line = ArgumentCaptor.forClass(String.class);
        verify(log()).error(any(NoClassDefFoundError.class), line.capture());
        assertThat(line.getValue()).contains("itemsBase64=").contains(receiver.getUniqueId().toString());
    }

    @Test
    @DisplayName("more stacks than one mail can hold are split over several mails")
    void manyStacksAreSplitOverSeveralMails() throws Exception {
        ItemStack[] stacks = new ItemStack[45];
        java.util.Arrays.setAll(stacks, i -> new ItemStack(Material.DIAMOND_SWORD));
        fillInventory();
        UiService refusing = mock(UiService.class);
        when(refusing.deliver(any(), any())).thenAnswer(call -> CompletableFuture.completedStage(
                new Delivery(List.of(), List.of(), call.getArgument(1))));
        TestHelper.injectField(mailService, "ui", refusing);

        mailService.giveBack(receiver, stacks);

        ArgumentCaptor<MailData> kept = ArgumentCaptor.forClass(MailData.class);
        verify(dataOperator, org.mockito.Mockito.times(2)).insert(kept.capture());
        assertThat(kept.getAllValues()).extracting(mailService::getItemCount).containsExactly(22, 23);
    }

    // ==================== the pre-existing claimItems descriptor ====================

    /**
     * {@code MailService} is advertised to other plugins in this module's README, so the method a
     * plugin compiled against the previous version calls must keep its descriptor: {@code claimItems}
     * still takes {@code (MailData, Player)} and returns {@code ItemStack[]}, and a refused claim
     * returns no items and gives nothing.
     */
    @Test
    @DisplayName("claimItems keeps its ItemStack[] descriptor for plugins compiled against the previous version")
    void claimItemsKeepsItsDescriptor() throws Exception {
        Method legacy = MailService.class.getMethod("claimItems", MailData.class, org.bukkit.entity.Player.class);
        assertThat(legacy.getReturnType()).isEqualTo(ItemStack[].class);

        MailData refused = mailCarrying(new ItemStack(Material.DIAMOND, 2));
        doThrow(new DataAccessException("connection lost")).doAnswer(rows::updateIf).when(dataOperator).updateIf(any(MailData.class), any(WhereCondition[].class));
        assertThat(mailService.claimItems(refused, receiver)).isEmpty();
        assertThat(countInInventory(Material.DIAMOND)).isZero();
        assertThat(refused.isClaimed()).isFalse();

        assertThat(mailService.claimItems(refused, receiver)).hasSize(1);
        assertThat(countInInventory(Material.DIAMOND)).isEqualTo(2);
    }
}
