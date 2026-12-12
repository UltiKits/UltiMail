package com.ultikits.plugins.mail.service;

import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.ultitools.exceptions.DataAccessException;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Scheduled;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.time.Clock;

/** Removes old, read mail only after all attached value has been settled. */
@Service
public class MailExpiryService {
    private final UltiToolsPlugin plugin;
    private final MailConfig config;
    private final Clock clock;

    @Autowired
    private Messages messages;

    @Autowired
    private MailService mailService;

    public MailExpiryService(UltiToolsPlugin plugin, MailConfig config, Clock clock) {
        this.plugin = plugin;
        this.config = config;
        this.clock = clock;
    }

    /**
     * Permanently removes read, settled mail from both boxes after the configured number of
     * 24-hour days since sent_time. Unread mail and pending items/commands are always retained.
     * The old mail-expire-days key is never consulted. Disabled passes do not access storage.
     * <p>
     * The literal async task keeps the full-table scan off the server thread, and the framework
     * cancels it on module unload. Passes cannot overlap in this instance. Reloaded retention
     * applies to the next pass; no config file is written here. A failed scan retries next pass;
     * a failed deletion is logged and does not prevent the remaining eligible rows being removed.
     */
    @Scheduled(delay = 1200, period = 1200, async = true)
    public void purgeExpiredMail() {
        purgeExpiredMailAt(clock.millis());
    }

    // Explicit time keeps boundary tests deterministic: the injected Clock is the module bean a
    // test replaces through BeanOverrides.
    synchronized void purgeExpiredMailAt(long now) {
        int days = config.getExpiryRetentionDays();
        if (days <= 0 || days > 365) {
            return;
        }
        long cutoff = now - days * 86400000L;
        try {
            DataOperator<MailData> operator = plugin.getDataOperator(MailData.class);
            for (MailData mail : operator.getAll()) {
                if (!eligible(mail, cutoff)) {
                    continue;
                }
                try {
                    if (mail.hasCommands()) {
                        expireCommandMail(operator, mail.getId(), cutoff);
                    } else {
                        operator.delById(mail.getId());
                    }
                } catch (RuntimeException e) {
                    // Not only DataAccessException: a store closing at unload throws
                    // IllegalStateException, and one row must not end the pass (UltiKits/UltiMail#69).
                    logWarn("mail.log.expiry_delete_failed",
                        Arg.string("mail", mail.getId()),
                        Arg.string("error", String.valueOf(e.getMessage())));
                }
            }
        } catch (DataAccessException e) {
            logWarn("mail.log.expiry_scan_failed", Arg.string("error", String.valueOf(e.getMessage())));
        }
    }

    private boolean eligible(MailData mail, long cutoff) {
        return mail != null && mail.isRead() && mail.getSentTime() > 0 && mail.getSentTime() <= cutoff
                && (!mail.hasItems() || mail.isClaimed())
                && (!mail.hasCommands() || mail.isCommandsExecuted());
    }

    private void expireCommandMail(DataOperator<MailData> operator, String id, long cutoff) {
        if (!mailService.reserveMail(id)) {
            return;
        }
        try {
            // The scan may have read a provisional marker just before rollback finished.
            if (eligible(operator.getById(id), cutoff)) {
                operator.delById(id);
            }
        } finally {
            mailService.releaseMail(id);
        }
    }

    private void logWarn(String key, Arg... args) {
        plugin.getLogger().warn(PlainTextComponentSerializer.plainText()
            .serialize(messages.render(messages.key(key), Audience.empty(), args)));
    }
}
