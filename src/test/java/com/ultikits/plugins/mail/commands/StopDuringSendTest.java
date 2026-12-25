package com.ultikits.plugins.mail.commands;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.testkit.UltiToolsTest;

import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A server stop unloads the module first and disconnects the players later, when neither the framework nor the
 * storage can be used any more. So the unload itself has to end every send that still waits for its text.
 */
@DisplayName("Unloading the module while a sender types the mail's text")
@UltiToolsTest(UltiMail.class)
class StopDuringSendTest {

    @Autowired
    private UltiMail plugin;

    @Autowired
    private MailService service;

    @Autowired
    private SendMailCommand sendMail;

    private ServerMock server;
    private TestTime time;
    private static int players;

    @BeforeEach
    void setUp(ServerMock server) {
        this.server = server;
        time = new TestTime(server);
        if (server.getWorlds().isEmpty()) {
            server.addSimpleWorld("world");
        }
    }

    private PlayerMock senderAtThePrompt() {
        PlayerMock sender = server.addPlayer("sender" + ++players);
        PlayerMock friend = server.addPlayer("friend" + players);
        sender.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        sendMail.sendMailWithItems(sender, friend.getName(), "Gift");
        assertThat(sender.isConversing()).isTrue();
        assertThat(held(sender)).isZero();
        return sender;
    }

    @Test
    @DisplayName("the attachment is back in the inventory before the unload is over")
    void theAttachmentIsReturned() {
        PlayerMock sender = senderAtThePrompt();
        PlayerMock second = senderAtThePrompt();

        plugin.unregisterSelf();

        assertThat(sender.isConversing()).isFalse();
        assertThat(second.isConversing()).isFalse();
        assertThat(held(sender)).isEqualTo(5);
        assertThat(held(second)).isEqualTo(5);
    }

    @Test
    @DisplayName("with a full inventory the attachment exists once, and the disconnect adds nothing")
    void aFullInventoryLosesNothing() {
        PlayerMock sender = senderAtThePrompt();
        for (int slot = 0; slot < sender.getInventory().getSize(); slot++) {
            sender.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
        }

        plugin.unregisterSelf();
        assertThat(sender.isConversing()).isFalse();
        time.advanceTicks(2);
        sender.disconnect();
        time.advanceTicks(2);

        int dropped = sender.getWorld().getEntitiesByClass(Item.class).stream().map(Item::getItemStack)
            .filter(stack -> stack.getType() == Material.DIAMOND).mapToInt(ItemStack::getAmount).sum();
        List<MailData> mails = service.getInbox(sender.getUniqueId());
        assertThat(held(sender)).isZero();
        assertThat(dropped + 5 * mails.size()).isEqualTo(5);
    }

    private static int held(PlayerMock player) {
        return Arrays.stream(player.getInventory().getContents())
            .filter(stack -> stack != null && stack.getType() == Material.DIAMOND).mapToInt(ItemStack::getAmount).sum();
    }
}
