package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;
import com.ultikits.ultitools.testkit.UltiToolsTest;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * A stop between the confirmation of {@code /mail sendall ... items} and the end of the broadcast, on the framework's
 * real storage. The framework cancels the module's tasks before {@code onUnregister()}: a task that has not started
 * never runs, and nothing can be scheduled any more. The attachment must then be in a mail or with its sender.
 */
@DisplayName("Stopping the module during a broadcast")
@UltiToolsTest(UltiMail.class)
class BroadcastStopTest {

    @Autowired
    private MailService service;

    @Autowired
    private UltiMail plugin;

    private final TestScheduler scheduler = new TestScheduler();
    /** Tasks the module asked for; one that a test does not run was cancelled by the stop. */
    private final List<Runnable> async = new ArrayList<>();
    private final List<Runnable> ticks = new ArrayList<>();
    private Object realScheduler;
    private Object realMessages;
    private DataOperator<MailData> real;
    private PlayerMock sender;
    private List<PlayerMock> receivers;
    private PluginLogger log;

    /** The server lives as long as the class, so every test uses its own players. */
    private static int players;

    @BeforeEach
    void setUp(ServerMock server) throws Exception {
        if (server.getWorlds().isEmpty()) {
            server.addSimpleWorld("world");
        }
        scheduler.asyncOverride = async::add;
        scheduler.globalOverride = ticks::add;
        scheduler.entityOverride = ticks::add;
        realScheduler = field("scheduler");
        realMessages = field("messages");
        // An unload withdraws the module's own texts, and these tests share one server.
        TestHelper.injectField(service, "messages", TestMessages.forCode("en"));
        TestHelper.injectField(service, "scheduler", scheduler);
        real = plugin.getDataOperator(MailData.class);
        real.getAll().forEach(mail -> real.delById(mail.getId()));
        List.copyOf(server.getOnlinePlayers()).forEach(player -> ((PlayerMock) player).disconnect());
        sender = server.addPlayer("admin" + ++players);
        receivers = List.of(server.addPlayer("one" + players), server.addPlayer("two" + players),
            server.addPlayer("three" + players));
        UltiToolsPlugin logging = TestHelper.mockUltiToolsPlugin();
        log = logging.getLogger();
        TestHelper.injectField(service, "plugin", logging);
    }

    @AfterEach
    void tearDown() throws Exception {
        TestHelper.injectField(service, "scheduler", realScheduler);
        TestHelper.injectField(service, "messages", realMessages);
        TestHelper.injectField(service, "dataOperator", real);
        TestHelper.injectField(service, "plugin", plugin);
    }

    private Object field(String name) throws ReflectiveOperationException {
        Field field = MailService.class.getDeclaredField(name);
        field.setAccessible(true); // NOPMD - the test puts the module's own object back
        return field.get(service);
    }

    private static ItemStack[] diamonds() {
        return new ItemStack[]{new ItemStack(Material.DIAMOND, 5)};
    }

    private int held() {
        return Arrays.stream(sender.getInventory().getContents())
            .filter(stack -> stack != null && stack.getType() == Material.DIAMOND).mapToInt(ItemStack::getAmount).sum();
    }

    private List<String> mailedTo() {
        return real.getAll().stream().filter(MailData::hasItems).map(MailData::getReceiverUuid).toList();
    }

    /** Requires one line that counts the stored mails and names exactly the players who have none. */
    private void assertLoggedAsEndedEarly() {
        List<String> stored = mailedTo();
        String without = known().stream().filter(id -> !stored.contains(id)).collect(Collectors.joining(", "));
        verify(log).warn(argThat((String line) -> line.contains(sender.getUniqueId().toString())
            && line.contains("ended early: " + stored.size() + " of " + known().size() + " mails")
            && line.contains("Do not return its items to the sender")
            && line.endsWith("Players without a mail: " + without)));
    }

    /** The receivers in the order the broadcast uses. */
    private List<String> known() {
        return Arrays.stream(Bukkit.getOfflinePlayers()).map(player -> player.getUniqueId().toString())
            .filter(id -> !id.equals(sender.getUniqueId().toString())).toList();
    }

    private List<String> told() {
        List<String> lines = new ArrayList<>();
        for (var line = sender.nextComponentMessage(); line != null; line = sender.nextComponentMessage()) {
            lines.add(PlainTextComponentSerializer.plainText().serialize(line));
        }
        return lines;
    }

    @Test
    @DisplayName("before the worker starts, one mail holds the attachment and the log names the other players")
    void stopBeforeTheWorkerStarts() {
        service.trySendToAll(sender, "Gifts", diamonds());

        plugin.unregisterSelf();

        assertThat(mailedTo()).as("mails that hold the attachment").hasSize(1);
        assertThat(held()).isZero();
        assertLoggedAsEndedEarly();

        async.forEach(Runnable::run); // A worker that had started without storing anything yet.
        assertThat(mailedTo()).as("mails after the stop").hasSize(1);
        verify(log).warn(anyString());
    }

    @Test
    @DisplayName("after the first write failed, the attachment is already back with the sender")
    void stopAfterTheFirstWriteFailed() throws Exception {
        TestHelper.injectField(service, "dataOperator", failingInserts(0));

        boolean taken = service.trySendToAll(sender, "Gifts", diamonds());
        List.copyOf(async).forEach(Runnable::run); // The worker ran, but the stop cancels what it scheduled.

        plugin.unregisterSelf();

        assertThat(mailedTo()).isEmpty();
        assertThat(held()).isEqualTo(5);
        assertThat(taken).isFalse();
        assertThat(told()).anyMatch(line -> line.contains("storage failed"));
        assertThat(ticks).as("nothing is left to a later tick").isEmpty();
    }

