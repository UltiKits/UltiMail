package com.ultikits.plugins.mail.util;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The single place this module hands items back to a player.
 * <p>
 * {@code Inventory#addItem} returns the stacks it could not fit. Every call site that discards
 * that return value destroys those items whenever the player's inventory happens to be full --
 * the defect class behind {@code UltiKits/UltiMail#27}. A drop on the ground can be refused by
 * another plugin without an exception, which destroyed them as well ({@code UltiKits/UltiMail#135}).
 * <p>
 * "Single place" is meant literally, and is checkable: {@code grep -rn "addItem\|dropItem"
 * src/main/java} finds no hand-over outside this class. Other classes reach it through {@code MailService},
 * which decides what happens to the items that did not fit.
 *
 * @author wisdomme
 * @version 1.2.0
 */
public final class ItemReturns {

    private ItemReturns() {
    }

    /**
     * Puts {@code items} into the player's inventory. What fits is there when this method returns, so a return
     * made while the player quits is still covered by the save that follows.
     * <p>
     * Null and air entries are ignored, so callers do not have to filter their own arrays -- an attachment
     * array read back out of a conversation's session data legitimately contains both.
     *
     * @return the items that did not fit
     */
    public static List<ItemStack> addToInventory(Player player, ItemStack... items) {
        List<ItemStack> real = new ArrayList<>(items.length);
        for (ItemStack item : items) {
            if (item != null && !item.getType().isAir()) {
                real.add(item);
            }
        }
        if (real.isEmpty()) {
            return List.of();
        }
        return List.copyOf(player.getInventory().addItem(real.toArray(new ItemStack[0])).values());
    }

    /**
     * Puts the first stack into the player's main hand if that is empty.
     *
     * @return the other items, or all of them
     */
    public static ItemStack[] toMainHand(Player player, ItemStack... items) {
        if (items.length == 0 || !player.getInventory().getItemInMainHand().getType().isAir()) {
            return items;
        }
        player.getInventory().setItemInMainHand(items[0]);
        return Arrays.copyOfRange(items, 1, items.length);
    }

    /**
     * Drops {@code items} where the player is, or was last, on the current tick. Only that player can pick them up.
     *
     * @return the items whose drop was refused or failed
     */
    public static List<ItemStack> dropNow(Player player, List<ItemStack> items) {
        List<ItemStack> refused = new ArrayList<>();
        for (ItemStack item : items) {
            try {
                if (player.getWorld().dropItemNaturally(player.getLocation(), item,
                        drop -> drop.setOwner(player.getUniqueId())).isValid()) {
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
