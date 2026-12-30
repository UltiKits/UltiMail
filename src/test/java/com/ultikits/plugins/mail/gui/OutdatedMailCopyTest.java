package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.service.MailService.ClaimResult.Status;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.plugins.mail.utils.TestMessages;
import com.ultikits.plugins.mail.utils.TestScheduler;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.testkit.UltiToolsTest;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Writes made from a mail that was read earlier keep what was stored since, on a real store (UltiMail#128, #129). */
@DisplayName("Writes from an out-of-date copy of a mail")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
@UltiToolsTest(UltiMail.class)
class OutdatedMailCopyTest {

    private static final int ITEMS = 5;

    @Autowired
    private MailService service;

    @Autowired
    private UltiMail plugin;

    private final List<String> ran = new ArrayList<>();

    private PlayerMock player(ServerMock server, String name) {
        PlayerMock player = new PlayerMock(server, name) {
            // MockBukkit does not implement isConnected().
            @Override
            public boolean isConnected() {
                return isOnline();
            }

            @Override
            public boolean performCommand(String command) {
                return ran.add(command);
            }
        };
        server.addPlayer(player);
        return player;
    }

    private DataOperator<MailData> store() {
        return plugin.getDataOperator(MailData.class);
    }

    /** Stores a mail with items and a command, and returns its ID. */
    private String mailFor(PlayerMock receiver, String senderUuid) throws Exception {
        assertThat(service.sendMailInternal(null, "Shop", receiver.getName(), "Gift", "Enjoy",
            new ItemStack[]{new ItemStack(Material.DIAMOND, ITEMS)})).isTrue();
        MailData mail = service.getInbox(receiver.getUniqueId()).stream()
            .filter(sent -> !sent.hasCommands()).findFirst().orElseThrow();
        mail.setCommands("[\"reward\"]");
        mail.setSenderUuid(senderUuid);
        store().update(mail);
        return mail.getId();
    }

    private static int diamonds(PlayerMock player) {
        return player.getInventory().all(Material.DIAMOND).values().stream().mapToInt(ItemStack::getAmount).sum();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("a claim is recorded once, whether or not the copy in the open mailbox was read")
    void itemsAreHandedOverOnce(boolean read, ServerMock server) throws Exception {
        PlayerMock player = player(server, "items" + read);
        String id = mailFor(player, null);
        if (read) {
            service.markAsRead(service.getMail(id));
        }
        MailData copy = service.getMail(id);
        copy.setCommands(null);
        store().update(copy);
        var dialogs = new DialogProbe();
        while (player.nextMessage() != null) { /* drain delivery notifications */ }
        player.setOp(true);
        new MailboxGUI(dialogs.ui, new TestScheduler(), TestMessages.forCode("en"), player, service)
            .open();
        dialogs.select(0);
        assertThat(service.claimAttachment(service.getMail(id), player).getStatus()).isEqualTo(Status.CLAIMED);
        dialogs.select(0);
        assertThat(player.nextMessage()).contains("already claimed");

        assertThat(diamonds(player)).isEqualTo(ITEMS);
        assertThat(service.getMail(id).isClaimed()).isTrue();
        assertThat(service.getMail(id).isRead()).isTrue();
    }

    @Test
    @DisplayName("marking an old copy as read keeps the stored claimed and executed flags")
    void markingAsReadKeepsTheOtherFlags(ServerMock server) throws Exception {
        PlayerMock player = player(server, "read");
        String id = mailFor(player, null);
        MailData copy = service.getMail(id);
        service.executeMailCommands(player, service.getMail(id));
        service.claimAttachment(service.getMail(id), player);

        service.markAsRead(copy);
        assertThat(service.getMail(id).isRead()).isTrue();
        assertThat(service.getMail(id).isClaimed()).isTrue();
        assertThat(service.getMail(id).isCommandsExecuted()).isTrue();

        service.executeMailCommands(player, copy);
        assertThat(ran).containsExactly("reward");
        assertThat(service.claimAttachment(copy, player).getStatus()).isEqualTo(Status.NOTHING_TO_CLAIM);
        assertThat(diamonds(player)).isEqualTo(ITEMS);
    }

    @Test
    @DisplayName("claiming keeps the stored executed flag, and running commands keeps the stored claimed flag")
    void claimsAndCommandsKeepEachOthersFlag(ServerMock server) throws Exception {
        PlayerMock player = player(server, "both");
        String first = mailFor(player, null);
        MailData copy = service.getMail(first);
        service.executeMailCommands(player, service.getMail(first));
        assertThat(service.claimAttachment(copy, player).getStatus()).isEqualTo(Status.CLAIMED);
        service.executeMailCommands(player, service.getMail(first));
        assertThat(ran).containsExactly("reward");

        String second = mailFor(player, null);
        copy = service.getMail(second);
        assertThat(service.claimAttachment(service.getMail(second), player).getStatus()).isEqualTo(Status.CLAIMED);
        service.executeMailCommands(player, copy);
        assertThat(service.claimAttachment(service.getMail(second), player).getStatus())
            .isEqualTo(Status.NOTHING_TO_CLAIM);
        assertThat(diamonds(player)).isEqualTo(2 * ITEMS);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("deleting an old copy keeps the other stored flags, with and without commands")
    void deletingKeepsTheOtherFlags(boolean commands, ServerMock server) throws Exception {
        PlayerMock player = player(server, "delete" + commands);
        UUID sender = UUID.randomUUID();
        String id = mailFor(player, sender.toString());
        MailData copy = service.getMail(id);
        if (!commands) {
            copy.setCommands(null);
            store().update(copy);
        }
        service.markAsRead(service.getMail(id));
        service.claimAttachment(service.getMail(id), player);

        assertThat(service.recordDeletion(copy, sender)).isTrue();

        MailData stored = service.getMail(id);
        assertThat(stored.isDeletedBySender()).isTrue();
        assertThat(stored.isRead()).isTrue();
        assertThat(stored.isClaimed()).isTrue();
        assertThat(service.claimAttachment(stored, player).getStatus()).isEqualTo(Status.NOTHING_TO_CLAIM);
    }

    @Test
    @DisplayName("a sender's deletion survives everything the receiver does from an older copy (UltiMail#47)")
    void anOldCopyDoesNotUndoTheSendersDeletion(ServerMock server) throws Exception {
        PlayerMock player = player(server, "sentbox");
        UUID sender = UUID.randomUUID();
        String id = mailFor(player, sender.toString());
        MailData copy = service.getMail(id);
        assertThat(service.recordDeletion(service.getMail(id), sender)).isTrue();

        service.markAsRead(copy);
        assertThat(service.getMail(id).isDeletedBySender()).as("after reading").isTrue();
        service.executeMailCommands(player, copy);
        assertThat(service.getMail(id).isDeletedBySender()).as("after the commands").isTrue();
        assertThat(service.claimAttachment(copy, player).getStatus()).isEqualTo(Status.CLAIMED);
        assertThat(service.getMail(id).isDeletedBySender()).as("after the claim").isTrue();

        copy.setDeletedBySender(false);
        assertThat(service.recordDeletion(copy, player.getUniqueId())).isTrue();
        assertThat(service.getMail(id)).as("deleted by both sides").isNull();
    }

    @Test
    @DisplayName("unloading the module keeps commands that are still waiting for the next read (UltiMail#131)")
    void unloadingKeepsWaitingCommands(ServerMock server) throws Exception {
        PlayerMock player = player(server, "stop");
        String id = mailFor(player, null);
        service.executeMailCommandsDeferred(player, service.getMail(id));
        assertThat(service.getMail(id).isCommandsExecuted()).isTrue();

        plugin.unregisterSelf();
        server.getScheduler().performTicks(3);
        service.dispatchPendingCommands();

        assertThat(ran).isEmpty();
        assertThat(service.getMail(id).isCommandsExecuted()).isFalse();
        service.executeMailCommands(player, service.getMail(id));
        assertThat(ran).containsExactly("reward");
    }

    @Test
    @DisplayName("a deletion goes by the stored claimed flag, so unclaimed items stay claimable")
    void deletingKeepsItemsThatAreStoredAsUnclaimed(ServerMock server) throws Exception {
        PlayerMock player = player(server, "unclaimed");
        String id = mailFor(player, null);
        MailData copy = service.getMail(id);
        copy.setClaimed(true);

        assertThat(service.recordDeletion(copy, player.getUniqueId())).isFalse();

        assertThat(service.getMail(id).isDeletedByReceiver()).isFalse();
        assertThat(service.claimAttachment(service.getMail(id), player).getStatus()).isEqualTo(Status.CLAIMED);
        assertThat(diamonds(player)).isEqualTo(ITEMS);
    }

    @Test
    @DisplayName("a mail claimed elsewhere between the read and the write is handed over once")
    void aClaimMadeBetweenReadAndWriteWins(ServerMock server) throws Exception {
        PlayerMock player = player(server, "between");
        String id = mailFor(player, null);
        MailData copy = service.getMail(id);
        DataOperator<MailData> real = store();
        AtomicReference<Status> elsewhere = new AtomicReference<>();

        Status here = with(afterFirstRead(real, () -> {
            TestHelper.injectField(service, "dataOperator", real);
            elsewhere.set(service.claimAttachment(real.getById(id), player).getStatus());
        }), real, () -> service.claimAttachment(copy, player).getStatus());

        assertThat(elsewhere.get()).isEqualTo(Status.CLAIMED);
        assertThat(here).isEqualTo(Status.NOTHING_TO_CLAIM);
        assertThat(copy.isClaimed()).as("tells the caller why there was nothing to claim").isTrue();
        assertThat(diamonds(player)).isEqualTo(ITEMS);
    }

    @Test
    @DisplayName("another flag stored between the read and the write is kept, and the claim still succeeds")
    void aClaimIsRetriedOnTheNewerRow(ServerMock server) throws Exception {
        PlayerMock player = player(server, "retry");
        String id = mailFor(player, null);
        MailData copy = service.getMail(id);
        DataOperator<MailData> real = store();

        Status here = with(afterFirstRead(real, () -> real.update("deleted_by_sender", true, id)), real,
            () -> service.claimAttachment(copy, player).getStatus());

        assertThat(here).isEqualTo(Status.CLAIMED);
        assertThat(diamonds(player)).isEqualTo(ITEMS);
        assertThat(real.getById(id).isDeletedBySender()).isTrue();
        assertThat(real.getById(id).isClaimed()).isTrue();
    }

    @Test
    @DisplayName("claims and commands are not refused while another thread keeps storing mails")
    void otherWritesDoNotRefuseAClaim(ServerMock server) throws Exception {
        int mails = 100;
        PlayerMock player = player(server, "busy");
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < mails; i++) {
            ids.add(mailFor(player, null));
        }
        DataOperator<MailData> real = store();
        AtomicBoolean stop = new AtomicBoolean();
        AtomicInteger stored = new AtomicInteger();
        CountDownLatch writing = new CountDownLatch(1);
        Thread broadcast = new Thread(() -> {
            while (!stop.get()) {
                service.sendMailInternal(null, "Shop", player.getName(), "News", "Text", null);
                stored.incrementAndGet();
                writing.countDown();
            }
        });
        broadcast.start();
        int claimed = 0;
        try {
            assertThat(writing.await(10, TimeUnit.SECONDS)).isTrue();
            for (String id : ids) {
                service.executeMailCommands(player, real.getById(id));
                if (service.claimAttachment(real.getById(id), player).getStatus() == Status.CLAIMED) {
                    claimed++;
                }
                player.getInventory().clear();
            }
        } finally {
            stop.set(true);
            broadcast.join();
        }

        assertThat(stored.get()).as("other writes during the claims").isGreaterThan(mails / 10);
        assertThat(claimed).isEqualTo(mails);
        assertThat(ran).hasSize(mails);
    }

    private interface Action<T> {
        T run() throws Exception;
    }

    private interface Interruption {
        void run() throws Exception;
    }

    private <T> T with(DataOperator<MailData> operator, DataOperator<MailData> real, Action<T> action) throws Exception {
        TestHelper.injectField(service, "dataOperator", operator);
        try {
            return action.run();
        } finally {
            TestHelper.injectField(service, "dataOperator", real);
        }
    }

    /** Forwards every call to the real store; the first read is followed by {@code interruption}. */
    @SuppressWarnings("unchecked")
    private static DataOperator<MailData> afterFirstRead(DataOperator<MailData> real, Interruption interruption) {
        AtomicBoolean first = new AtomicBoolean(true);
        return (DataOperator<MailData>) Proxy.newProxyInstance(DataOperator.class.getClassLoader(),
            new Class<?>[]{DataOperator.class}, (proxy, called, arguments) -> {
                Object result;
                try {
                    result = called.invoke(real, arguments);
                } catch (InvocationTargetException failure) {
                    throw failure.getCause();
                }
                if ("getById".equals(called.getName()) && first.getAndSet(false)) {
                    interruption.run();
                }
                return result;
            });
    }
}
