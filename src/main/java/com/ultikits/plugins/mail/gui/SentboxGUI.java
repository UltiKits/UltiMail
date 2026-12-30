package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.entity.Player;

/** Read-only view of sent mail. */
public final class SentboxGUI extends MailboxGUI {
    public SentboxGUI(UiService ui, Scheduler scheduler, Messages messages,
                      Player player, MailService mailService) {
        super(ui, scheduler, messages, player, mailService, true);
    }

    @Override
    Text status(MailData mail) {
        return Text.of(messages.key(mail.isRead() ? "mail.sent.status.read" : "mail.sent.status.unread"));
    }
}
