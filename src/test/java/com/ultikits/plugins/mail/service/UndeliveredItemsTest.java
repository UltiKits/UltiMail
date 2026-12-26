package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.commands.MailCommand;
import com.ultikits.plugins.mail.commands.SendMailCommand;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService.ClaimResult.Status;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;

import org.bukkit.Material;
import org.bukkit.conversations.Conversation;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Items that do not fit in the inventory, on the framework's real {@code UiService} and storage. A claim keeps them
 * in the owner's mailbox. Other returns drop them, and keep them there only if the drop is refused (UltiMail#135).
 * No item is ever both handed over and kept.
 */
@DisplayName("Items that do not fit in the inventory")
@UltiToolsTest(UltiMail.class)
class UndeliveredItemsTest {

    @Autowired
    private MailService service;

    @Autowired
    private SendMailCommand sendMail;

    @Autowired
    private MailCommand mailCommand;

    private ServerMock server;
    private TestTime time;
    private PlayerMock player;
    private Conversation conversation;
    private final DropGuard guard = new DropGuard();

    /** The server lives as long as the class, so every test uses its own players. */
    private static int players;

    /** A protection plugin that refuses item drops while {@link #active}. */
    public static final class DropGuard implements Listener {
        boolean active = true;

        @EventHandler
        public void onSpawn(ItemSpawnEvent event) {
            event.setCancelled(active);
        }
    }

    @BeforeEach
    void setUp(ServerMock server) {
        this.server = server;
        time = new TestTime(server);
        if (server.getWorlds().isEmpty()) {
            server.addSimpleWorld("world");
        }
        server.getPluginManager().registerEvents(guard, MockBukkit.createMockPlugin("DropGuard"));
        player = new PlayerMock(server, "owner" + ++players) {
            // MockBukkit does not implement isConnected().
            @Override
            public boolean isConnected() {
                return isOnline();
            }

            @Override
            public boolean beginConversation(Conversation started) {
                conversation = started;
                return super.beginConversation(started);
            }
        };
        server.addPlayer(player);
    }

    @AfterEach
    void tearDown() {
        HandlerList.unregisterAll(guard);
        player.getWorld().getEntitiesByClass(Item.class).forEach(Item::remove);
    }

    @Test
    @DisplayName("a claim with a full inventory keeps the items as a mail that can be claimed once")
    void aClaimWithAFullInventoryKeepsTheItemsInTheMailbox() throws Exception {
        guard.active = false;
        fillInventory(0);

        MailService.ClaimResult result = claimNewMail(new ItemStack(Material.DIAMOND, 5), new ItemStack(Material.DIAMOND, 7));

        assertThat(result.getStatus()).isEqualTo(Status.CLAIMED);
        assertThat(amount(List.of(result.getItems()))).isEqualTo(12);
        assertThat(dropped() + held()).isZero();
        assertThat(mailed()).isEqualTo(12);
        assertThat(unclaimed()).singleElement().satisfies(kept -> assertThat(kept.getSubject()).isEqualTo("Returned items"));
        assertThat(messages()).anyMatch(line ->
            line.contains("2 item stack(s) did not fit in your inventory. They are kept in your mailbox: /mail inbox"));

        player.getInventory().clear();
        MailData kept = unclaimed().get(0);
        assertThat(service.claimAttachment(kept, player).getStatus()).isEqualTo(Status.CLAIMED);
        time.advanceTicks(2);
        assertThat(held()).isEqualTo(12);
        assertThat(mailed() + dropped()).isZero();
        assertThat(service.claimAttachment(kept, player).getStatus()).isEqualTo(Status.NOTHING_TO_CLAIM);
    }

    @Test
    @DisplayName("only the part of a claim that does not fit is kept, and the result names all items of the mail")
    void onlyTheRestIsKept() {
        guard.active = false;
        fillInventory(0);
        player.getInventory().setItem(3, new ItemStack(Material.DIAMOND, 20));

        MailService.ClaimResult result = claimNewMail(new ItemStack(Material.DIAMOND, 60));

        assertThat(held()).isEqualTo(64);
        assertThat(mailed()).isEqualTo(16);
        assertThat(dropped()).isZero();
        assertThat(result.getStatus()).isEqualTo(Status.CLAIMED);
        assertThat(amount(List.of(result.getItems()))).isEqualTo(60);
    }

    @Test
    @DisplayName("a claim that fits into a stack the player already has keeps nothing")
    void aClaimThatFitsIntoAnExistingStackKeepsNothing() {
        guard.active = false;
        fillInventory(0);
        player.getInventory().setItem(3, new ItemStack(Material.DIAMOND, 20));

        assertThat(claimNewMail(new ItemStack(Material.DIAMOND, 44)).getStatus()).isEqualTo(Status.CLAIMED);

        assertThat(held()).isEqualTo(64);
        assertThat(mailed() + dropped()).isZero();
        assertThat(inbox()).hasSize(1);
    }

