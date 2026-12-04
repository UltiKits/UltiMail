package com.ultikits.plugins.mail.listener;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.EventListener;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.time.Duration;

/**
 * Listener for mail notifications with clickable messages.
 *
 * @author wisdomme
 * @version 1.1.0
 */
@EventListener
public class MailNotifyListener implements Listener {

    @Autowired
    private Messages messages;

    @Autowired
    private MailService mailService;

    @Autowired
    private MailConfig config;

    @Autowired
    private Scheduler scheduler;

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!config.isNotifyOnJoin()) {
            return;
        }

        Player player = event.getPlayer();

        // Delayed notification on the player's own scheduling context; the module scheduler owns
        // the task and cancels it on unload.
        scheduler.entity(player).runLater(Duration.ofSeconds(config.getNotifyDelay()), () -> {
            if (!player.isOnline()) {
                return;
            }

            int unreadCount = mailService.getUnreadCount(player.getUniqueId());
            if (unreadCount > 0) {
                sendClickableNotification(player, unreadCount);
            }
        });
    }

    /**
     * Send a clickable notification message.
     * <p>
     * The text is the message catalogue's: {@code mail.notify.new_mail} with the unread count in
     * its {@code <count>}, then {@code mail.notify.click_to_view}, which carries its own brackets
     * and bold styling, as the clickable part. Both are rendered in the viewer's language; the
     * clickable part runs {@code /mail read} and shows {@code mail.notify.hover_text} on hover.
     *
     * @param player the player to notify
     * @param unreadCount the number of unread mails
     */
    private void sendClickableNotification(Player player, int unreadCount) {
        Component message = messages.render(messages.key("mail.notify.new_mail"), player,
                Arg.number("count", unreadCount));
        Component hover = messages.render(messages.key("mail.notify.hover_text"), player);
        Component clickable = messages.render(messages.key("mail.notify.click_to_view"), player)
                .clickEvent(ClickEvent.runCommand("/mail read"))
                .hoverEvent(HoverEvent.showText(hover));

        player.sendMessage(Component.text("✉ ", NamedTextColor.GOLD)
                .append(message)
                .append(Component.space())
                .append(clickable));
    }
}
