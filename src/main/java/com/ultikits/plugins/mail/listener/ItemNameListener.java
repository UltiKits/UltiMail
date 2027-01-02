package com.ultikits.plugins.mail.listener;

import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.EventListener;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.ui.layout.ItemNames;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Asks for an item name when a player joins or changes the language. The framework loads a language in the
 * background the first time a name is needed in it, and a letter opened before that shows English names.
 */
@EventListener
public class ItemNameListener implements Listener {
    @Autowired
    private Scheduler scheduler;

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        load(event.getPlayer());
    }

    @EventHandler
    public void onLocaleChange(PlayerLocaleChangeEvent event) {
        // The player still has the old language during this event.
        Player player = event.getPlayer();
        scheduler.entity(player).runLater(java.time.Duration.ofMillis(50), () -> load(player));
    }

    private static void load(Player player) {
        var item = new ItemStack(Material.PAPER);
        // Any item will do. The name of its own keeps the lookup to the player's language.
        item.editMeta(meta -> meta.itemName(Component.text("-")));
        ItemNames.of(item, player);
    }
}
