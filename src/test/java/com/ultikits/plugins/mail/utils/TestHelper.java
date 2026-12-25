package com.ultikits.plugins.mail.utils;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.util.ItemReturns;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import com.ultikits.ultitools.ui.Delivery;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Test helper for mocking UltiTools framework dependencies.
 * <p>
 * Since UltiMail no longer uses a static singleton, this helper creates
 * a mock UltiToolsPlugin that can be injected into services and commands
 * via reflection (simulating @Autowired injection).
 */
@SuppressWarnings("PMD.AvoidAccessibilityAlteration")
public final class TestHelper {

    private TestHelper() {
    }

    private static UltiToolsPlugin mockPlugin;

    /**
     * Create a mock UltiToolsPlugin for injection into beans.
     * Returns the same instance on repeated calls within a test lifecycle.
     */
    @SuppressWarnings("unchecked")
    public static UltiToolsPlugin mockUltiToolsPlugin() {
        UltiToolsPlugin plugin = mock(UltiToolsPlugin.class, withSettings().lenient());
        PluginLogger mockLogger = mock(PluginLogger.class);

        // 7.x: text goes through Messages (TestMessages.forCode), not plugin.i18n.
        lenient().when(plugin.getLogger()).thenReturn(mockLogger);

        // Mock DataOperator
        DataOperator<?> mockDataOperator = mock(DataOperator.class);
        runTransactions(mockDataOperator);
        lenient().when(plugin.getDataOperator(any())).thenReturn((DataOperator) mockDataOperator);

        mockPlugin = plugin;
        return plugin;
    }

    /**
     * @deprecated Use {@link #mockUltiToolsPlugin()} instead.
     * Kept for backward compatibility during migration.
     */
    @Deprecated
    @SuppressWarnings("unchecked")
    public static UltiToolsPlugin mockUltiMailInstance() {
        return mockUltiToolsPlugin();
    }

    /**
     * Get the most recently created mock plugin.
     */
    public static UltiToolsPlugin getMockPlugin() {
        return mockPlugin;
    }

    /**
     * Create a mock MailConfig with default values.
     */
    public static MailConfig createMockConfig() {
        MailConfig config = mock(MailConfig.class);
        when(config.getMaxSubjectLength()).thenReturn(50);
        when(config.getMaxContentLength()).thenReturn(500);
        when(config.getMaxItems()).thenReturn(27);
        when(config.getSendCooldown()).thenReturn(10);
        when(config.isNotifyOnJoin()).thenReturn(true);
        when(config.getNotifyDelay()).thenReturn(3);
        when(config.getMailReceivedMessage()).thenReturn(
                com.ultikits.plugins.mail.config.BuiltInTexts.SHIPPED_MAIL_RECEIVED);
        return config;
    }

    /**
     * Inject a value into a field via reflection (simulates @Autowired).
     */
    public static void injectField(Object target, String fieldName, Object value) throws Exception {
        Class<?> clazz = target.getClass();
        while (clazz != null) {
            try {
                Field field = clazz.getDeclaredField(fieldName);
                field.setAccessible(true); // NOPMD - intentional reflection for test mock injection
                field.set(target, value);
                return;
            } catch (NoSuchFieldException e) {
                clazz = clazz.getSuperclass();
            }
        }
        throw new NoSuchFieldException("Field '" + fieldName + "' not found in " + target.getClass().getName());
    }

    /** Makes a mocked operator's {@code transaction} run its action, as every real backend does. */
    @SuppressWarnings("unchecked")
    public static void runTransactions(DataOperator<?> operator) {
        try {
            lenient().doAnswer(call -> call.<Callable<Object>>getArgument(0).call())
                .when(operator).transaction(any(Callable.class));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * A UI service that drops whatever it is asked to deliver where the player is, as the framework does for a
     * player with a full inventory, and reports refused drops as undelivered.
     */
    public static UiService droppingUi() {
        UiService ui = mock(UiService.class);
        lenient().when(ui.deliver(any(), any())).thenAnswer(call -> {
            Player player = call.getArgument(0);
            List<ItemStack> items = call.getArgument(1);
            List<ItemStack> refused = ItemReturns.dropNow(player, items);
            List<ItemStack> dropped = items.stream().filter(item -> !refused.contains(item)).toList();
            return CompletableFuture.completedStage(new Delivery(List.of(), dropped, refused));
        });
        return ui;
    }

    /** Makes a mocked service find every receiver at once and give items back to the player for real. */
    public static void answerSends(MailService service) {
        UiService ui = droppingUi();
        lenient().doAnswer(call -> {
            call.<Consumer<UUID>>getArgument(2).accept(UUID.randomUUID());
            return null;
        }).when(service).resolveReceiver(any(), any(), any());
        lenient().doAnswer(call -> {
            Player player = call.getArgument(0);
            ui.deliver(player, ItemReturns.addToInventory(player, (ItemStack[]) call.getRawArguments()[1]));
            return null;
        }).when(service).giveBack(any(), any(ItemStack[].class));
        lenient().doAnswer(call -> {
            call.<org.bukkit.conversations.Conversation>getArgument(0).begin();
            return null;
        }).when(service).beginSend(any());
    }

    /**
     * Clean up mock state.
     */
    public static void cleanupMocks() {
        mockPlugin = null;

        try {
            // Clean UltiTools instance if set
            Field ultiToolsField = UltiTools.class.getDeclaredField("ultiTools");
            ultiToolsField.setAccessible(true); // NOPMD - intentional reflection for cleanup
            ultiToolsField.set(null, null);
        } catch (Exception ignored) {
        }
    }

    /** A plugin double; pair with {@link TestMessages#forCode(String)} for the catalogue language. */
    public static UltiToolsPlugin pluginIn(String code) {
        return mockUltiToolsPlugin();
    }
}
