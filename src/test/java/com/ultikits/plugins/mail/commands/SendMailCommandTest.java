package com.ultikits.plugins.mail.commands;

import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.command.CmdMapping;
import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.gui.AttachmentSelectorPage;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.utils.TestHelper;

import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.conversations.Conversation;
import org.bukkit.conversations.ConversationAbandonedEvent;
import org.bukkit.conversations.ConversationCanceller;
import org.bukkit.conversations.ConversationFactory;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for SendMailCommand.
 * <p>
 * Uses pure Mockito (no MockBukkit) for maximum compatibility.
 * Tests focus on command structure, permissions, and item handling logic.
 */
@DisplayName("SendMailCommand 测试")
@ExtendWith(MockitoExtension.class)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class SendMailCommandTest {

    private static final UUID RECEIVER = UUID.randomUUID();

    private SendMailCommand command;

    @Mock
    private MailService mockMailService;

    @Mock
    private Plugin mockPlugin;

    @Mock
    private Player sender;

    @Mock
    private PlayerInventory senderInventory;

    @Mock
    private Server mockServer;

    @Mock
    private BukkitScheduler mockScheduler;

    @Mock
    private BukkitTask mockTask;

    private UUID senderUuid;

    @BeforeEach
    void setUp() throws Exception {
        // Setup mock UltiToolsPlugin
        UltiToolsPlugin mockUltiPlugin = TestHelper.mockUltiToolsPlugin();

        senderUuid = UUID.randomUUID();
        lenient().when(sender.getUniqueId()).thenReturn(senderUuid);
        lenient().when(sender.getName()).thenReturn("SenderPlayer");
        lenient().when(sender.getInventory()).thenReturn(senderInventory);
        lenient().when(sender.isOnline()).thenReturn(true);

        // Conversation.begin()/ConversationFactory.buildConversation() reach into
        // plugin.getServer().getScheduler() to arm the inactivity canceller's timeout
        // task -- a real Bukkit code path, not something SendMailCommand itself calls.
        // Without these, buildConversation() throws a bare NullPointerException before
        // any command-level behaviour can be observed.
        lenient().when(mockPlugin.getServer()).thenReturn(mockServer);
        lenient().when(mockServer.getScheduler()).thenReturn(mockScheduler);
        lenient().when(mockScheduler.scheduleSyncDelayedTask(any(), any(Runnable.class), anyLong()))
            .thenReturn(1);
        lenient().when(mockScheduler.runTaskLater(any(), any(Runnable.class), anyLong()))
            .thenReturn(mockTask);

        // Create command and inject dependencies
        TestHelper.answerSends(mockMailService);
        command = new SendMailCommand(mockMailService, mockPlugin);
        TestHelper.injectField(command, "messages",
                com.ultikits.plugins.mail.utils.TestMessages.keysOnly());
        TestHelper.injectField(command, "scheduler",
                new com.ultikits.plugins.mail.utils.TestScheduler());
        TestHelper.injectField(command, "ui", mock(com.ultikits.ultitools.ui.UiService.class));
    }

    @AfterEach
    void tearDown() {
        TestHelper.cleanupMocks();
    }

    // ==================== sendMailWithItems Tests ====================

    @Nested
    @DisplayName("附件发送测试")
    class AttachmentSendTests {

        @Test
        @DisplayName("普通玩家主手为空时应该显示错误")
        void shouldShowErrorWhenMainHandEmpty() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(false);
            ItemStack airItem = mock(ItemStack.class);
            when(airItem.getType()).thenReturn(Material.AIR);
            when(senderInventory.getItemInMainHand()).thenReturn(airItem);

            command.sendMailWithItems(sender, "receiver", "subject");

            verify(sender).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.send.no_item_in_hand]")));
        }

        @Test
        @DisplayName("普通玩家应该使用主手物品并清空主手")
        void shouldUseMainHandItemAndClearHand() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(false);
            ItemStack diamond = mock(ItemStack.class);
            when(diamond.getType()).thenReturn(Material.DIAMOND);
            // The command compares the item in the hand with the one it copied; a mock equals only itself.
            ItemStack clonedDiamond = diamond;
            when(diamond.clone()).thenReturn(clonedDiamond);
            when(senderInventory.getItemInMainHand()).thenReturn(diamond);

            // This will try to start a conversation which will fail on mock plugin,
            // but we can verify item was taken
            try {
                command.sendMailWithItems(sender, "receiver", "subject");
            } catch (Exception e) {
                // Expected since ConversationFactory may not work with mock plugin
            }

            verify(senderInventory).setItemInMainHand(null);
        }
    }

    // ==================== admin attachment-selector callback Tests ====================

    @Nested
    @DisplayName("管理员附件选择回调测试")
    class AdminAttachmentCallbackTests {

        // AttachmentSelectorPage is a `gui`-package class excluded from the coverage
        // gate by pom.xml's `<exclude>**/gui/**</exclude>`, and genuinely cannot be
        // constructed here -- its base class needs
        // a live obliviate-invs InventoryAPI/Bukkit inventory. The module's own
        // AttachmentSelectorPageTest exercises it under MockBukkit and is no longer
        // @Disabled: the move onto mockbukkit-v1.21 re-enabled it. This class deliberately
        // stays on pure Mockito and bootstraps no server, so a live inventory is still out of
        // reach here. What IS in scope and in this class (not AttachmentSelectorPage's own gui/
        // code) is the pair of callback lambdas `sendMailWithItems` builds and hands to that
        // constructor.
        // mockConstruction replaces the constructor with a no-op mock and hands back
        // the exact arguments passed to it -- including those two lambdas -- so their
        // bodies can be invoked and pinned directly without ever running a line of the
        // excluded GUI class itself.
        private List<Object> capturedArgs;

        private void openAdminAttachmentSelector() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(true);
            MailConfig config = new MailConfig();
            lenient().when(mockMailService.getConfig()).thenReturn(config);
            capturedArgs = new ArrayList<>();
            try (MockedConstruction<AttachmentSelectorPage> mocked = mockConstruction(
                    AttachmentSelectorPage.class,
                    (mock, context) -> capturedArgs.addAll(context.arguments()))) {
                command.sendMailWithItems(sender, "receiver", "subject");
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

        /**
         * The selector's limit is the configured {@code max-items}, the same limit the send is
         * checked against, so its shift-click and drag guard refuses exactly what the send would.
         * It used to be a hard-coded 45: on the default 27 the page accepted attachments 28 to 45
         * that the send then rejected, handing everything back.
         */
        @Test
        @DisplayName("the admin attachment selector takes its limit from max-items")
        void selectorLimitIsTheConfiguredMaxItems() {
            openAdminAttachmentSelector();

            assertThat(capturedArgs.get(4)).isEqualTo(new MailConfig().getMaxItems());
            assertThat(new MailConfig().getMaxItems()).as("POSITIVE CONTROL: the default differs from 45").isNotEqualTo(45);
        }

        @Test
        @DisplayName("未选择物品(null)时应无附件发送")
        void shouldSendWithoutAttachmentWhenItemsNull() {
            openAdminAttachmentSelector();

            onConfirmCallback().accept(null);

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            assertThat(captor.getValue().getContext().getSessionData("attachItems")).isNull();
        }

        @Test
        @DisplayName("全部为空气方块的选择应视为无附件")
        void shouldSendWithoutAttachmentWhenAllItemsAreAir() {
            openAdminAttachmentSelector();

            ItemStack air = mock(ItemStack.class);
            when(air.getType()).thenReturn(Material.AIR);
            onConfirmCallback().accept(new ItemStack[]{air, null});

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            assertThat(captor.getValue().getContext().getSessionData("attachItems")).isNull();
        }

        @Test
        @DisplayName("选择了有效物品时应以附件启动会话")
        void shouldSendWithValidAttachment() {
            openAdminAttachmentSelector();

            ItemStack diamond = mock(ItemStack.class);
            when(diamond.getType()).thenReturn(Material.DIAMOND);
            onConfirmCallback().accept(new ItemStack[]{diamond});

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            assertThat((ItemStack[]) captor.getValue().getContext().getSessionData("attachItems"))
                .containsExactly(diamond);
        }

        @Test
        @DisplayName("取消选择时应显示已取消消息")
        void shouldShowCancelledMessageWhenCancelled() {
            openAdminAttachmentSelector();

            onCancelCallback().run();

            verify(sender).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.send.cancelled]")));
        }
    }

    // ==================== help Tests ====================

    @Nested
    @DisplayName("帮助命令测试")
    class HelpTests {

        @Test
        @DisplayName("under language: en each /sendmail help line shows its command once (UltiKits/UltiMail#21's class)")
        @SuppressWarnings("PMD.AvoidAccessibilityAlteration")
        void helpLinesShowTheirCommandOnce() throws Exception {
            com.ultikits.plugins.mail.utils.TestMessages en =
                    com.ultikits.plugins.mail.utils.TestMessages.forCode("en");
            TestHelper.injectField(command, "messages", en);

            command.handleHelp(sender);

            org.mockito.ArgumentCaptor<String> lines = org.mockito.ArgumentCaptor.forClass(String.class);
            verify(sender, atLeast(1)).sendMessage(lines.capture());
            assertThat(lines.getAllValues()).contains(en.plain("mail.help.sendmail.attach"));
            for (String line : lines.getAllValues()) {
                int dash = line.indexOf(" - ");
                if (dash > 0) {
                    assertThat(line.substring(dash + 3)).as("line %s", line)
                            .doesNotContain(line.substring(0, dash));
                }
            }
        }

        @Test
        @DisplayName("帮助命令应该显示信息")
        void shouldShowHelpInfo() {
            command.handleHelp(sender);

            verify(sender, atLeast(3)).sendMessage(any(String.class));
        }

        @Test
        @DisplayName("帮助应包含 sendmail 命令")
        void shouldContainSendmailCommand() {
            command.handleHelp(sender);

            // keys-only doubles print the key, not the command line; the /sendmail usage lines are
            // mail.help.sendmail.header/.text/.attach.
            verify(sender, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.help.sendmail.")
            ));
        }

        @Test
        @DisplayName("帮助应包含 attach 关键字")
        void shouldContainAttachKeyword() {
            command.handleHelp(sender);

            verify(sender, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("attach")
            ));
        }
    }

    // ==================== Annotation Tests ====================

    @Nested
    @DisplayName("注解配置测试")
    class AnnotationTests {

        @Test
        @DisplayName("类应该有 @CmdExecutor 注解")
        void shouldHaveCmdExecutorAnnotation() {
            assertThat(SendMailCommand.class.isAnnotationPresent(
                com.ultikits.ultitools.annotations.command.CmdExecutor.class
            )).isTrue();
        }

        @Test
        @DisplayName("@CmdExecutor 应该有正确的别名")
        void shouldHaveCorrectAliases() {
            com.ultikits.ultitools.annotations.command.CmdExecutor annotation =
                SendMailCommand.class.getAnnotation(
                    com.ultikits.ultitools.annotations.command.CmdExecutor.class
                );

            assertThat(annotation.alias()).contains("sendmail", "sm");
        }

        @Test
        @DisplayName("@CmdExecutor 应该有正确的权限")
        void shouldHaveCorrectPermission() {
            com.ultikits.ultitools.annotations.command.CmdExecutor annotation =
                SendMailCommand.class.getAnnotation(
                    com.ultikits.ultitools.annotations.command.CmdExecutor.class
                );

            assertThat(annotation.permission()).isEqualTo("ultimail.send");
        }

        @Test
        @DisplayName("类应该有 @CmdTarget(PLAYER) 注解")
        void shouldHavePlayerTarget() {
            com.ultikits.ultitools.annotations.command.CmdTarget annotation =
                SendMailCommand.class.getAnnotation(
                    com.ultikits.ultitools.annotations.command.CmdTarget.class
                );

            assertThat(annotation).isNotNull();
            assertThat(annotation.value()).isEqualTo(
                com.ultikits.ultitools.annotations.command.CmdTarget.CmdTargetType.PLAYER
            );
        }

        @Test
        @DisplayName("应该继承 BaseCommandExecutor")
        void shouldExtendBaseCommandExecutor() {
            assertThat(com.ultikits.ultitools.abstracts.command.BaseCommandExecutor.class)
                .isAssignableFrom(SendMailCommand.class);
        }
    }

    // ==================== ContentPrompt Tests ====================

    @Nested
    @DisplayName("ContentPrompt 内部类测试")
    class ContentPromptTests {

        @Test
        @DisplayName("ContentPrompt 应该存在")
        void shouldExist() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            assertThat(contentPromptClass).isNotNull();
        }

        @Test
        @DisplayName("ContentPrompt 应该有正确的构造函数")
        void shouldHaveCorrectConstructor() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            contentPromptClass.getDeclaredConstructor(UUID.class, String.class, String.class);
        }

        @Test
        @DisplayName("ContentPrompt 应该实现 StringPrompt")
        void shouldExtendStringPrompt() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            assertThat(org.bukkit.conversations.StringPrompt.class)
                .isAssignableFrom(contentPromptClass);
        }
    }

    // ==================== Constructor Tests ====================

    @Nested
    @DisplayName("构造函数测试")
    class ConstructorTests {

        @Test
        @DisplayName("应该正确创建命令实例")
        void shouldCreateInstance() {
            SendMailCommand cmd = new SendMailCommand(mockMailService, mockPlugin);
            assertThat(cmd).isNotNull();
        }
    }

    // ==================== Permission Tests ====================

    @Nested
    @DisplayName("权限测试")
    class PermissionTests {

        @Test
        @DisplayName("ADMIN_PERMISSION 常量应该是 ultimail.admin.multiattach")
        void shouldHaveCorrectAdminPermission() throws Exception {
            java.lang.reflect.Field field = SendMailCommand.class.getDeclaredField("ADMIN_PERMISSION");
            field.setAccessible(true);
            String value = (String) field.get(null);

            assertThat(value).isEqualTo("ultimail.admin.multiattach");
        }
    }

    // ==================== sendMail method Tests ====================

    @Nested
    @DisplayName("sendMail 方法测试")
    class SendMailMethodTests {

        @Test
        @DisplayName("sendMail 方法应该存在并有正确的参数")
        void shouldHaveSendMailMethod() throws Exception {
            Method method = SendMailCommand.class.getDeclaredMethod(
                "sendMail", org.bukkit.entity.Player.class, String.class, String.class);
            assertThat(method).isNotNull();
        }

        @Test
        @DisplayName("the free-text entry point carries the varargs @CmdMapping (sendMail itself no longer does)")
        void shouldHaveCmdMappingAnnotation() throws Exception {
            Method method = SendMailCommand.class.getDeclaredMethod(
                "sendMailFreeText", org.bukkit.entity.Player.class, String.class, String[].class);
            CmdMapping mapping = method.getAnnotation(CmdMapping.class);
            assertThat(mapping).isNotNull();
            assertThat(mapping.format()).isEqualTo("<player> <subject...>");
        }
    }

    // ==================== sendMailWithItems method Tests ====================

    @Nested
    @DisplayName("sendMailWithItems 方法测试")
    class SendMailWithItemsMethodTests {

        @Test
        @DisplayName("sendMailWithItems is reached through the free-text mapping, not a mapping of its own")
        void shouldHaveCmdMappingAnnotation() throws Exception {
            Method method = SendMailCommand.class.getDeclaredMethod(
                "sendMailWithItems", org.bukkit.entity.Player.class, String.class, String.class);
            assertThat(method.getAnnotation(CmdMapping.class)).isNull();
        }

        @Test
        @DisplayName("普通玩家null主手物品应该显示错误")
        void shouldShowErrorWhenMainHandIsNull() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(false);
            when(senderInventory.getItemInMainHand()).thenReturn(null);

            command.sendMailWithItems(sender, "receiver", "subject");

            verify(sender).sendMessage(ArgumentMatchers.<String>argThat(msg -> msg.contains("[mail.send.no_item_in_hand]")));
        }

        @Test
        @DisplayName("管理员应该显示GUI提示消息")
        void shouldShowGuiHintForAdmin() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(true);

            try {
                command.sendMailWithItems(sender, "receiver", "subject");
            } catch (Exception e) {
                // GUI open may fail in test
            }

            verify(sender).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.gui.selector.hint]")
            ));
        }
    }

    // ==================== i18n Tests ====================

    @Nested
    @DisplayName("i18n 方法测试")
    class I18nTests {

        /**
         * 7.x: the 6.x private {@code i18n(String)} shim is gone -- every text goes through the
         * injected {@link com.ultikits.ultitools.text.Messages}; what still must hold is that the
         * command's keys carry this module's namespace.
         */
        @Test
        @DisplayName("the injected Messages answers keys under this module's namespace")
        void keysCarryTheModuleNamespace() throws Exception {
            com.ultikits.plugins.mail.utils.TestMessages en =
                    com.ultikits.plugins.mail.utils.TestMessages.forCode("en");
            TestHelper.injectField(command, "messages", en);

            java.lang.reflect.Field messagesField = SendMailCommand.class.getDeclaredField("messages");
            messagesField.setAccessible(true); // NOPMD
            com.ultikits.ultitools.text.Messages messages =
                    (com.ultikits.ultitools.text.Messages) messagesField.get(command);

            assertThat(messages.namespace()).isEqualTo("ultimail");
            assertThat(messages.key("mail.sent.confirmation").path()).isEqualTo("mail.sent.confirmation");
        }
    }

    // ==================== handleHelp Tests ====================

    @Nested
    @DisplayName("handleHelp 方法测试")
    class HandleHelpTests {

        @Test
        @DisplayName("handleHelp 应该显示标题")
        void shouldShowTitle() {
            CommandSender cmdSender = mock(CommandSender.class);

            try {
                Method method = SendMailCommand.class.getDeclaredMethod("handleHelp", CommandSender.class);
                method.setAccessible(true);
                method.invoke(command, cmdSender);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            verify(cmdSender, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.help.sendmail.header]")
            ));
        }

        @Test
        @DisplayName("handleHelp 应该显示取消提示")
        void shouldShowCancelHint() {
            CommandSender cmdSender = mock(CommandSender.class);

            try {
                Method method = SendMailCommand.class.getDeclaredMethod("handleHelp", CommandSender.class);
                method.setAccessible(true);
                method.invoke(command, cmdSender);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            verify(cmdSender, atLeast(1)).sendMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.help.cancel_hint]")
            ));
        }

        @Test
        @DisplayName("handleHelp 应该显示6条消息")
        void shouldShowSixMessages() {
            CommandSender cmdSender = mock(CommandSender.class);

            try {
                Method method = SendMailCommand.class.getDeclaredMethod("handleHelp", CommandSender.class);
                method.setAccessible(true);
                method.invoke(command, cmdSender);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            verify(cmdSender, times(6)).sendMessage(any(String.class));
        }
    }

    // ==================== ContentPrompt Detailed Tests ====================

    @Nested
    @DisplayName("ContentPrompt 详细测试")
    class ContentPromptDetailedTests {

        @Test
        @DisplayName("ContentPrompt 应该有 getPromptText 和 acceptInput 方法")
        void shouldHaveRequiredMethods() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );

            // getPromptText
            contentPromptClass.getDeclaredMethod("getPromptText",
                org.bukkit.conversations.ConversationContext.class);
            // acceptInput
            contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);
        }

        @Test
        @DisplayName("ContentPrompt 应该存储receiver和subject")
        void shouldStoreReceiverAndSubject() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "TestReceiver", "TestSubject");

            java.lang.reflect.Field receiverField = contentPromptClass.getDeclaredField("receiver");
            receiverField.setAccessible(true);
            java.lang.reflect.Field subjectField = contentPromptClass.getDeclaredField("subject");
            subjectField.setAccessible(true);

            assertThat(receiverField.get(prompt)).isEqualTo("TestReceiver");
            assertThat(subjectField.get(prompt)).isEqualTo("TestSubject");
        }

        @Test
        @DisplayName("acceptInput 输入cancel应返回 END_OF_CONVERSATION")
        void shouldReturnEndOnCancel() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "TestReceiver", "TestSubject");

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);

            Method acceptInput = contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);

            Object result = acceptInput.invoke(prompt, ctx, "cancel");

            assertThat(result).isEqualTo(org.bukkit.conversations.Prompt.END_OF_CONVERSATION);
        }

        @Test
        @DisplayName("acceptInput 输入null应返回 END_OF_CONVERSATION")
        void shouldReturnEndOnNull() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "TestReceiver", "TestSubject");

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);

            Method acceptInput = contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);

            Object result = acceptInput.invoke(prompt, ctx, null);

            assertThat(result).isEqualTo(org.bukkit.conversations.Prompt.END_OF_CONVERSATION);
        }

        @Test
        @DisplayName("acceptInput 正常输入应调用mailService.sendMail")
        void shouldCallMailServiceOnValidInput() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "ReceiverName", "TestSubject");

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);
            when(ctx.getForWhom()).thenReturn(sender);
            when(ctx.getSessionData("mailService")).thenReturn(mockMailService);
            when(ctx.getSessionData("attachItems")).thenReturn(null);

            when(ctx.getSessionData("messages")).thenReturn(
                    com.ultikits.plugins.mail.utils.TestMessages.keysOnly());

            when(mockMailService.sendMail(any(Player.class), any(UUID.class), anyString(), anyString(), anyString(), any()))
                .thenReturn(true);

            Method acceptInput = contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);

            Object result = acceptInput.invoke(prompt, ctx, "这是邮件内容");

            verify(mockMailService).sendMail(sender, RECEIVER, "ReceiverName", "TestSubject", "这是邮件内容", null);
            assertThat(result).isEqualTo(org.bukkit.conversations.Prompt.END_OF_CONVERSATION);
        }

        @Test
        @DisplayName("acceptInput 发送成功应通过 raw 消息通道恰好发送一次成功消息")
        void shouldSendSuccessMessageOnSuccess() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "ReceiverName", "TestSubject");

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);
            when(ctx.getForWhom()).thenReturn(sender);
            when(ctx.getSessionData("mailService")).thenReturn(mockMailService);
            when(ctx.getSessionData("attachItems")).thenReturn(null);

            when(ctx.getSessionData("messages")).thenReturn(
                    com.ultikits.plugins.mail.utils.TestMessages.keysOnly());

            when(mockMailService.sendMail(any(Player.class), any(UUID.class), anyString(), anyString(), anyString(), any()))
                .thenReturn(true);

            Method acceptInput = contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);

            acceptInput.invoke(prompt, ctx, "邮件内容");

            // The player is still inside a modal conversation when acceptInput runs -- Bukkit's
            // (and MockBukkit's own faithfully-reimplemented) Player#sendMessage is a documented
            // no-op while Conversable#isConversingModally() is true, so the confirmation must use
            // sendRawMessage, which always delivers, or it is silently dropped on a real client.
            // Mock i18n returns "[mail.sent.confirmation]", replace("{RECEIVER}", ...) has no effect
            // since the mock key doesn't contain {RECEIVER}
            verify(sender, times(1)).sendRawMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.sent.confirmation]")
            ));
            verify(sender, never()).sendMessage(anyString());
        }

        @Test
        @DisplayName("acceptInput 发送失败不应自行额外发送任何消息")
        void shouldNotSendSuccessMessageOnFailure() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "ReceiverName", "TestSubject");

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);
            when(ctx.getForWhom()).thenReturn(sender);
            when(ctx.getSessionData("mailService")).thenReturn(mockMailService);
            when(ctx.getSessionData("attachItems")).thenReturn(null);

            when(ctx.getSessionData("messages")).thenReturn(
                    com.ultikits.plugins.mail.utils.TestMessages.keysOnly());

            when(mockMailService.sendMail(any(Player.class), any(UUID.class), anyString(), anyString(), anyString(), any()))
                .thenReturn(false);

            Method acceptInput = contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);

            acceptInput.invoke(prompt, ctx, "邮件内容");

            // On a refusal, MailService.sendMail(...) has already sent exactly one message of its
            // own (see MailServiceTest's raw-message-channel tests) before returning false;
            // acceptInput itself must add nothing further, or the player would see two messages
            // for a single refusal.
            verify(sender, never()).sendMessage(anyString());
            verify(sender, never()).sendRawMessage(anyString());
        }

        @Test
        @DisplayName("acceptInput 发送被拒绝时应保留附件托管，交由对话结束时统一归还")
        void shouldKeepCustodyOfTheAttachmentWhenTheSendIsRefused() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "ReceiverName", "TestSubject");

            ItemStack diamond = mock(ItemStack.class);
            ItemStack goldIngot = mock(ItemStack.class);
            ItemStack[] attachItems = new ItemStack[]{diamond, goldIngot};

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);
            when(ctx.getForWhom()).thenReturn(sender);
            when(ctx.getSessionData("mailService")).thenReturn(mockMailService);
            when(ctx.getSessionData("attachItems")).thenReturn(attachItems);

            when(ctx.getSessionData("messages")).thenReturn(
                    com.ultikits.plugins.mail.utils.TestMessages.keysOnly());

            when(mockMailService.sendMail(any(Player.class), any(UUID.class), anyString(), anyString(), anyString(), eq(attachItems)))
                .thenReturn(false);

            Method acceptInput = contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);

            acceptInput.invoke(prompt, ctx, "邮件内容");

            // MailService.sendMail(...) never persists attachments on a false return -- none of
            // its five refusal branches touch `items`. The GUI allows up to 45 selected items
            // while MailConfig.maxItems defaults to 27, so selecting 28-45 items is guaranteed to
            // hit the "too many items" refusal.
            //
            // acceptInput used to hand the items back here itself. It no longer does, and that is
            // the point of UltiKits/UltiMail#27's fix: there is exactly ONE place this module returns a
            // conversation's attachment -- the abandonment settlement -- and what routes an item
            // there is the conversation's custody record staying set. So what this test pins is
            // that a refusal does NOT clear custody and does NOT hand anything over itself; the
            // hand-over is asserted against real inventory state in
            // SendMailCommandConversationIntegrationTest.
            verify(ctx, never()).setSessionData(eq("attachItems"), any());
            verify(senderInventory, never()).addItem(any(ItemStack[].class));
            verify(senderInventory, never()).addItem(any(ItemStack.class));
        }

        @Test
        @DisplayName("acceptInput 发送成功时应清除附件托管，避免结束时再归还一次")
        void shouldReleaseCustodyOfTheAttachmentWhenTheSendSucceeds() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "ReceiverName", "TestSubject");

            ItemStack diamond = mock(ItemStack.class);
            ItemStack[] attachItems = new ItemStack[]{diamond};

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);
            when(ctx.getForWhom()).thenReturn(sender);
            when(ctx.getSessionData("mailService")).thenReturn(mockMailService);
            when(ctx.getSessionData("attachItems")).thenReturn(attachItems);

            when(ctx.getSessionData("messages")).thenReturn(
                    com.ultikits.plugins.mail.utils.TestMessages.keysOnly());

            when(mockMailService.sendMail(any(Player.class), any(UUID.class), anyString(), anyString(), anyString(), eq(attachItems)))
                .thenReturn(true);

            Method acceptInput = contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);

            acceptInput.invoke(prompt, ctx, "邮件内容");

            // The mail owns the items now. Clearing the custody entry is the ONE thing that stops
            // the abandonment settlement -- which runs a moment later, because acceptInput returns
            // END_OF_CONVERSATION -- from handing a second copy back. The refusal test above is the
            // negative control for exactly this call.
            verify(ctx).setSessionData("attachItems", null);
        }

        @Test
        @DisplayName("getPromptText 应该调用 ultiPlugin.i18n")
        void shouldCallI18nForPromptText() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "Receiver", "Subject");

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);
            when(ctx.getSessionData("messages")).thenReturn(
                    com.ultikits.plugins.mail.utils.TestMessages.keysOnly());

            Method getPromptText = contentPromptClass.getDeclaredMethod("getPromptText",
                org.bukkit.conversations.ConversationContext.class);

            String result = (String) getPromptText.invoke(prompt, ctx);

            assertThat(result).contains("[mail.input.content_prompt]");
        }

        @Test
        @DisplayName("acceptInput 有附件时应传递附件")
        void shouldPassAttachItemsToSendMail() throws Exception {
            Class<?> contentPromptClass = Class.forName(
                "com.ultikits.plugins.mail.commands.SendMailCommand$ContentPrompt"
            );
            Object prompt = contentPromptClass.getDeclaredConstructor(
                UUID.class, String.class, String.class).newInstance(RECEIVER, "ReceiverName", "TestSubject");

            org.bukkit.conversations.ConversationContext ctx = mock(org.bukkit.conversations.ConversationContext.class);
            when(ctx.getForWhom()).thenReturn(sender);
            when(ctx.getSessionData("mailService")).thenReturn(mockMailService);

            ItemStack mockItem = mock(ItemStack.class);
            ItemStack[] attachItems = new ItemStack[]{mockItem};
            when(ctx.getSessionData("attachItems")).thenReturn(attachItems);

            when(ctx.getSessionData("messages")).thenReturn(
                    com.ultikits.plugins.mail.utils.TestMessages.keysOnly());

            when(mockMailService.sendMail(any(Player.class), any(UUID.class), anyString(), anyString(), anyString(), any()))
                .thenReturn(true);

            Method acceptInput = contentPromptClass.getDeclaredMethod("acceptInput",
                org.bukkit.conversations.ConversationContext.class, String.class);

            acceptInput.invoke(prompt, ctx, "邮件内容");

            verify(mockMailService).sendMail(sender, RECEIVER, "ReceiverName", "TestSubject", "邮件内容", attachItems);
        }
    }

    // ==================== startContentConversation Tests ====================

    @Nested
    @DisplayName("startContentConversation 测试")
    class StartContentConversationTests {

        @Test
        @DisplayName("startContentConversation 方法应存在")
        void shouldHaveStartContentConversationMethod() throws Exception {
            Method method = SendMailCommand.class.getDeclaredMethod(
                "startContentConversation", Player.class, UUID.class, String.class, String.class, ItemStack[].class);
            assertThat(method).isNotNull();
        }

        @Test
        @DisplayName("普通玩家携带物品时应以附件启动会话")
        void shouldStartConversationWithAttachedItemForRegularPlayer() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(false);
            ItemStack diamond = mock(ItemStack.class);
            when(diamond.getType()).thenReturn(Material.DIAMOND);
            // The command compares the item in the hand with the one it copied; a mock equals only itself.
            ItemStack clonedDiamond = diamond;
            when(diamond.clone()).thenReturn(clonedDiamond);
            when(senderInventory.getItemInMainHand()).thenReturn(diamond);

            command.sendMailWithItems(sender, "receiver", "subject");

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            Conversation conversation = captor.getValue();

            ItemStack[] attached = (ItemStack[]) conversation.getContext().getSessionData("attachItems");
            assertThat(attached).containsExactly(clonedDiamond);
            assertThat(conversation.getContext().getSessionData("mailService")).isSameAs(mockMailService);
        }

        @Test
        @DisplayName("会话被非正常放弃时应把未认领的附件归还玩家背包")
        void shouldReturnUnclaimedItemsToInventoryWhenAbandonedUngracefully() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(false);
            ItemStack diamond = mock(ItemStack.class);
            when(diamond.getType()).thenReturn(Material.DIAMOND);
            // The command compares the item in the hand with the one it copied; a mock equals only itself.
            ItemStack clonedDiamond = diamond;
            when(diamond.clone()).thenReturn(clonedDiamond);
            when(clonedDiamond.getType()).thenReturn(Material.DIAMOND);
            when(senderInventory.getItemInMainHand()).thenReturn(diamond);

            command.sendMailWithItems(sender, "receiver", "subject");

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            Conversation conversation = captor.getValue();

            ConversationCanceller canceller = mock(ConversationCanceller.class);
            conversation.abandon(new ConversationAbandonedEvent(conversation, canceller));

            verify(sender).sendRawMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.send.cancelled]")));
            verify(senderInventory).addItem(clonedDiamond);
        }

        @Test
        @DisplayName("会话以「优雅退出」结束但仍托管附件时也必须归还（UltiKits/UltiMail#27 的直接回归守卫）")
        void shouldReturnItemsWhenAbandonedGracefullyWhileStillHoldingThem() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(false);
            ItemStack diamond = mock(ItemStack.class);
            when(diamond.getType()).thenReturn(Material.DIAMOND);
            // The command compares the item in the hand with the one it copied; a mock equals only itself.
            ItemStack clonedDiamond = diamond;
            when(diamond.clone()).thenReturn(clonedDiamond);
            when(clonedDiamond.getType()).thenReturn(Material.DIAMOND);
            when(senderInventory.getItemInMainHand()).thenReturn(diamond);

            command.sendMailWithItems(sender, "receiver", "subject");

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            Conversation conversation = captor.getValue();

            // The no-canceller constructor is what Conversation#outputNextPrompt uses when a
            // prompt returns END_OF_CONVERSATION, so ConversationAbandonedEvent#gracefulExit() --
            // literally `return canceller == null` -- is true here. That used to be the condition
            // the return sat behind, which is exactly how typing `Cancel` destroyed an attachment
            // while `cancel` did not. Ending while still holding the items must return them
            // whatever ended the conversation.
            conversation.abandon(new ConversationAbandonedEvent(conversation));

            verify(senderInventory).addItem(clonedDiamond);
        }

        @Test
        @DisplayName("附件托管已被清除后结束会话不得再归还（否则附件被复制）")
        void shouldNotReturnItemsOnceCustodyHasBeenReleased() {
            when(sender.hasPermission("ultimail.admin.multiattach")).thenReturn(false);
            ItemStack diamond = mock(ItemStack.class);
            when(diamond.getType()).thenReturn(Material.DIAMOND);
            // The command compares the item in the hand with the one it copied; a mock equals only itself.
            ItemStack clonedDiamond = diamond;
            when(diamond.clone()).thenReturn(clonedDiamond);
            when(senderInventory.getItemInMainHand()).thenReturn(diamond);

            command.sendMailWithItems(sender, "receiver", "subject");

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            Conversation conversation = captor.getValue();

            // Pre-assertion: custody really was set, so clearing it below is a real state change
            // and this test cannot pass because the items were never there.
            assertThat(conversation.getContext().getSessionData("attachItems"))
                .as("the conversation must be holding the attachment before custody is released")
                .isNotNull();

            // What ContentPrompt.acceptInput does on a successful send.
            conversation.getContext().setSessionData("attachItems", null);
            conversation.abandon(new ConversationAbandonedEvent(conversation));

            verify(senderInventory, never()).addItem(any(ItemStack.class));
            verify(senderInventory, never()).addItem(any(ItemStack[].class));
        }
    }

    // ==================== sendMail behaviour Tests ====================

    @Nested
    @DisplayName("sendMail 行为测试")
    class SendMailBehaviorTests {

        @Test
        @DisplayName("应以邮件服务和插件会话数据启动会话")
        void shouldBeginConversationWithSessionData() {
            command.sendMail(sender, "ReceiverName", "TestSubject");

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            Conversation conversation = captor.getValue();

            assertThat(conversation.getContext().getSessionData("mailService")).isSameAs(mockMailService);
            assertThat(conversation.getContext().getSessionData("messages")).isNotNull();
        }

        @Test
        @DisplayName("会话在有取消器的情况下结束时应通知发送者已取消")
        void shouldNotifySenderWhenTheConversationEndsWithACanceller() {
            command.sendMail(sender, "ReceiverName", "TestSubject");

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            Conversation conversation = captor.getValue();

            ConversationCanceller canceller = mock(ConversationCanceller.class);
            conversation.abandon(new ConversationAbandonedEvent(conversation, canceller));

            verify(sender).sendRawMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.send.cancelled]")));
        }

        @Test
        @DisplayName("会话以「优雅退出」结束且未作出发送裁决时也应通知已取消")
        void shouldNotifySenderWhenTheConversationEndsWithoutASendDecision() {
            command.sendMail(sender, "ReceiverName", "TestSubject");

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            Conversation conversation = captor.getValue();

            // gracefulExit() is true for the no-canceller constructor, and this used to be the
            // silent case -- typing `Cancel` ended the conversation here and said nothing at all.
            // The discriminator is now whether a send decision was reached, not whether Bukkit
            // happened to attach a canceller.
            conversation.abandon(new ConversationAbandonedEvent(conversation));

            verify(sender).sendRawMessage(ArgumentMatchers.<String>argThat(msg ->
                msg.contains("[mail.send.cancelled]")));
        }

        @Test
        @DisplayName("发送裁决已通知发送者后结束会话不应再通知已取消")
        void shouldNotNotifyWhenTheOutcomeHasAlreadyBeenReported() {
            command.sendMail(sender, "ReceiverName", "TestSubject");

            ArgumentCaptor<Conversation> captor = ArgumentCaptor.forClass(Conversation.class);
            verify(sender).beginConversation(captor.capture());
            Conversation conversation = captor.getValue();

            // What ContentPrompt.acceptInput records once MailService has either sent the mail or
            // explained why it refused; the end-to-end forms of both are in
            // SendMailCommandConversationIntegrationTest.
            conversation.getContext().setSessionData("outcomeReported", Boolean.TRUE);
            conversation.abandon(new ConversationAbandonedEvent(conversation));

            verify(sender, never()).sendRawMessage(any(String.class));
        }
    }
}
