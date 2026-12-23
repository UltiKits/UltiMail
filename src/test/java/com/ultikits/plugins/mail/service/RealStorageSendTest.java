package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService.ClaimResult.Status;
import com.ultikits.plugins.mail.utils.TestHelper;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.testkit.UltiToolsTest;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The rules {@link MailService} uses to tell a stored mail from a missing one, on a real store (UltiMail#124). */
@DisplayName("Sending on the framework's real storage")
@UltiToolsTest(UltiMail.class)
class RealStorageSendTest {

    private static final ItemStack[] ITEMS = {new ItemStack(Material.DIAMOND, 5)};

    @Autowired
    private MailService service;

    @Autowired
    private UltiMail plugin;

    @Test
    @DisplayName("an insert that writes and then throws leaves no mail")
    void failedInsertLeavesNoMail(ServerMock server) throws Exception {
        PlayerMock receiver = server.addPlayer("first");
        DataOperator<MailData> real = plugin.getDataOperator(MailData.class);

        assertThat(sendThrough("first", throwingAfter("insert", real), real)).isFalse();
        assertThat(service.getInbox(receiver.getUniqueId())).isEmpty();

        assertThat(sendThrough("first", real, real)).as("control: the same send works without the fault").isTrue();
        assertThat(service.getInbox(receiver.getUniqueId())).hasSize(1);
    }

    @Test
    @DisplayName("a commit that succeeds and then reports an error is found by the mail's ID")
    void reportedCommitFailureFindsTheMail(ServerMock server) throws Exception {
        PlayerMock receiver = server.addPlayer("second");
        DataOperator<MailData> real = plugin.getDataOperator(MailData.class);

        assertThat(sendThrough("second", throwingAfter("transaction", real), real)).isTrue();
        assertThat(service.getInbox(receiver.getUniqueId())).singleElement()
            .satisfies(mail -> assertThat(service.getItemCount(mail)).isEqualTo(1));
    }

    @Test
    @DisplayName("a claim whose commit succeeds and then reports an error is found recorded and handed over once (UltiMail#128)")
    void reportedClaimCommitFailureHandsOverOnce(ServerMock server) throws Exception {
        PlayerMock receiver = connectedPlayer(server, "third");
        DataOperator<MailData> real = plugin.getDataOperator(MailData.class);
        assertThat(sendThrough("third", real, real)).isTrue();

        assertThat(claimThrough(receiver, throwingAfter("transaction", real), real)).isEqualTo(Status.CLAIMED);
        assertThat(diamonds(receiver)).isEqualTo(5);
        assertThat(claimThrough(receiver, real, real)).isEqualTo(Status.NOTHING_TO_CLAIM);
        assertThat(diamonds(receiver)).isEqualTo(5);
    }

    @Test
    @DisplayName("a claim whose update writes and then throws is rolled back, and a retry hands it over once (UltiMail#128)")
    void failedClaimUpdateIsRolledBack(ServerMock server) throws Exception {
        PlayerMock receiver = connectedPlayer(server, "fourth");
        DataOperator<MailData> real = plugin.getDataOperator(MailData.class);
        assertThat(sendThrough("fourth", real, real)).isTrue();

        assertThat(claimThrough(receiver, throwingAfter("updateCounted", real), real)).isEqualTo(Status.NOT_RECORDED);
        assertThat(diamonds(receiver)).isZero();
        assertThat(service.getInbox(receiver.getUniqueId()).get(0).isClaimed()).isFalse();

        assertThat(claimThrough(receiver, real, real)).isEqualTo(Status.CLAIMED);
        assertThat(diamonds(receiver)).isEqualTo(5);
    }

    @Test
    @DisplayName("commands run once when their marker is stored but reported as failed, or fails before the commit (UltiMail#129)")
    void reportedMarkerFailureRunsCommandsOnce(ServerMock server) throws Exception {
        List<String> ran = new ArrayList<>();
        PlayerMock reader = new PlayerMock(server, "fifth") {
            @Override
            public boolean performCommand(String command) {
                return ran.add(command);
            }
        };
        server.addPlayer(reader);
        DataOperator<MailData> real = plugin.getDataOperator(MailData.class);
        for (String method : List.of("transaction", "updateCounted")) {
            ran.clear();
            MailData sent = new MailData();
            sent.setId(UUID.randomUUID().toString());
            sent.setReceiverUuid(reader.getUniqueId().toString());
            sent.setReceiverName("fifth");
            sent.setSubject(method);
            sent.setCommands("[\"reward\"]");
            real.insert(sent);

            readThrough(reader, sent.getId(), throwingAfter(method, real), real);
            assertThat(ran).as(method).hasSize("transaction".equals(method) ? 1 : 0);
            readThrough(reader, sent.getId(), real, real);
            readThrough(reader, sent.getId(), real, real);
            assertThat(ran).as(method).containsExactly("reward");
            assertThat(real.getById(sent.getId()).isCommandsExecuted()).isTrue();
        }
    }

    private void readThrough(PlayerMock reader, String id, DataOperator<MailData> operator,
                             DataOperator<MailData> real) throws Exception {
        MailData mail = real.getById(id);
        TestHelper.injectField(service, "dataOperator", operator);
        try {
            service.executeMailCommands(reader, mail);
        } finally {
            TestHelper.injectField(service, "dataOperator", real);
        }
    }

    private static PlayerMock connectedPlayer(ServerMock server, String name) {
        PlayerMock player = new PlayerMock(server, name) {
            // MockBukkit does not implement isConnected().
            @Override
            public boolean isConnected() {
                return isOnline();
            }
        };
        server.addPlayer(player);
        return player;
    }

    private static int diamonds(PlayerMock player) {
        return player.getInventory().all(Material.DIAMOND).values().stream().mapToInt(ItemStack::getAmount).sum();
    }

    /** Claims the player's only mail, read from the real store as {@code /mail claim} does. */
    private Status claimThrough(PlayerMock player, DataOperator<MailData> operator,
                                DataOperator<MailData> real) throws Exception {
        MailData mail = service.getInbox(player.getUniqueId()).get(0);
        TestHelper.injectField(service, "dataOperator", operator);
        try {
            return service.claimAttachment(mail, player).getStatus();
        } finally {
            TestHelper.injectField(service, "dataOperator", real);
        }
    }

    /** Forwards every call to the real store, then reports an error after {@code method} has finished there. */
    @SuppressWarnings("unchecked")
    private static DataOperator<MailData> throwingAfter(String method, DataOperator<MailData> real) {
        return (DataOperator<MailData>) Proxy.newProxyInstance(DataOperator.class.getClassLoader(),
            new Class<?>[]{DataOperator.class}, (proxy, called, arguments) -> {
                Object result;
                try {
                    result = called.invoke(real, arguments);
                } catch (InvocationTargetException failure) {
                    throw failure.getCause();
                }
                if (called.getName().equals(method)) {
                    throw new DataAccessException("Read timed out");
                }
                return result;
            });
    }

    private boolean sendThrough(String receiver, DataOperator<MailData> operator,
                                DataOperator<MailData> real) throws Exception {
        TestHelper.injectField(service, "dataOperator", operator);
        try {
            return service.sendMailInternal(null, "Shop", receiver, "Gift", "Enjoy", ITEMS.clone());
        } finally {
            TestHelper.injectField(service, "dataOperator", real);
        }
    }
}
