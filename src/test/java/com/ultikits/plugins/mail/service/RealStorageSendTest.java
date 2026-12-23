package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.entity.MailData;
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
