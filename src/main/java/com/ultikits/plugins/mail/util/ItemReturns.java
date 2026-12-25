package com.ultikits.plugins.mail.util;

import com.ultikits.ultitools.ui.UiService;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The single place this module hands items back to a player.
 * <p>
 * {@code Inventory#addItem} returns the stacks it could not fit. Every call site that discards
 * that return value destroys those items whenever the player's inventory happens to be full --
 * the defect class behind {@code UltiKits/UltiMail#27}. A drop on the ground can be refused by
 * another plugin without an exception, which destroyed them as well ({@code UltiKits/UltiMail#135}).
 * <p>
 * "Single place" is meant literally, and is checkable: {@code grep -rn "addItem\|dropItem"
 * src/main/java} finds no hand-over outside this class. Other classes reach it through
 * {@code MailService#giveBack}, which decides what happens to the items it could not deliver.
 *
 * @author wisdomme
 * @version 1.2.0
 */
public final class ItemReturns {

    private ItemReturns() {
    }

    /**
     * Gives {@code items} to {@code player}. What fits is in the inventory when this method returns, so a
     * return made while the player quits is still covered by the save that follows. The framework then tries
     * to deliver the rest on a later tick, into the inventory or on the ground, and reports what it could not
     * deliver: a refused drop, or everything if the player has left by then.
     * <p>
     * Null and air entries are ignored, so callers do not have to filter their own arrays -- an attachment
     * array read back out of a conversation's session data legitimately contains both.
     *
     * @param ui          delivers what does not fit
     * @param player      the player to give the items to, never {@code null}
     * @param undelivered receives the items that reached neither the inventory nor the ground; not called if
     *                    there are none
     * @param items       the items to give; may be empty, and may contain nulls
     */
    public static void give(UiService ui, Player player, Consumer<List<ItemStack>> undelivered, ItemStack... items) {
        List<ItemStack> real = new ArrayList<>(items.length);
        for (ItemStack item : items) {
            if (item != null && !item.getType().isAir()) {
                real.add(item);
            }
        }
        if (real.isEmpty()) {
            return;
        }
        Map<Integer, ItemStack> overflow =
                player.getInventory().addItem(real.toArray(new ItemStack[0]));
        if (overflow.isEmpty()) {
            return;
        }
        ui.deliver(player, List.copyOf(overflow.values())).thenAccept(delivery -> {
            if (!delivery.undelivered().isEmpty()) {
                undelivered.accept(delivery.undelivered());
            }
        });
    }

    /**
     * Drops {@code items} where the player is, or was last, on the current tick.
     *
     * @return the items whose drop was refused or failed
     */
    public static List<ItemStack> dropNow(Player player, List<ItemStack> items) {
        List<ItemStack> refused = new ArrayList<>();
        for (ItemStack item : items) {
            try {
                if (player.getWorld().dropItemNaturally(player.getLocation(), item).isValid()) {
                    continue;
                }
            } catch (RuntimeException failure) {
                // Reported with the refused items: the caller logs all of them for manual recovery.
            }
            refused.add(item);
        }
        return refused;
    }
}