    @Test
    @DisplayName("/mail claim still asks for empty slots first and leaves the mail unclaimed")
    void theCommandStillAsksForEmptySlots() {
        guard.active = false;
        service.sendMailInternal(null, "Shop", player.getName(), "Gift", "Enjoy",
            new ItemStack[]{new ItemStack(Material.DIAMOND, 5)});
        fillInventory(0);
        mailCommand.inbox(player);

        mailCommand.claim(player, 1);
        time.advanceTicks(2);

        assertThat(messages()).anyMatch(line -> line.contains("Inventory full! Need 1 empty slots"));
        assertThat(held() + dropped()).isZero();
        assertThat(mailed()).isEqualTo(5);
        assertThat(inbox()).hasSize(1);

        player.getInventory().setItem(3, null);
        mailCommand.claim(player, 1);
        assertThat(held()).isEqualTo(5);
        assertThat(mailed() + dropped()).isZero();
    }

    @Test
    @DisplayName("control: an attachment returned by a cancelled send is dropped, and nothing is mailed")
    void allowedDropIsNotKept() {
        guard.active = false;
        startSendWithDiamonds();
        fillInventory(0);

        player.acceptConversationInput("cancel");
        time.advanceTicks(2);

        assertThat(dropped()).isEqualTo(5);
        assertThat(held() + mailed()).isZero();
        assertThat(inbox()).isEmpty();
    }

    @Test
    @DisplayName("an attachment returned by a cancelled send is kept when its drop is refused")
    void cancelledSendKeepsTheAttachment() {
        startSendWithDiamonds();
        fillInventory(0);

        player.acceptConversationInput("cancel");
        time.advanceTicks(2);

        assertThat(held() + dropped()).isZero();
        assertThat(mailed()).isEqualTo(5);
    }

    @Test
    @DisplayName("a sender who quits with a full inventory finds the attachment in the mailbox, and only there")
    void quittingSenderFindsTheAttachmentInTheMailbox() {
        startSendWithDiamonds();
        fillInventory(0);

        player.abandonConversation(conversation);
        player.disconnect();
        time.advanceTicks(3);

        assertThat(held() + dropped()).isZero();
        assertThat(mailed()).isEqualTo(5);
    }

    @Test
    @DisplayName("a sender who quits with room gets the attachment back before the quit is over")
    void quittingSenderWithRoomGetsTheAttachmentAtOnce() {
        startSendWithDiamonds();

        player.abandonConversation(conversation);
        assertThat(held()).isEqualTo(5);
        player.disconnect();
        time.advanceTicks(3);

        assertThat(held()).isEqualTo(5);
        assertThat(mailed() + dropped()).isZero();
    }

    /** Claims a new mail through the service, as another plugin does. */
    private MailService.ClaimResult claimNewMail(ItemStack... items) {
        assertThat(service.sendMailInternal(null, "Shop", player.getName(), "Gift", "Enjoy", items)).isTrue();
        MailService.ClaimResult result = service.claimAttachment(inbox().get(0), player);
        time.advanceTicks(2);
        return result;
    }

    private void startSendWithDiamonds() {
        PlayerMock friend = server.addPlayer("friend" + players);
        player.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        sendMail.sendMailWithItems(player, friend.getName(), "Gift");
        assertThat(player.isConversing()).isTrue();
        assertThat(held()).isZero();
    }

    private void fillInventory(int from) {
        for (int slot = from; slot < player.getInventory().getSize(); slot++) {
            player.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
        }
    }

    private List<MailData> inbox() {
        return service.getInbox(player.getUniqueId());
    }

    private List<MailData> unclaimed() {
        return inbox().stream().filter(mail -> mail.hasItems() && !mail.isClaimed()).toList();
    }

    private int held() {
        return amount(java.util.Arrays.asList(player.getInventory().getContents()));
    }

    private int dropped() {
        return amount(player.getWorld().getEntitiesByClass(Item.class).stream()
            .filter(Item::isValid).map(Item::getItemStack).toList());
    }

    /** The diamonds the player can still claim. */
    private int mailed() {
        List<ItemStack> stored = new ArrayList<>();
        try {
            Method read = MailService.class.getDeclaredMethod("deserializeItems", String.class);
            read.setAccessible(true); // NOPMD - reads the stored attachment exactly as a claim does
            for (MailData mail : unclaimed()) {
                stored.addAll(List.of((ItemStack[]) read.invoke(service, mail.getItems())));
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return amount(stored);
    }

    private static int amount(List<ItemStack> stacks) {
        return stacks.stream().filter(stack -> stack != null && stack.getType() == Material.DIAMOND)
            .mapToInt(ItemStack::getAmount).sum();
    }

    private List<String> messages() {
        List<String> lines = new ArrayList<>();
        for (var line = player.nextComponentMessage(); line != null; line = player.nextComponentMessage()) {
            lines.add(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(line));
        }
        return lines;
    }
}
