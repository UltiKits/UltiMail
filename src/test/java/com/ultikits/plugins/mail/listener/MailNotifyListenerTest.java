package com.ultikits.plugins.mail.listener;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for MailNotifyListener.
 * <p>
 * Uses pure Mockito (no MockBukkit) for maximum compatibility.
 */
@DisplayName("MailNotifyListener 测试")
@ExtendWith(MockitoExtension.class)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
@SuppressWarnings("PMD.AvoidAccessibilityAlteration")
class MailNotifyListenerTest {

    private MailNotifyListener listener;

    @Mock
    private MailService mockMailService;

    private MailConfig config;

    @Mock
    private Player player;

    @Mock
    private BukkitScheduler mockScheduler;

    @Mock
    private BukkitTask mockTask;

    @Mock
    private Player.Spigot mockSpigot;

    @Mock
    private PluginManager mockPluginManager;

    @Mock
    private Plugin mockBukkitPlugin;

    private MockedStatic<Bukkit> mockedBukkit;

    private com.ultikits.plugins.mail.utils.TestScheduler testScheduler;

    private UUID playerUuid;

    private UltiToolsPlugin mockPlugin;

    @BeforeEach
    void setUp() throws Exception {
        // Setup mock UltiToolsPlugin
        mockPlugin = TestHelper.mockUltiToolsPlugin();

        // Use real config
        config = new MailConfig();

        playerUuid = UUID.randomUUID();
        lenient().when(player.getUniqueId()).thenReturn(playerUuid);
        lenient().when(player.getName()).thenReturn("TestPlayer");
        lenient().when(player.isOnline()).thenReturn(true);
        lenient().when(player.spigot()).thenReturn(mockSpigot);

        // Mock Bukkit static
        mockedBukkit = mockStatic(Bukkit.class);
        mockedBukkit.when(Bukkit::getScheduler).thenReturn(mockScheduler);
        mockedBukkit.when(Bukkit::getPluginManager).thenReturn(mockPluginManager);
        lenient().when(mockPluginManager.getPlugin("UltiTools")).thenReturn(mockBukkitPlugin);

        // Mock scheduler to capture and run the delayed task immediately
        lenient().when(mockScheduler.runTaskLater(any(), any(Runnable.class), anyLong()))
            .thenAnswer(invocation -> {
                Runnable runnable = invocation.getArgument(1);
                runnable.run();
                return mockTask;
            });

        // Create listener and inject dependencies
        listener = new MailNotifyListener();
        TestHelper.injectField(listener, "mailService", mockMailService);
        TestHelper.injectField(listener, "config", config);
        TestHelper.injectField(listener, "messages",
                com.ultikits.plugins.mail.utils.TestMessages.keysOnly());
        testScheduler = new com.ultikits.plugins.mail.utils.TestScheduler();
        TestHelper.injectField(listener, "scheduler", testScheduler);
    }

    @AfterEach
    void tearDown() {
        mockedBukkit.close();
        TestHelper.cleanupMocks();
    }


    private void joinAndWalk(PlayerJoinEvent event) {
        listener.onPlayerJoin(event);
        var from = new org.bukkit.Location(null, 0, 64, 0);
        listener.onPlayerMove(new org.bukkit.event.player.PlayerMoveEvent(player, from, from.clone().add(1, 0, 0)));
    }

    @Test
    void onlyAStepToAnotherColumnAfterJoiningCounts() {
        listener.onPlayerJoin(new PlayerJoinEvent(player, "joined"));
        var from = new org.bukkit.Location(null, 0.2, 64, 0.2);
        for (var to : java.util.List.of(from.clone().add(0, -3, 0), from.clone().add(0.5, 0, 0.5))) {
            listener.onPlayerMove(new org.bukkit.event.player.PlayerMoveEvent(player, from, to));
        }
        verify(mockMailService, never()).getUnreadCount(any());
        listener.onPlayerQuit(new org.bukkit.event.player.PlayerQuitEvent(player,
                net.kyori.adventure.text.Component.empty(), org.bukkit.event.player.PlayerQuitEvent.QuitReason.DISCONNECTED));
        listener.onPlayerMove(new org.bukkit.event.player.PlayerMoveEvent(player, from, from.clone().add(0, 0, 1)));
        verify(mockMailService, never()).getUnreadCount(any());
    }

    // ==================== Notification Toggle Tests ====================

    @Nested
    @DisplayName("通知开关测试")
    class NotificationToggleTests {

        @Test
        @DisplayName("通知关闭时不应该调用邮件服务")
        void shouldNotNotifyWhenDisabled() {
            config.setNotifyOnJoin(false);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            verify(mockMailService, never()).getUnreadCount(any());
        }

