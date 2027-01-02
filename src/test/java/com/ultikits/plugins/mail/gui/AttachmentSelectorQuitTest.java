package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.ui.UiService;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Quit custody against the REAL framework ({@code @UltiToolsTest}, real {@code UiService}, real
 * session and quit listener): an attachment selector left open, unconfirmed, when its viewer
 * disconnects must hand the items back while the quit event is still being dispatched
 * (75 review P1-2). On 7.8.0 the framework's close callback for a quitting viewer completes only
 * on a later tick, which on Paper 26.3 is after the player has been saved — 6.x returned inside
 * the event and this test pins that the 7.x rewrite kept the invariant. The Mockito page tests
 * cannot show this because their {@code UiService} and close timing are stubs.
 */
@DisplayName("Attachment selector quit settlement on the real framework")
@UltiToolsTest(UltiMail.class)
class AttachmentSelectorQuitTest {

    @Autowired
    private UiService ui;

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private Messages messages;

    @Autowired
    private MailService service;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("items are back in the inventory while the quit event is still dispatching")
    void quitReturnsItemsInsideTheQuitEvent(boolean replace, ServerMock server) {
        TestTime time = new TestTime(server);
        PlayerMock player = server.addPlayer("quitting-sender");

        AttachmentSelectorPage page = new AttachmentSelectorPage(ui, scheduler, messages,
                player, 27, items -> { }, () -> { }, service::giveBack);
        page.open();
        time.advanceTicks(1);

        List<ItemStack> contents = new ArrayList<>(
                Collections.nCopies(AttachmentSelectorPage.CONTENT_SIZE, ItemStack.empty()));
        contents.set(0, new ItemStack(Material.STONE, 2));
        contents.set(4, new ItemStack(Material.DIRT, 1));
        page.container().load(contents);
        time.advanceTicks(1);
        assertThat(countType(player, Material.STONE)).isZero(); // still held by the container

        if (replace) {
            new AttachmentSelectorPage(ui, scheduler, messages, player, 27,
                    items -> { }, () -> { }, service::giveBack).open();
            // The replacement is registered but waits for the next tick, so the first page closes after the quit.
            assertThat(countType(player, Material.STONE)).isZero();
        }

        // PlayerMock.disconnect() dispatches PlayerQuitEvent synchronously, like
        // PlayerList.remove does on Paper — the player's save is still ahead at this point.
        player.disconnect();

        // The return must already be complete HERE; on the old flow nothing had returned yet
        // because the framework's close step had not run.
        assertThat(countType(player, Material.STONE)).isEqualTo(2);
        assertThat(countType(player, Material.DIRT)).isEqualTo(1);

        // Let the framework finish the deferred close; nothing may arrive a second time.
        time.advanceTicks(5);
        assertThat(countType(player, Material.STONE)).isEqualTo(2);
        assertThat(countType(player, Material.DIRT)).isEqualTo(1);
    }

    private static int countType(PlayerMock player, Material material) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }
}
