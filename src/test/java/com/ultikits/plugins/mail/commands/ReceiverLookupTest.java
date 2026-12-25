package com.ultikits.plugins.mail.commands;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.utils.MockBukkitHelper;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.ui.UiService;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * {@code /sendmail} to a name the server has not cached (UltiMail#136): the name is looked up on a worker, and nothing
 * leaves the sender's hand before the answer is back on the server thread.
 */
@DisplayName("/sendmail to a name that is not cached")
class ReceiverLookupTest {

    /** Knows some names only by asking the network, and records on which thread that happened. */
    private static final class LookupServer extends ServerMock {
        final Map<String, UUID> remote = new HashMap<>();
        final Set<String> cached = new HashSet<>();
        final List<String> onServerThread = new ArrayList<>();
        final List<String> onWorker = new ArrayList<>();
        boolean worker;
        boolean failing;

        @Override
        public OfflinePlayer getOfflinePlayerIfCached(String name) {
            return cached.contains(name) ? profile(name) : null;
        }

        @Override
        public OfflinePlayer getOfflinePlayer(String name) {
            if (!cached.contains(name)) {
                (worker ? onWorker : onServerThread).add(name);
            }
            if (failing) {
                throw new IllegalStateException("session server unavailable");
            }
            return profile(name);
        }

        private OfflinePlayer profile(String name) {
            OfflinePlayer profile = mock(OfflinePlayer.class);
            UUID id = remote.get(name);
            lenient().when(profile.hasPlayedBefore()).thenReturn(id != null);
            lenient().when(profile.getUniqueId()).thenReturn(id != null ? id : UUID.randomUUID());
            return profile;
        }
    }

    private final Queue<Runnable> workerTasks = new ArrayDeque<>();
    private final List<MailData> stored = new ArrayList<>();
    private LookupServer server;
    private TestScheduler scheduler;
    private PlayerMock sender;
    private MailService service;
    private SendMailCommand command;

    @BeforeEach
    void setUp() throws Exception {
        server = MockBukkitHelper.bootstrapServer(new LookupServer());
        server.addSimpleWorld("world");
        server.remote.put("Alex", UUID.randomUUID());
        server.remote.put("Steve", UUID.randomUUID());
        sender = server.addPlayer("sender");

        UltiToolsPlugin plugin = TestHelper.mockUltiToolsPlugin();
        DataOperator<MailData> storage = plugin.getDataOperator(MailData.class);
        doAnswer(call -> stored.add(call.getArgument(0))).when(storage).insert(any(MailData.class));
        scheduler = new TestScheduler();
        scheduler.asyncOverride = workerTasks::add;
        MailConfig config = mock(MailConfig.class);
        lenient().when(config.getMaxItems()).thenReturn(27);
        lenient().when(config.getMaxSubjectLength()).thenReturn(50);
        lenient().when(config.getMaxContentLength()).thenReturn(500);
        UiService ui = mock(UiService.class);

        service = new MailService();
        TestHelper.injectField(service, "plugin", plugin);
        TestHelper.injectField(service, "config", config);
        TestHelper.injectField(service, "messages", TestMessages.keysOnly());
        TestHelper.injectField(service, "scheduler", scheduler);
        TestHelper.injectField(service, "clock", Clock.systemUTC());
        service.init();
        command = new SendMailCommand(service, MockBukkit.createMockPlugin("Conversations"));
        TestHelper.injectField(command, "messages", TestMessages.keysOnly());
        TestHelper.injectField(command, "scheduler", scheduler);
        TestHelper.injectField(command, "ui", ui);
    }

    @AfterEach
    void tearDown() {
        TestHelper.cleanupMocks();
        MockBukkitHelper.safeUnmock();
    }

    @Test
    @DisplayName("the name is looked up on a worker only, and the mail reaches that player")
    void looksTheNameUpOnAWorker() {
        command.sendMail(sender, "Alex", "News");
        assertThat(sender.isConversing()).as("the prompt waits for the answer").isFalse();

        runWorker();
        assertThat(sender.isConversing()).isTrue();
        sender.acceptConversationInput("Hello");

        assertThat(stored).singleElement().satisfies(mail -> {
            assertThat(mail.getReceiverUuid()).isEqualTo(server.remote.get("Alex").toString());
            assertThat(mail.getReceiverName()).isEqualTo("Alex");
        });
        assertThat(server.onWorker).containsExactly("Alex");
        assertThat(server.onServerThread).as("names looked up on the server thread").isEmpty();
    }

    @Test
    @DisplayName("a cached name is handled at once, and so is a second one sent at the same moment")
    void cachedNamesAreHandledAtOnce() {
        server.cached.addAll(Set.of("Alex", "Steve"));

        command.sendMail(sender, "Alex", "First");
        command.sendMail(sender, "Steve", "Second");

        assertThat(workerTasks).isEmpty();
        sender.acceptConversationInput("one");
        assertThat(sender.isConversing()).isTrue();
        sender.acceptConversationInput("two");
        assertThat(stored).extracting(MailData::getContent).startsWith("one");
        assertThat(server.onServerThread).isEmpty();
    }

    @Test
    @DisplayName("a player the server has never seen is refused before anything leaves the hand")
    void unknownPlayerIsRefusedBeforeTheItemIsTaken() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));

        command.sendMailWithItems(sender, "Nobody", "Gift");
        runWorker();

        assertThat(diamonds()).isEqualTo(5);
        assertThat(sender.isConversing()).isFalse();
        assertThat(messages()).containsExactly("[mail.send.looking_up] player=Nobody",
            "[mail.send.player_not_found] player=Nobody");
    }

    @Test
    @DisplayName("the attachment stays in the hand during the lookup and is sent once")
    void attachmentIsTakenAfterTheLookup() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));

        command.sendMailWithItems(sender, "Alex", "Gift");
        assertThat(diamonds()).as("held during the lookup").isEqualTo(5);

        runWorker();
        assertThat(diamonds()).isZero();
        sender.acceptConversationInput("Enjoy");
        assertThat(stored).singleElement().satisfies(mail -> assertThat(service.getItemCount(mail)).isOne());
        assertThat(diamonds()).isZero();
        assertThat(server.onServerThread).isEmpty();
    }

    @Test
    @DisplayName("a sender who quits during the lookup keeps the item, and no mail is written")
    void quittingDuringTheLookupKeepsTheItem() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        command.sendMailWithItems(sender, "Alex", "Gift");
        command.sendMail(sender, "Steve", "News");

        sender.disconnect();
        runWorker();

        assertThat(diamonds()).isEqualTo(5);
        assertThat(sender.isConversing()).isFalse();
        assertThat(stored).isEmpty();
        assertThat(workerTasks).as("later sends of that connection are dropped too").isEmpty();
    }

    @Test
    @DisplayName("an item changed during the lookup is not taken, and the sender is told")
    void changedHandIsNotTaken() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        command.sendMailWithItems(sender, "Alex", "Gift");

        sender.getInventory().setItemInMainHand(new ItemStack(Material.NETHER_STAR, 1));
        runWorker();

        assertThat(sender.getInventory().getItemInMainHand().getType()).isEqualTo(Material.NETHER_STAR);
        assertThat(sender.isConversing()).isFalse();
        assertThat(messages()).containsExactly("[mail.send.looking_up] player=Alex", "[mail.send.item_changed]");
    }

    @Test
    @DisplayName("two attachment sends at the same moment take the item once")
    void twoSendsTakeTheItemOnce() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));

        command.sendMailWithItems(sender, "Alex", "Gift");
        command.sendMailWithItems(sender, "Steve", "Gift");
        runWorker();
        runWorker();
        sender.acceptConversationInput("Enjoy");

        assertThat(stored).singleElement()
            .satisfies(mail -> assertThat(mail.getReceiverName()).isEqualTo("Alex"));
        assertThat(diamonds()).isZero();
        assertThat(sender.isConversing()).isFalse();
        assertThat(messages()).contains("[mail.send.item_changed]");
    }

    @Test
    @DisplayName("sends keep their order: a cached name waits for an earlier lookup of the same sender")
    void sendsKeepTheirOrder() {
        server.cached.add("Steve");
        command.sendMail(sender, "Alex", "First");
        command.sendMail(sender, "Steve", "Second");
        assertThat(sender.isConversing()).isFalse();

        runWorker();
        sender.acceptConversationInput("for Alex");
        runWorker();
        sender.acceptConversationInput("for Steve");

        assertThat(stored).extracting(mail -> mail.getReceiverName() + ": " + mail.getContent())
            .containsExactly("Alex: for Alex", "Steve: for Steve");
    }

    @Test
    @DisplayName("a lookup that fails is reported, and the next one still runs")
    void failedLookupIsReported() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        command.sendMailWithItems(sender, "Alex", "Gift");
        command.sendMail(sender, "Steve", "News");

        server.failing = true;
        runWorker();
        assertThat(messages()).containsExactly("[mail.send.looking_up] player=Alex",
            "[mail.send.lookup_failed] player=Alex", "[mail.send.looking_up] player=Steve");
        assertThat(diamonds()).isEqualTo(5);

        server.failing = false;
        runWorker();
        assertThat(sender.isConversing()).isTrue();
    }

    @Test
    @DisplayName("a module that stops during the lookup tells the sender and takes nothing")
    void stoppingDuringTheLookupTellsTheSender() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        command.sendMailWithItems(sender, "Alex", "Gift");

        service.cancelReceiverLookups();
        assertThat(messages()).containsExactly("[mail.send.looking_up] player=Alex", "[mail.send.cancelled]");

        runWorker();
        assertThat(diamonds()).isEqualTo(5);
        assertThat(sender.isConversing()).isFalse();
    }

    @Test
    @DisplayName("an answer that comes after the module stopped is dropped")
    void answerAfterTheModuleStoppedIsDropped() {
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        command.sendMailWithItems(sender, "Alex", "Gift");
        scheduler.globalOverride = task -> {
            throw new java.util.concurrent.RejectedExecutionException("owner is unloaded");
        };

        runWorker();
        assertThat(diamonds()).isEqualTo(5);
        assertThat(sender.isConversing()).isFalse();
    }

    @Test
    @DisplayName("the attachment selector opens only after the lookup")
    void selectorOpensAfterTheLookup() {
        sender.addAttachment(MockBukkit.createMockPlugin("Permissions"), "ultimail.admin.multiattach", true);

        command.sendMailWithItems(sender, "Nobody", "Gift");
        assertThat(messages()).containsExactly("[mail.send.looking_up] player=Nobody");
        runWorker();
        assertThat(messages()).containsExactly("[mail.send.player_not_found] player=Nobody");
    }

    private void runWorker() {
        Runnable task = workerTasks.poll();
        assertThat(task).as("a lookup waiting for the worker").isNotNull();
        server.worker = true;
        try {
            task.run();
        } finally {
            server.worker = false;
        }
    }

    private int diamonds() {
        return sender.getInventory().all(Material.DIAMOND).values().stream().mapToInt(ItemStack::getAmount).sum();
    }

    private List<String> messages() {
        List<String> lines = new ArrayList<>();
        for (var line = sender.nextComponentMessage(); line != null; line = sender.nextComponentMessage()) {
            lines.add(PlainTextComponentSerializer.plainText().serialize(line));
        }
        return lines;
    }
}