    @Test
    @DisplayName("during a write, the stop waits for it, logs the exact count, and the worker stores nothing more")
    void stopDuringAWrite() throws Exception {
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        AtomicInteger inserts = new AtomicInteger();
        TestHelper.injectField(service, "dataOperator", beforeInsert(() -> {
            if (inserts.incrementAndGet() == 2) {
                writing.countDown();
                finish.await(30, TimeUnit.SECONDS);
            }
        }));
        service.trySendToAll(sender, "Gifts", diamonds());
        Thread worker = Thread.ofPlatform().start(async.get(0));
        assertThat(writing.await(30, TimeUnit.SECONDS)).isTrue();

        Thread stop = Thread.ofPlatform().start(service::stopBroadcasts);
        assertThat(stop.join(Duration.ofMillis(300))).as("the stop returned during the write").isFalse();
        verify(log, never()).warn(anyString());
        finish.countDown();
        stop.join();
        worker.join();

        assertThat(mailedTo()).hasSize(2);
        assertThat(held()).isZero();
        assertLoggedAsEndedEarly();
    }

    @Test
    @DisplayName("if no worker can be scheduled any more, the items stay in the first mail and are not returned")
    void noWorkerCanBeScheduled() {
        scheduler.asyncOverride = task -> {
            throw new RejectedExecutionException("Owner unloaded");
        };

        assertThat(service.trySendToAll(sender, "Gifts", diamonds())).isTrue();

        assertThat(mailedTo()).hasSize(1);
        assertThat(held()).isZero();
        assertLoggedAsEndedEarly();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("a worker whose messages are refused because the server is stopping still settles the broadcast")
    void refusedMessagesDoNotEndTheWorker(boolean pluginDisabled) throws Exception {
        service.trySendToAll(sender, "Gifts", diamonds());
        scheduler.entityOverride = task -> {
            throw pluginDisabled ? new IllegalPluginAccessException("disabled")
                : new RejectedExecutionException("Owner unloaded");
        };

        async.get(0).run();
        plugin.unregisterSelf();

        assertThat(mailedTo()).containsExactlyInAnyOrderElementsOf(known());
        verify(log, never()).warn(anyString());
    }

    @Test
    @DisplayName("a storage failure after the first mail returns nothing and names the players without a mail")
    void laterStorageFailureNamesTheRest() throws Exception {
        TestHelper.injectField(service, "dataOperator", failingInserts(1));

        service.trySendToAll(sender, "Gifts", diamonds());
        async.get(0).run();
        ticks.forEach(Runnable::run);

        assertThat(mailedTo()).hasSize(1);
        assertThat(held()).isZero();
        assertThat(told()).anyMatch(line -> line.contains("after delivering 1 of " + known().size() + " mails"));
        assertLoggedAsEndedEarly();
    }

    @Test
    @DisplayName("control: an undisturbed broadcast gives every player one mail and logs no early end")
    void undisturbedBroadcast() {
        assertThat(service.trySendToAll(sender, "Gifts", diamonds())).isTrue();
        async.get(0).run();
        ticks.forEach(Runnable::run);
        plugin.unregisterSelf();

        assertThat(mailedTo()).containsExactlyInAnyOrderElementsOf(known());
        assertThat(held()).isZero();
        assertThat(told()).anyMatch(line -> line.contains("Mail sent to all players!"));
        receivers.forEach(receiver -> assertThat(service.getInbox(receiver.getUniqueId())).hasSize(1));
        verify(log, never()).warn(anyString());
    }

    @Test
    @DisplayName("a text broadcast that is stopped before its first mail is logged too")
    void stoppedTextBroadcastIsLogged() {
        service.sendToAll(sender, "News", null);

        plugin.unregisterSelf();
        async.forEach(Runnable::run);

        assertThat(real.getAll()).isEmpty();
        verify(log).warn(argThat((String line) -> line.contains("ended early: 0 of " + known().size() + " mails")
            && !line.contains("items")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("sendToAll leaves the caller's items alone when nothing can be sent")
    void refusedSendToAllReturnsNothing(boolean tooManyItems) throws Exception {
        TestHelper.injectField(service, "dataOperator", failingInserts(0));
        ItemStack[] items = tooManyItems
            ? Stream.generate(() -> new ItemStack(Material.DIAMOND, 5)).limit(28).toArray(ItemStack[]::new) : diamonds();

        service.sendToAll(sender, "Gifts", items);
        async.get(0).run();
        ticks.forEach(Runnable::run);
        plugin.unregisterSelf();

        assertThat(mailedTo()).isEmpty();
        assertThat(held()).isZero();
        assertThat(told()).singleElement().asString().contains(tooManyItems ? "oo many" : "storage failed");
        verify(log, tooManyItems ? never() : times(1)).warn(anyString());
    }

    @FunctionalInterface
    private interface Interruption {
        void run() throws Exception;
    }

    private DataOperator<MailData> failingInserts(int accepted) {
        AtomicInteger inserts = new AtomicInteger();
        return beforeInsert(() -> {
            if (inserts.incrementAndGet() > accepted) {
                throw new DataAccessException("rejected");
            }
        });
    }

    /** Forwards to the real store, and runs {@code action} before every insert. */
    @SuppressWarnings("unchecked")
    private DataOperator<MailData> beforeInsert(Interruption action) {
        return (DataOperator<MailData>) Proxy.newProxyInstance(DataOperator.class.getClassLoader(),
            new Class<?>[]{DataOperator.class}, (proxy, called, arguments) -> {
                if (called.getName().equals("insert")) {
                    action.run();
                }
                try {
                    return called.invoke(real, arguments);
                } catch (InvocationTargetException failure) {
                    throw failure.getCause();
                }
            });
    }
}
