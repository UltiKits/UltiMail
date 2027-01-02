package com.ultikits.plugins.mail.commands;

import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.gui.AttachmentSelectorPage;
import com.ultikits.plugins.mail.gui.MailboxGUI;
import com.ultikits.plugins.mail.gui.SentboxGUI;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.plugins.mail.utils.TestScheduler;

import com.ultikits.ultitools.annotations.command.CmdMapping;
import com.ultikits.ultitools.annotations.command.CmdTarget;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for MailCommand.
 * <p>
 * Uses pure Mockito (no MockBukkit) for maximum compatibility.
 * Tests actual command method execution with mocked dependencies.
 */
@DisplayName("MailCommand 测试")
@ExtendWith(MockitoExtension.class)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class MailCommandTest {

    private MailCommand mailCommand;

    @Mock
    private MailService mockMailService;

    @Mock
    private Player player;

    @Mock
    private PlayerInventory playerInventory;

    private UUID playerUuid;

    @BeforeEach
    void setUp() throws Exception {
        // Setup mock UltiToolsPlugin
        UltiToolsPlugin mockPlugin = TestHelper.mockUltiToolsPlugin();

        playerUuid = UUID.randomUUID();
        lenient().when(player.getUniqueId()).thenReturn(playerUuid);
        lenient().when(player.getName()).thenReturn("TestPlayer");
        lenient().when(player.getInventory()).thenReturn(playerInventory);

        // Create command with mock mailService and inject plugin
        mailCommand = new MailCommand(mockMailService);
        TestHelper.injectField(mailCommand, "messages",
                com.ultikits.plugins.mail.utils.TestMessages.keysOnly());
        TestHelper.injectField(mailCommand, "scheduler",
                new com.ultikits.plugins.mail.utils.TestScheduler());
        TestHelper.injectField(mailCommand, "ui", mock(com.ultikits.ultitools.ui.UiService.class));
    }

    @AfterEach
    void tearDown() {
        TestHelper.cleanupMocks();
    }

    // ==================== inbox Tests ====================

    @Test
    void inboxNumbersArePlainDigitsInEnglish() throws Exception {
        TestHelper.injectField(mailCommand, "messages",
                com.ultikits.plugins.mail.utils.TestMessages.forCode("en"));
        MailData last = createTestMail("Last", false, false);
        last.setItems("attachment");
        List<MailData> mails = new ArrayList<>(Collections.nCopies(999, createTestMail("Other", false, false)));
        mails.add(last);
        when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

        mailCommand.inbox(player);
        mailCommand.readByIndex(player, 1000);

        ArgumentCaptor<String> lines = ArgumentCaptor.forClass(String.class);
        verify(player, atLeastOnce()).sendMessage(lines.capture());
        assertThat(lines.getAllValues())
                .filteredOn(line -> line.endsWith("- Last") || line.contains("/mail claim ") || line.contains("/mail delete "))
                .satisfiesExactly(
                        line -> assertThat(line).startsWith("1000. "),
                        line -> assertThat(line).contains("/mail claim 1000 "),
                        line -> assertThat(line).contains("/mail delete 1000 "));
    }

    @Nested
    @DisplayName("inbox 命令测试")
    class InboxCommandTests {

        @Test
        @DisplayName("空收件箱时应该显示空消息")
        void shouldShowEmptyMessageForEmptyInbox() {
            when(mockMailService.getInbox(playerUuid)).thenReturn(new ArrayList<>());

            mailCommand.inbox(player);

            // Should send yellow (empty) message
            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.inbox.empty]")));
        }

        @Test
        @DisplayName("有邮件时应该显示邮件列表")
        void shouldShowMailListWhenHasMails() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender1", false, false));
            mails.add(createTestMail("sender2", true, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            mailCommand.inbox(player);

            // Title message + 2 mail lines + hint = at least 4 messages
            verify(player, atLeast(4)).sendMessage(any(String.class));
        }

        @Test
        @DisplayName("已读邮件应该显示已读状态")
        void shouldShowReadStatus() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender1", true, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            mailCommand.inbox(player);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.inbox.status.read]")
            ));
        }

        @Test
        @DisplayName("未读邮件应该显示未读状态")
        void shouldShowUnreadStatus() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender1", false, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            mailCommand.inbox(player);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.inbox.status.unread]")
            ));
        }

        @Test
        @DisplayName("有附件的邮件应该显示附件标记")
        void shouldShowItemStatus() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender1", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            mailCommand.inbox(player);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.inbox.status.has_items]")
            ));
        }

        @Test
        @DisplayName("已领取附件应该显示已领取标记")
        void shouldShowClaimedStatus() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender1", false, false);
            mail.setItems("base64data");
            mail.setClaimed(true);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            mailCommand.inbox(player);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.inbox.status.claimed]")
            ));
        }

        @Test
        @DisplayName("标题行应显示邮件数量")
        void shouldShowMailCount() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender1", false, false));
            mails.add(createTestMail("sender2", false, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            mailCommand.inbox(player);

            // Title should contain count (i18n returns [mail.inbox.header] and replace {0} with 2)
            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("2")
            ));
        }
    }

    // ==================== sent Tests ====================

    @Nested
    @DisplayName("sent 命令测试")
    class SentCommandTests {

        @Test
        @DisplayName("空发件箱应该显示空消息")
        void shouldShowEmptyForEmptySentbox() {
            when(mockMailService.getSentMails(playerUuid)).thenReturn(new ArrayList<>());

            mailCommand.sent(player);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.sent.empty]")));
        }

        @Test
        @DisplayName("有发出邮件时应该显示列表")
        void shouldShowSentMailsList() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = new MailData();
            mail.setSenderUuid(playerUuid.toString());
            mail.setSenderName("TestPlayer");
            mail.setReceiverUuid("r1");
            mail.setReceiverName("receiver1");
            mail.setSubject("Subject");
            mail.setContent("Content");
            mail.setRead(false);
            mails.add(mail);
            when(mockMailService.getSentMails(playerUuid)).thenReturn(mails);

            mailCommand.sent(player);

            // Title + at least one mail line
            verify(player, atLeast(2)).sendMessage(any(String.class));
        }

        @Test
        @DisplayName("发件箱应显示接收者名称")
        void shouldShowReceiverName() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = new MailData();
            mail.setSenderUuid(playerUuid.toString());
            mail.setSenderName("TestPlayer");
            mail.setReceiverUuid("r1");
            mail.setReceiverName("ReceiverGuy");
            mail.setSubject("Subject");
            mail.setContent("Content");
            mail.setRead(false);
            mails.add(mail);
            when(mockMailService.getSentMails(playerUuid)).thenReturn(mails);

            mailCommand.sent(player);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("ReceiverGuy")
            ));
        }
    }

    private void listInbox() {
        mailCommand.inbox(player);
        clearInvocations(player);
    }

    // ==================== readByIndex Tests ====================

    @Nested
    @DisplayName("read <index> 命令测试")
    class ReadByIndexTests {

        @Test
        @DisplayName("无效索引应该显示错误消息")
        void shouldShowErrorForInvalidIndex() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender", false, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 5);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.error.invalid_index]")));
        }

        @Test
        @DisplayName("索引为0时应该显示错误消息")
        void shouldShowErrorForZeroIndex() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender", false, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 0);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.error.invalid_index]")));
        }

        @Test
        @DisplayName("负数索引应该显示错误消息")
        void shouldShowErrorForNegativeIndex() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender", false, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, -1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.error.invalid_index]")));
        }

        @Test
        @DisplayName("有效索引应该标记为已读")
        void shouldMarkAsRead() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 1);

            verify(mockMailService).markAsRead(mail);
        }

        @Test
        @DisplayName("应该显示邮件详情")
        void shouldShowMailDetails() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("TestSender", false, false);
            mail.setSubject("测试标题");
            mail.setContent("测试内容");
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 1);

            // Should show sender, subject, time, content, delete hint = at least 6 messages
            verify(player, atLeast(6)).sendMessage(any(String.class));
            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("TestSender")));
            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("测试标题")));
            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("测试内容")));
        }

        @Test
        @DisplayName("有命令的邮件应该执行命令")
        void shouldExecuteCommandsWhenPresent() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setCommands("[\"give %player% diamond 1\"]");
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 1);

            verify(mockMailService).executeMailCommands(player, mail);
        }

        @Test
        @DisplayName("无命令的邮件不应执行命令")
        void shouldNotExecuteCommandsWhenNone() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setCommands(null);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 1);

            verify(mockMailService, never()).executeMailCommands(any(), any());
        }

        @Test
        @DisplayName("命令已执行的邮件不应重复执行")
        void shouldNotReExecuteCommands() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setCommands("[\"test\"]");
            mail.setCommandsExecuted(true);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 1);

            verify(mockMailService, never()).executeMailCommands(any(), any());
        }

        @Test
        @DisplayName("有未领取附件的邮件应显示领取提示")
        void shouldShowClaimHintForUnclaimedItems() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 1);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.detail.items_hint]")
            ));
        }

        @Test
        @DisplayName("已领取附件应显示已领取消息")
        void shouldShowClaimedMessage() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(true);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 1);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.detail.items_claimed]")
            ));
        }
    }

    // ==================== claim Tests ====================

    @Nested
    @DisplayName("claim 命令测试")
    class ClaimCommandTests {

        @Test
        @DisplayName("无效索引应该显示错误")
        void shouldShowErrorForInvalidIndex() {
            when(mockMailService.getInbox(playerUuid)).thenReturn(new ArrayList<>());

            listInbox();
            mailCommand.claim(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.error.invalid_index]")));
        }

        @Test
        @DisplayName("已领取的邮件应该显示已领取消息")
        void shouldShowAlreadyClaimedMessage() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(true);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.claim(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.claim.already_claimed]")));
        }

        @Test
        @DisplayName("无附件邮件应该显示无附件消息")
        void shouldShowNoItemsMessage() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems(null);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.claim(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.claim.no_items]")));
        }

        @Test
        @DisplayName("背包空间不足时应显示错误")
        void shouldShowErrorWhenInventoryFull() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.getItemCount(mail)).thenReturn(5);
            // Player inventory full - no empty slots
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{
                mock(ItemStack.class), mock(ItemStack.class)
            });
            // Non-empty items
            for (ItemStack item : playerInventory.getStorageContents()) {
                lenient().when(item.getType()).thenReturn(Material.DIAMOND);
            }

            listInbox();
            mailCommand.claim(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.claim.inventory_full]")));
        }

        @Test
        @DisplayName("成功领取应该显示成功消息")
        void shouldShowSuccessMessage() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.getItemCount(mail)).thenReturn(1);
            // Player has empty slots
            ItemStack airItem = mock(ItemStack.class);
            when(airItem.getType()).thenReturn(Material.AIR);
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{null, airItem});
            // claimItems returns items
            ItemStack diamond = mock(ItemStack.class);
            when(mockMailService.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.claimed(new ItemStack[]{diamond}));

            listInbox();
            mailCommand.claim(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.claim.success_one]")));
        }

        /** An attachment that cannot be read has nothing to hand over, and says so. */
        @Test
        @DisplayName("an attachment that cannot be read is answered as having no attachments, not as a success")
        void shouldReportAnUnreadableAttachmentAsNoItems() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.getItemCount(mail)).thenReturn(0);
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{null});
            when(mockMailService.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.nothingToClaim());

            listInbox();
            mailCommand.claim(player, 1);

            ArgumentCaptor<String> told = ArgumentCaptor.forClass(String.class);
            verify(player, atLeastOnce()).sendMessage(told.capture());
            assertThat(told.getAllValues()).anyMatch(m -> m.contains("[mail.claim.no_items]"));
            assertThat(told.getAllValues()).noneMatch(m -> m.contains("[mail.claim.success"));
        }

        /** An earlier claim can be recorded while this one waits; the service then marks the mail as claimed. */
        @Test
        @DisplayName("a mail that turns out to be claimed already is answered as claimed, not as having no attachments")
        void shouldReportAClaimRecordedInTheMeantimeAsAlreadyClaimed() {
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(mail));
            when(mockMailService.getItemCount(mail)).thenReturn(1);
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{null, null});
            when(mockMailService.claimAttachment(mail, player)).thenAnswer(call -> {
                mail.setClaimed(true);
                return MailService.ClaimResult.nothingToClaim();
            });

            listInbox();
            mailCommand.claim(player, 1);

            ArgumentCaptor<String> told = ArgumentCaptor.forClass(String.class);
            verify(player, atLeastOnce()).sendMessage(told.capture());
            assertThat(told.getAllValues()).anyMatch(m -> m.contains("[mail.claim.already_claimed]"));
            assertThat(told.getAllValues()).noneMatch(m -> m.contains("[mail.claim.no_items]"));
        }

        /**
         * A claim the service refused because its claimed flag could not be written is not a success:
         * nothing was given, and the player is told to try again (UltiKits/UltiMail#31).
         */
        @Test
        @DisplayName("a claim that could not be recorded is reported as refused, never as a success")
        void shouldReportAClaimThatCouldNotBeRecorded() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.getItemCount(mail)).thenReturn(1);
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{null, null});
            when(mockMailService.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.notRecorded());

            listInbox();
            mailCommand.claim(player, 1);

            ArgumentCaptor<String> told = ArgumentCaptor.forClass(String.class);
            verify(player, atLeastOnce()).sendMessage(told.capture());
            assertThat(told.getAllValues()).anyMatch(m -> m.contains("[mail.claim.not_recorded]"));
            assertThat(told.getAllValues()).noneMatch(m -> m.contains("[mail.claim.success"));
        }
    }

    @Test
    void hintsFollowNestedInboxQueuedUntilReadReturns() throws Exception {
        List<Runnable> nestedCommands = new ArrayList<>();
        List<Runnable> nextTick = new ArrayList<>();
        TestScheduler scheduler = new TestScheduler();
        scheduler.entityOverride = nextTick::add;
        TestHelper.injectField(mailCommand, "scheduler", scheduler);

        MailData first = createTestMail("First", false, false);
        first.setCommands("[\"mail inbox\"]");
        first.setItems("attachment");
        MailData second = createTestMail("Second", false, false);
        MailData third = createTestMail("Third", false, false);
        when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(second, first))
                .thenReturn(List.of(third, second, first));
        doAnswer(call -> {
            // Paper queues nested commands until the outer handler has returned.
            nestedCommands.add(() -> mailCommand.inbox(player));
            return null;
        }).when(mockMailService).executeMailCommands(player, first);

        listInbox();
        mailCommand.readByIndex(player, 2);
        nestedCommands.forEach(Runnable::run);
        nextTick.forEach(Runnable::run);

        verify(player, never()).sendMessage("[mail.detail.items_hint] index=2");
        verify(player, never()).sendMessage("[mail.detail.delete_hint] index=2");
        var chat = inOrder(player);
        chat.verify(player).sendMessage("[mail.inbox.hint]");
        chat.verify(player).sendMessage("[mail.detail.items_hint] index=3");
        chat.verify(player).sendMessage("[mail.detail.delete_hint] index=3");
        verify(mockMailService).executeMailCommands(player, first);
    }

    @Test
    void detailHintsFollowInboxRefreshDuringCommandDispatch() {
        MailData first = createTestMail("First", false, false);
        first.setCommands("[\"mail inbox\"]");
        first.setItems("attachment");
        MailData second = createTestMail("Second", false, false);
        MailData third = createTestMail("Third", false, false);
        when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(second, first))
                .thenReturn(List.of(third, second, first));
        doAnswer(call -> {
            mailCommand.inbox(player);
            return null;
        }).when(mockMailService).executeMailCommands(player, first);

        listInbox();
        mailCommand.readByIndex(player, 2);

        verify(player).sendMessage("[mail.detail.items_hint] index=3");
        verify(player).sendMessage("[mail.detail.delete_hint] index=3");
    }

    @Test
    void detailOmitsNumberedHintsWhenRefreshDropsTheMessage() {
        MailData mail = createTestMail("First", false, false);
        mail.setCommands("[\"mail inbox\"]");
        mail.setItems("attachment");
        when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(mail))
                .thenReturn(List.of(mail)).thenReturn(List.of());
        doAnswer(call -> {
            mailCommand.inbox(player);
            return null;
        }).when(mockMailService).executeMailCommands(player, mail);

        listInbox();
        mailCommand.readByIndex(player, 1);

        verify(player).sendMessage("[mail.help.inbox]");
        verify(player, never()).sendMessage(contains("[mail.detail.items_hint]"));
        verify(player, never()).sendMessage(contains("[mail.detail.delete_hint]"));
    }

    @Test
    void arrivalKeepsListedNumbersBoundToFreshRows() {
        MailData first = createTestMail("First", false, false);
        MailData second = createTestMail("Second", false, false);
        MailData third = createTestMail("Third", false, false);
        MailData current = createTestMail("First", true, true);
        current.setId(first.getId());
        when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(second, first))
                .thenReturn(List.of(third, second, current));

        mailCommand.inbox(player);
        mailCommand.readByIndex(player, 2);
        mailCommand.claim(player, 2);
        mailCommand.delete(player, 2);

        verify(mockMailService).markAsRead(same(current));
        verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.claim.already_claimed]")));
        verify(mockMailService).recordDeletion(same(current), eq(playerUuid));
        verify(mockMailService, never()).recordDeletion(same(second), any());
    }

    @Test
    void missingSelectionRequiresRefreshBeforeDeletion() {
        MailData first = createTestMail("First", false, false);
        MailData replacement = createTestMail("Replacement", false, false);
        when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(first))
                .thenReturn(List.of(replacement));

        mailCommand.inbox(player);
        mailCommand.delete(player, 1);
        verify(mockMailService, never()).recordDeletion(any(), any());
        verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.help.inbox]")));

        mailCommand.inbox(player);
        mailCommand.delete(player, 1);
        verify(mockMailService).recordDeletion(replacement, playerUuid);
    }

    @Test
    void reconnectWithSameUuidRequiresNewListing() {
        Player rejoined = mock(Player.class);
        when(rejoined.getUniqueId()).thenReturn(playerUuid);
        MailData mail = createTestMail("First", false, false);
        when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(mail));

        mailCommand.inbox(player);
        mailCommand.delete(rejoined, 1);

        verify(mockMailService, never()).recordDeletion(any(), any());
        verify(rejoined).sendMessage("[mail.help.inbox]");

        mailCommand.inbox(rejoined);
        mailCommand.delete(rejoined, 1);
        verify(mockMailService).recordDeletion(mail, playerUuid);
    }

    @Test
    void noListingCannotSelectAnUnseenMail() {
        lenient().when(mockMailService.getInbox(playerUuid))
                .thenReturn(List.of(createTestMail("Unseen", false, false)));

        mailCommand.delete(player, 1);

        verify(mockMailService, never()).recordDeletion(any(), any());
        verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.help.inbox]")));
    }

    // ==================== delete Tests ====================

    @Nested
    @DisplayName("delete 命令测试")
    class DeleteCommandTests {

        @Test
        @DisplayName("无效索引应该显示错误")
        void shouldShowErrorForInvalidIndex() {
            when(mockMailService.getInbox(playerUuid)).thenReturn(new ArrayList<>());

            listInbox();
            mailCommand.delete(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.error.invalid_index]")));
        }

        @Test
        @DisplayName("有未领取附件时应该拒绝删除")
        void shouldRejectDeleteWithUnclaimedItems() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.delete(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.claim_first]")));
            verify(mockMailService, never()).recordDeletion(any(), any());
        }

        @Test
        @DisplayName("无附件邮件应该成功删除")
        void shouldDeleteMailWithoutItems() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.recordDeletion(mail, playerUuid)).thenReturn(true);

            listInbox();
            mailCommand.delete(player, 1);

            verify(mockMailService).recordDeletion(mail, playerUuid);
            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.success]")));
        }

        @Test
        @DisplayName("已领取附件的邮件应该成功删除")
        void shouldDeleteMailWithClaimedItems() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(true);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.recordDeletion(mail, playerUuid)).thenReturn(true);

            listInbox();
            mailCommand.delete(player, 1);

            verify(mockMailService).recordDeletion(mail, playerUuid);
            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.success]")));
        }
    }

    // ==================== deleteAll Tests ====================

    @Nested
    @DisplayName("delall 命令测试")
    class DeleteAllTests {

        @Test
        @DisplayName("应该调用 deleteAllFromInbox")
        void shouldCallDeleteAll() {
            when(mockMailService.deleteAllFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(5, 0));

            mailCommand.deleteAll(player);

            verify(mockMailService).deleteAllFromInbox(playerUuid);
            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("5")));
        }

        @Test
        @DisplayName("零删除时仍应显示消息")
        void shouldShowMessageForZeroDeletes() {
            when(mockMailService.deleteAllFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(0, 0));

            mailCommand.deleteAll(player);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("0")));
        }
    }

    @Nested
    @DisplayName("English command texts")
    class EnglishTexts {
        private List<String> told() {
            ArgumentCaptor<String> lines = ArgumentCaptor.forClass(String.class);
            verify(player, atLeastOnce()).sendMessage(lines.capture());
            return lines.getAllValues();
        }

        @BeforeEach
        void english() throws Exception {
            TestHelper.injectField(mailCommand, "messages", com.ultikits.plugins.mail.utils.TestMessages.forCode("en"));
        }

        private MailData gift() {
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(mail));
            when(mockMailService.getItemCount(mail)).thenReturn(1);
            return mail;
        }

        @Test
        void claimingOneItemUsesTheSingular() {
            MailData mail = gift();
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{null});
            when(mockMailService.claimAttachment(mail, player))
                    .thenReturn(MailService.ClaimResult.claimed(new ItemStack[]{mock(ItemStack.class)}));
            listInbox();
            mailCommand.claim(player, 1);
            assertThat(told()).contains("Successfully claimed 1 item!");
        }

        @Test
        void oneMissingSlotUsesTheSingular() {
            gift();
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[0]);
            listInbox();
            mailCommand.claim(player, 1);
            assertThat(told()).contains("Inventory full! Need 1 empty slot");
        }

        @Test
        void attachmentMarkerIsFollowedByOneSpace() {
            MailData plain = createTestMail("Steve", true, false);
            plain.setSubject("Hello");
            MailData gift = createTestMail("Alex", false, false);
            gift.setSubject("Gift");
            gift.setItems("base64data");
            when(mockMailService.getInbox(playerUuid)).thenReturn(List.of(plain, gift));
            mailCommand.inbox(player);
            assertThat(told()).contains("1. [Read] Hello - Steve", "2. [Unread] Gift [Has Items] - Alex");
        }

        @Test
        void deletingAllSaysHowManyMailsWithAttachmentsStay() {
            when(mockMailService.deleteAllFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(2, 0, 3));
            mailCommand.deleteAll(player);
            assertThat(told()).containsExactly("Mails deleted: 2",
                    "Mails kept because their attachments are unclaimed: 3");
        }

        @Test
        void deletingReadSaysHowManyMailsWithAttachmentsStay() {
            when(mockMailService.deleteReadFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(0, 0, 1));
            mailCommand.deleteRead(player);
            assertThat(told()).containsExactly("Mails deleted: 0",
                    "Mails kept because their attachments are unclaimed: 1");
        }
    }

    // ==================== deletion not recorded (UltiKits/UltiMail#38) ====================

    @Nested
    @DisplayName("A deletion the storage cannot record is reported (UltiKits/UltiMail#38)")
    class DeleteNotRecordedTests {

        @Test
        @DisplayName("/mail delete says the mail was not deleted instead of claiming success")
        void deleteReportsNotRecorded() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.recordDeletion(mail, playerUuid)).thenReturn(false);

            listInbox();
            mailCommand.delete(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.not_recorded]")));
            verify(player, never()).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.success]")));
        }

        @Test
        @DisplayName("/mail delall reports how many were deleted and how many were not")
        void deleteAllReportsBothCounts() {
            when(mockMailService.deleteAllFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(2, 1));

            mailCommand.deleteAll(player);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.all_success]") && msg.contains("count=2")));
            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.batch_not_recorded]")));
        }

        @Test
        @DisplayName("/mail delread reports how many were deleted and how many were not")
        void deleteReadReportsBothCounts() {
            when(mockMailService.deleteReadFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(0, 3));

            mailCommand.deleteRead(player);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.read_success]") && msg.contains("count=0")));
            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.batch_not_recorded]")));
        }

        @Test
        @DisplayName("POSITIVE CONTROL: with every deletion recorded there is no not-recorded line")
        void noNotRecordedLineWhenAllRecorded() {
            when(mockMailService.deleteAllFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(2, 0));

            mailCommand.deleteAll(player);

            verify(player, never()).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.delete.batch_not_recorded]")));
        }
    }

    // ==================== deleteRead Tests ====================

    @Nested
    @DisplayName("delread 命令测试")
    class DeleteReadTests {

        @Test
        @DisplayName("应该调用 deleteReadFromInbox")
        void shouldCallDeleteRead() {
            when(mockMailService.deleteReadFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(3, 0));

            mailCommand.deleteRead(player);

            verify(mockMailService).deleteReadFromInbox(playerUuid);
            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("3")));
        }
    }

    // ==================== sendAll Tests ====================

    @Nested
    @DisplayName("sendall 命令测试")
    class SendAllTests {

        @Test
        @DisplayName("应该调用 sendToAll")
        void shouldCallSendToAll() {
            mailCommand.sendAll(player, "广播内容");

            verify(mockMailService).sendToAll(player, "广播内容", null);
        }
    }

    // ==================== help Tests ====================

    @Nested
    @DisplayName("help 命令测试")
    class HelpTests {

        @Test
        @DisplayName("帮助命令应该显示帮助信息")
        void shouldShowHelpMessage() {
            mailCommand.help(player);

            // Help should send multiple lines
            verify(player, atLeast(5)).sendMessage(any(String.class));
        }

        @Test
        @DisplayName("under language: en the help lists /mail sentgui, and no line shows its command twice (UltiKits/UltiMail#21)")
        @SuppressWarnings("PMD.AvoidAccessibilityAlteration")
        void helpListsSentguiOnce() throws Exception {
            com.ultikits.plugins.mail.utils.TestMessages en =
                    com.ultikits.plugins.mail.utils.TestMessages.forCode("en");
            TestHelper.injectField(mailCommand, "messages", en);
            when(player.hasPermission("ultimail.admin.sendall")).thenReturn(true);

            mailCommand.help(player);

            ArgumentCaptor<String> lines = ArgumentCaptor.forClass(String.class);
            verify(player, atLeast(1)).sendMessage(lines.capture());
            assertThat(lines.getAllValues()).contains(en.plain("mail.help.sentgui"));
            for (String line : lines.getAllValues()) {
                int dash = line.indexOf(" - ");
                if (dash > 0) {
                    assertThat(line.substring(dash + 3)).as("line %s", line)
                            .doesNotContain(line.substring(0, dash));
                }
            }
        }

        @Test
        @DisplayName("有管理员权限时应显示管理员命令")
        void shouldShowAdminCommandsForAdmins() {
            when(player.hasPermission("ultimail.admin.sendall")).thenReturn(true);

            mailCommand.help(player);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("sendall")
            ));
        }

        @Test
        @DisplayName("无管理员权限时不应显示管理员命令")
        void shouldNotShowAdminCommandsForRegularPlayers() {
            when(player.hasPermission("ultimail.admin.sendall")).thenReturn(false);

            mailCommand.help(player);

            verify(player).sendMessage("[mail.help.inbox]");
            verify(player, never()).sendMessage("[mail.help.sendall]");
        }

        @Test
        @DisplayName("handleHelp 应该接受 CommandSender")
        void shouldAcceptCommandSender() {
            // Verify help() method sends messages to the player
            when(player.hasPermission("ultimail.admin.sendall")).thenReturn(false);

            mailCommand.help(player);

            verify(player, atLeast(1)).sendMessage(any(String.class));
        }
    }

    // ==================== Annotation Tests ====================

    @Nested
    @DisplayName("注解配置测试")
    class AnnotationTests {

        @Test
        @DisplayName("类应该有 @CmdExecutor 注解")
        void shouldHaveCmdExecutorAnnotation() {
            assertThat(MailCommand.class.isAnnotationPresent(
                com.ultikits.ultitools.annotations.command.CmdExecutor.class
            )).isTrue();
        }

        @Test
        @DisplayName("@CmdExecutor 应该有正确的别名")
        void shouldHaveCorrectAliases() {
            com.ultikits.ultitools.annotations.command.CmdExecutor annotation =
                MailCommand.class.getAnnotation(
                    com.ultikits.ultitools.annotations.command.CmdExecutor.class
                );

            assertThat(annotation.alias()).contains("mail", "inbox");
        }

        @Test
        @DisplayName("@CmdExecutor 应该有正确的权限")
        void shouldHaveCorrectPermission() {
            com.ultikits.ultitools.annotations.command.CmdExecutor annotation =
                MailCommand.class.getAnnotation(
                    com.ultikits.ultitools.annotations.command.CmdExecutor.class
                );

            assertThat(annotation.permission()).isEmpty();
            for (var method : MailCommand.class.getDeclaredMethods()) {
                CmdMapping mapping = method.getAnnotation(CmdMapping.class);
                if (mapping != null) {
                    String expected = switch (mapping.format()) {
                        case "recall <message...>" -> "ultimail.recall";
                        case "sendall <content...>" -> "ultimail.admin.sendall";
                        default -> "ultimail.use";
                    };
                    assertThat(mapping.permission()).as(method.getName()).isEqualTo(expected);
                }
            }
        }

        @Test
        void onlyRecallAlsoAcceptsConsoleSenders() {
            assertThat(MailCommand.class.getAnnotation(CmdTarget.class)).isNull();
            for (var method : MailCommand.class.getDeclaredMethods()) {
                CmdMapping mapping = method.getAnnotation(CmdMapping.class);
                if (mapping == null) {
                    continue;
                }
                CmdTarget target = method.getAnnotation(CmdTarget.class);
                if (mapping.format().equals("recall <message...>")) {
                    assertThat(target).isNull();
                } else {
                    assertThat(target.value()).as(mapping.format()).isEqualTo(CmdTarget.CmdTargetType.PLAYER);
                }
            }
        }
    }

    // ==================== countEmptySlots Tests ====================

    @Nested
    @DisplayName("countEmptySlots 测试 (间接测试)")
    class CountEmptySlotsTests {

        @Test
        @DisplayName("空背包应该有足够空间")
        void shouldCountAllSlotsAsEmpty() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.getItemCount(mail)).thenReturn(2);
            // All null = empty
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{null, null, null});
            ItemStack diamond = mock(ItemStack.class);
            when(mockMailService.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.claimed(new ItemStack[]{diamond}));

            listInbox();
            mailCommand.claim(player, 1);

            verify(mockMailService).claimAttachment(mail, player);
        }

        @Test
        @DisplayName("AIR物品应被视为空槽位")
        void shouldCountAirSlotsAsEmpty() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.getItemCount(mail)).thenReturn(1);
            ItemStack airItem = mock(ItemStack.class);
            when(airItem.getType()).thenReturn(Material.AIR);
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{airItem, null});
            ItemStack diamond = mock(ItemStack.class);
            when(mockMailService.claimAttachment(mail, player)).thenReturn(MailService.ClaimResult.claimed(new ItemStack[]{diamond}));

            listInbox();
            mailCommand.claim(player, 1);

            verify(mockMailService).claimAttachment(mail, player);
        }

        @Test
        @DisplayName("满背包应该拒绝领取")
        void shouldRejectWhenInventoryCompletelyFull() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems("base64data");
            mail.setClaimed(false);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);
            when(mockMailService.getItemCount(mail)).thenReturn(3);
            ItemStack stone = mock(ItemStack.class);
            when(stone.getType()).thenReturn(Material.STONE);
            when(playerInventory.getStorageContents()).thenReturn(new ItemStack[]{stone, stone});

            listInbox();
            mailCommand.claim(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.claim.inventory_full]")));
            verify(mockMailService, never()).claimAttachment(any(), any());
        }
    }

    // ==================== readByIndex edge cases ====================

    @Nested
    @DisplayName("readByIndex 边界测试")
    class ReadByIndexEdgeCaseTests {

        @Test
        @DisplayName("邮件无附件时不显示附件相关信息")
        void shouldNotShowItemInfoWhenNoItems() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = createTestMail("sender", false, false);
            mail.setItems(null);
            mails.add(mail);
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 1);

            // Should not contain items hints
            verify(player, never()).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.detail.items_hint]") || msg.contains("[mail.detail.items_claimed]")
            ));
        }

        @Test
        @DisplayName("空收件箱读取任何索引都应失败")
        void shouldFailForEmptyInbox() {
            when(mockMailService.getInbox(playerUuid)).thenReturn(new ArrayList<>());

            listInbox();
            mailCommand.readByIndex(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.error.invalid_index]")));
        }

        @Test
        @DisplayName("最后一个索引应该成功读取")
        void shouldReadLastIndex() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender1", false, false));
            mails.add(createTestMail("sender2", false, false));
            mails.add(createTestMail("sender3", false, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.readByIndex(player, 3);

            verify(mockMailService).markAsRead(mails.get(2));
        }
    }

    // ==================== sent edge cases ====================

    @Nested
    @DisplayName("sent 边界测试")
    class SentEdgeCaseTests {

        @Test
        @DisplayName("已读发件应显示已读状态")
        void shouldShowReadStatusForSentMail() {
            List<MailData> mails = new ArrayList<>();
            MailData mail = new MailData();
            mail.setSenderUuid(playerUuid.toString());
            mail.setSenderName("TestPlayer");
            mail.setReceiverUuid("r1");
            mail.setReceiverName("receiver1");
            mail.setSubject("Subject");
            mail.setContent("Content");
            mail.setRead(true);
            mails.add(mail);
            when(mockMailService.getSentMails(playerUuid)).thenReturn(mails);

            mailCommand.sent(player);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.sent.status.read]")
            ));
        }

        @Test
        @DisplayName("发件箱标题应显示邮件数量")
        void shouldShowSentMailCount() {
            List<MailData> mails = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                MailData mail = new MailData();
                mail.setSenderUuid(playerUuid.toString());
                mail.setSenderName("TestPlayer");
                mail.setReceiverUuid("r" + i);
                mail.setReceiverName("receiver" + i);
                mail.setSubject("Subject" + i);
                mail.setContent("Content");
                mail.setRead(false);
                mails.add(mail);
            }
            when(mockMailService.getSentMails(playerUuid)).thenReturn(mails);

            mailCommand.sent(player);

            verify(player, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("3")
            ));
        }
    }

    // ==================== delete edge cases ====================

    @Nested
    @DisplayName("delete 边界测试")
    class DeleteEdgeCaseTests {

        @Test
        @DisplayName("空收件箱删除应失败")
        void shouldFailForEmptyInboxDelete() {
            when(mockMailService.getInbox(playerUuid)).thenReturn(new ArrayList<>());

            listInbox();
            mailCommand.delete(player, 1);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.error.invalid_index]")));
        }

        @Test
        @DisplayName("超出范围索引删除应失败")
        void shouldFailForOutOfRangeDeleteIndex() {
            List<MailData> mails = new ArrayList<>();
            mails.add(createTestMail("sender", false, false));
            when(mockMailService.getInbox(playerUuid)).thenReturn(mails);

            listInbox();
            mailCommand.delete(player, 2);

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.error.invalid_index]")));
        }
    }

    // ==================== MailService interaction Tests ====================

    @Nested
    @DisplayName("MailService 交互测试")
    class MailServiceInteractionTests {

        @Test
        @DisplayName("inbox 应该使用正确的玩家UUID调用 getInbox")
        void shouldCallGetInboxWithCorrectUuid() {
            when(mockMailService.getInbox(playerUuid)).thenReturn(new ArrayList<>());

            mailCommand.inbox(player);

            verify(mockMailService).getInbox(playerUuid);
        }

        @Test
        @DisplayName("sent 应该使用正确的玩家UUID调用 getSentMails")
        void shouldCallGetSentMailsWithCorrectUuid() {
            when(mockMailService.getSentMails(playerUuid)).thenReturn(new ArrayList<>());

            mailCommand.sent(player);

            verify(mockMailService).getSentMails(playerUuid);
        }

        @Test
        @DisplayName("deleteAll 应该使用正确的玩家UUID")
        void shouldCallDeleteAllWithCorrectUuid() {
            when(mockMailService.deleteAllFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(0, 0));

            mailCommand.deleteAll(player);

            verify(mockMailService).deleteAllFromInbox(playerUuid);
        }

        @Test
        @DisplayName("deleteRead 应该使用正确的玩家UUID")
        void shouldCallDeleteReadWithCorrectUuid() {
            when(mockMailService.deleteReadFromInbox(playerUuid)).thenReturn(new MailService.DeleteResult(0, 0));

            mailCommand.deleteRead(player);

            verify(mockMailService).deleteReadFromInbox(playerUuid);
        }
    }

    // ==================== GUI opener Tests ====================

    @Nested
    @DisplayName("GUI 打开命令测试")
    class GuiOpenerTests {

        // MailboxGUI/SentboxGUI are `gui`-package classes excluded from the coverage
        // gate by pom.xml's `<exclude>**/gui/**</exclude>`; their own construction
        // needs a live obliviate-invs
        // InventoryAPI, which this module cannot stand up outside MockBukkit.
        // mockConstruction replaces the constructor with a no-op mock so the
        // *calling* method here (openInboxGUI/openSentboxGUI, both plain MailCommand
        // methods, not gui/ code) can be pinned: it constructs the right GUI class
        // with the right arguments and opens it, without ever running a line of the
        // excluded class itself.

        @Test
        @DisplayName("openInboxGUI 应构造并打开 MailboxGUI")
        void shouldConstructAndOpenMailboxGui() {
            try (MockedConstruction<MailboxGUI> mocked = mockConstruction(MailboxGUI.class)) {
                mailCommand.openInboxGUI(player);

                assertThat(mocked.constructed()).hasSize(1);
                verify(mocked.constructed().get(0)).open();
            }
        }

        @Test
        @DisplayName("openSentboxGUI 应构造并打开 SentboxGUI")
        void shouldConstructAndOpenSentboxGui() {
            try (MockedConstruction<SentboxGUI> mocked = mockConstruction(SentboxGUI.class)) {
                mailCommand.openSentboxGUI(player);

                assertThat(mocked.constructed()).hasSize(1);
                verify(mocked.constructed().get(0)).open();
            }
        }
    }

    // ==================== sendAllWithItems Tests ====================

    @Nested
    @DisplayName("sendAllWithItems 命令测试")
    class SendAllWithItemsTests {

        // Same mockConstruction technique as GuiOpenerTests: AttachmentSelectorPage
        // is excluded gui/ code, so its constructor is replaced with a no-op mock
        // and the two callback lambdas sendAllWithItems builds are captured and
        // invoked directly to pin MailCommand's own dispatch logic.
        private List<Object> capturedArgs;

        private void openAdminAttachmentSelector() {
            MailConfig mockConfig = mock(MailConfig.class);
            when(mockConfig.getMaxItems()).thenReturn(27);
            when(mockMailService.getConfig()).thenReturn(mockConfig);
            capturedArgs = new ArrayList<>();
            try (MockedConstruction<AttachmentSelectorPage> mocked = mockConstruction(
                    AttachmentSelectorPage.class,
                    (mock, context) -> capturedArgs.addAll(context.arguments()))) {
                mailCommand.sendAllWithItems(player, "广播内容");
                assertThat(mocked.constructed()).hasSize(1);
            }
        }

        @SuppressWarnings("unchecked")
        private Consumer<ItemStack[]> onConfirmCallback() {
            return (Consumer<ItemStack[]>) capturedArgs.get(5);
        }

        private Runnable onCancelCallback() {
            return (Runnable) capturedArgs.get(6);
        }

        @Test
        @DisplayName("选择了有效物品时应带附件群发并提示数量")
        void shouldBroadcastWithAttachmentAndCountHint() {
            openAdminAttachmentSelector();

            ItemStack diamond = mock(ItemStack.class);
            ItemStack[] items = {diamond};
            when(mockMailService.trySendToAll(player, "广播内容", items)).thenReturn(true);
            onConfirmCallback().accept(items);

            verify(mockMailService).trySendToAll(player, "广播内容", items);
            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.send.attachment_added]")));
        }

        @Test
        @DisplayName("未选择物品(null)时应无附件群发")
        void shouldBroadcastWithoutAttachmentWhenItemsNull() {
            openAdminAttachmentSelector();

            onConfirmCallback().accept(null);

            verify(mockMailService).sendToAll(player, "广播内容", null);
        }

        @Test
        @DisplayName("选择了空物品数组时应无附件群发")
        void shouldBroadcastWithoutAttachmentWhenItemsEmpty() {
            openAdminAttachmentSelector();

            onConfirmCallback().accept(new ItemStack[0]);

            verify(mockMailService).sendToAll(player, "广播内容", null);
        }

        @Test
        @DisplayName("取消选择时应显示已取消消息")
        void shouldShowCancelledMessageWhenCancelled() {
            openAdminAttachmentSelector();

            onCancelCallback().run();

            verify(player).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.send.cancelled]")));
            verify(mockMailService, never()).sendToAll(any(), anyString(), any());
        }
    }

    // Helper methods
    private MailData createTestMail(String senderName, boolean read, boolean claimed) {
        MailData mail = new MailData();
        mail.setId(UUID.randomUUID().toString());
        mail.setSenderUuid("sender-uuid");
        mail.setSenderName(senderName);
        mail.setReceiverUuid(playerUuid.toString());
        mail.setReceiverName("TestPlayer");
        mail.setSubject("Test Subject");
        mail.setContent("Test Content");
        mail.setSentTime(System.currentTimeMillis());
        mail.setRead(read);
        mail.setClaimed(claimed);
        return mail;
    }
}