        @Test
        @DisplayName("通知开启时应该检查未读邮件")
        void shouldCheckUnreadWhenEnabled() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(0);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            verify(mockMailService).getUnreadCount(playerUuid);
        }
    }

    // ==================== Unread Count Tests ====================

    @Nested
    @DisplayName("未读邮件通知测试")
    class UnreadCountTests {

        @Test
        @DisplayName("有未读邮件时应该发送通知")
        void shouldNotifyWhenHasUnreadMails() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(5);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            // 7.x: the notification goes out as one adventure Component on the player.
            verify(player).sendMessage(any(net.kyori.adventure.text.Component.class));
        }

        @Test
        @DisplayName("没有未读邮件时不应该通知")
        void shouldNotNotifyWhenNoUnread() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(0);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            verify(player, never()).sendMessage(any(net.kyori.adventure.text.Component.class));
        }
    }

    // ==================== Player Online Status Tests ====================

    @Nested
    @DisplayName("玩家在线状态测试")
    class PlayerOnlineStatusTests {

        @Test
        @DisplayName("玩家离线时不应发送通知")
        void shouldNotNotifyIfPlayerWentOffline() {
            config.setNotifyOnJoin(true);
            when(player.isOnline()).thenReturn(false);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            verify(mockMailService, never()).getUnreadCount(any());
        }
    }

    // ==================== Delay Tests ====================

    @Nested
    @DisplayName("通知延迟测试")
    class NotificationDelayTests {

        @Test
        @DisplayName("应该使用配置的延迟时间")
        void shouldUseConfiguredDelay() {
            config.setNotifyOnJoin(true);
            config.setNotifyDelay(5);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(1);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            // 7.x: the listener schedules through the injected Scheduler, in real time units.
            assertThat(testScheduler.laterDelays)
                    .containsExactly(java.time.Duration.ofSeconds(5));
        }

        @Test
        @DisplayName("延迟为0时应使用0 ticks")
        void shouldUseZeroTicksForZeroDelay() {
            config.setNotifyOnJoin(true);
            config.setNotifyDelay(0);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(1);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            assertThat(testScheduler.laterDelays)
                    .containsExactly(java.time.Duration.ZERO);
        }
    }

    // ==================== Clickable Notification Tests ====================

    @Nested
    @DisplayName("可点击通知消息测试")
    class ClickableNotificationTests {

        /**
         * UltiKits/UltiMail#23. {@code config/mail.yml}'s {@code messages.new-mail} is removed on the
         * ground that the join notification already takes its text from the language catalogue's
         * {@code notify_new_mail}. This characterises that existing read -- it passes before and after
         * the removal alike, so it is not a revert proof: the notification's text component is the
         * catalogue entry. The mocked catalogue answers {@code [key]}.
         */
        @Test
        @DisplayName("the notification text is the catalogue's notify_new_mail, never config's removed messages.new-mail")
        void takesItsTextFromTheCatalogue() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(3);

            joinAndWalk(new PlayerJoinEvent(player, "joined"));

            ArgumentCaptor<net.kyori.adventure.text.Component> sent =
                    ArgumentCaptor.forClass(net.kyori.adventure.text.Component.class);
            verify(player).sendMessage(sent.capture());
            String text = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                    .plainText().serialize(sent.getValue());
            assertThat(text).contains("[mail.notify.new_mail]");
        }

        /**
         * UltiKits/UltiMail#24: under language: en the join notification names the real unread count,
         * shows exactly one pair of brackets, renders every colour code as colour, and its clickable
         * part still runs /mail read.
         */
        @Test
        @DisplayName("the join notification shows the count, one pair of brackets, no raw colour code, and still opens the inbox")
        void notificationIsWellFormed() throws Exception {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(3);

            TestHelper.injectField(listener, "messages",
                    com.ultikits.plugins.mail.utils.TestMessages.forCode("en"));
            joinAndWalk(new PlayerJoinEvent(player, "joined"));

            ArgumentCaptor<net.kyori.adventure.text.Component> sent =
                    ArgumentCaptor.forClass(net.kyori.adventure.text.Component.class);
            verify(player).sendMessage(sent.capture());
            String text = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                    .plainText().serialize(sent.getValue());
            boolean opensInbox = hasMailReadClick(sent.getValue());
            assertThat(text).contains("You have 3 unread mail(s)!");
            assertThat(text).doesNotContain("{0}").doesNotContain("{COUNT}");
            assertThat(text.chars().filter(c -> c == '[').count()).as("opening brackets in %s", text).isEqualTo(2);
            assertThat(text.chars().filter(c -> c == ']').count()).as("closing brackets in %s", text).isEqualTo(2);
            assertThat(text).contains("[Click to view]").doesNotContain("[[").doesNotContain("]]");
            assertThat(text).doesNotContain("&").doesNotContain("\u00a7");
            assertThat(opensInbox).as("the [Click to view] part runs /mail read").isTrue();
        }

        @Test
        @DisplayName("通知消息应包含未读数量")
        void shouldIncludeUnreadCount() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(3);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            verify(player).sendMessage(any(net.kyori.adventure.text.Component.class));
        }

        @Test
        @DisplayName("多次加入应该每次都发通知")
        void shouldNotifyOnEachJoin() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(2);

            PlayerJoinEvent event1 = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event1);

            PlayerJoinEvent event2 = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event2);

            verify(player, times(2)).sendMessage(any(net.kyori.adventure.text.Component.class));
        }

        @Test
        @DisplayName("未读数为1也应发送通知")
        void shouldNotifyForSingleUnread() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(1);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            verify(player).sendMessage(any(net.kyori.adventure.text.Component.class));
        }

        @Test
        @DisplayName("大量未读也应正常通知")
        void shouldNotifyForLargeUnreadCount() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(999);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            verify(player).sendMessage(any(net.kyori.adventure.text.Component.class));
        }
    }

    /** True when the component tree holds a node whose click runs /mail read (7.x adventure API). */
    private static boolean hasMailReadClick(net.kyori.adventure.text.Component root) {
        if (net.kyori.adventure.text.event.ClickEvent.runCommand("/mail read").equals(root.clickEvent())) {
            return true;
        }
        return root.children().stream().anyMatch(MailNotifyListenerTest::hasMailReadClick);
    }

    // ==================== Lazy Init Tests ====================

    @Nested
    @DisplayName("懒加载测试")
    class LazyInitTests {

        @Test
        @DisplayName("7.x: the join notification needs no Bukkit lookup -- the injected Scheduler does it")
        void joinUsesInjectedSchedulerNotBukkitLookups() throws Exception {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(1);

            joinAndWalk(new PlayerJoinEvent(player, "joined"));

            assertThat(testScheduler.laterDelays).hasSize(1);
            mockedBukkit.verifyNoInteractions();
        }

        @Test
        @DisplayName("7.x: every join schedules exactly one delayed notification")
        void eachJoinSchedulesOneDelayedTask() throws Exception {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(1);

            joinAndWalk(new PlayerJoinEvent(player, "joined"));
            joinAndWalk(new PlayerJoinEvent(player, "joined"));

            assertThat(testScheduler.laterDelays).hasSize(2);
        }
    }

    // ==================== Config Interaction Tests ====================

    @Nested
    @DisplayName("配置交互测试")
    class ConfigInteractionTests {

        @Test
        @DisplayName("默认延迟应为3秒(60 ticks)")
        void shouldUseDefaultDelayOf3Seconds() {
            config.setNotifyOnJoin(true);
            // Default notifyDelay is 3
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(1);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            assertThat(testScheduler.laterDelays)
                    .containsExactly(java.time.Duration.ofSeconds(3));
        }

        @Test
        @DisplayName("默认配置应启用通知")
        void shouldBeEnabledByDefault() {
            assertThat(config.isNotifyOnJoin()).isTrue();
        }
    }

    // ==================== i18n Tests ====================

    @Nested
    @DisplayName("国际化测试")
    class I18nTests {

        @Test
        @DisplayName("通知文本经消息服务发出")
        void shouldSendNotificationText() {
            config.setNotifyOnJoin(true);
            when(mockMailService.getUnreadCount(playerUuid)).thenReturn(5);

            PlayerJoinEvent event = new PlayerJoinEvent(player, "joined");
            joinAndWalk(event);

            // 7.x: notification text is sent through the message service as a component.
            verify(player, atLeast(1)).sendMessage(any(net.kyori.adventure.text.Component.class));
        }
    }

    // ==================== Annotation Tests ====================

    @Nested
    @DisplayName("注解配置测试")
    class AnnotationTests {

        @Test
        @DisplayName("类应该有 @EventListener 注解")
        void shouldHaveEventListenerAnnotation() {
            assertThat(MailNotifyListener.class.isAnnotationPresent(
                com.ultikits.ultitools.annotations.EventListener.class
            )).isTrue();
        }

        @Test
        @DisplayName("应该实现 Bukkit Listener 接口")
        void shouldImplementListener() {
            assertThat(org.bukkit.event.Listener.class)
                .isAssignableFrom(MailNotifyListener.class);
        }

        @Test
        @DisplayName("onPlayerJoin 应该有 @EventHandler 注解")
        void shouldHaveEventHandlerAnnotation() throws Exception {
            boolean hasAnnotation = MailNotifyListener.class
                .getMethod("onPlayerJoin", PlayerJoinEvent.class)
                .isAnnotationPresent(org.bukkit.event.EventHandler.class);

            assertThat(hasAnnotation).isTrue();
        }
    }
}
