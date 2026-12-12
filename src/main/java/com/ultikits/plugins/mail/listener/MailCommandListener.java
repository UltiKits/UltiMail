package com.ultikits.plugins.mail.listener;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.EventListener;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

@EventListener
public class MailCommandListener implements Listener {

    @Autowired
    private MailService mailService;

    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        mailService.dispatchPendingCommands();
    }
}
