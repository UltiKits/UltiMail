package com.ultikits.plugins.mail.config;

import com.ultikits.ultitools.abstracts.AbstractConfigEntity;
import com.ultikits.ultitools.annotations.ConfigEntity;
import com.ultikits.ultitools.annotations.ConfigEntry;
import com.ultikits.ultitools.annotations.config.NotEmpty;
import com.ultikits.ultitools.annotations.config.Range;

import lombok.Getter;
import lombok.Setter;

/**
 * Configuration for UltiMail.
 *
 * @author wisdomme
 * @version 1.0.0
 */
@Getter
@Setter
@ConfigEntity(MailConfig.CONFIG_FILE)
public class MailConfig extends AbstractConfigEntity {

    /**
     * This entity's file, relative to the module's folder. The one place the path is written: the
     * annotation above, the constructor and the removed-key check in {@code UltiMail} all read it
     * from here, so they cannot drift apart (UltiKits/UltiMail#23).
     */
    public static final String CONFIG_FILE = "config/mail.yml";

    @ConfigEntry(path = "max-items", comment = "{mail.config.max_items}")
    @Range(min = 1, max = 54)
    private int maxItems = 27;

    @ConfigEntry(path = "notify-on-join", comment = "{mail.config.notify_on_join}")
    private boolean notifyOnJoin = true;

    @ConfigEntry(path = "notify-delay", comment = "{mail.config.notify_delay}")
    @Range(min = 0, max = 60)
    private int notifyDelay = 3;

    @ConfigEntry(path = "max-subject-length", comment = "{mail.config.max_subject_length}")
    @Range(min = 10, max = 200)
    private int maxSubjectLength = 50;

    @ConfigEntry(path = "max-content-length", comment = "{mail.config.max_content_length}")
    @Range(min = 50, max = 5000)
    private int maxContentLength = 500;

    @ConfigEntry(path = "send-cooldown", comment = "{mail.config.send_cooldown}")
    @Range(min = 0, max = 300)
    private int sendCooldown = 10;

    @ConfigEntry(path = "expiry.retention-days", comment = "{mail.config.expiry_retention_days}")
    @Range(min = 0, max = 365)
    private volatile int expiryRetentionDays = 0;

    // Each text setting's Java default is the one it shipped with in every earlier version, which the
    // framework writes for a missing key. A value still equal to built-in text follows the message
    // catalogue through BuiltInTexts and is never written back; any other value is the operator's
    // and is used as written (maintainer rule of 2026-12-04, superseding the 6.x write-back decision
    // of 2026-09-25, UltiKits/UltiMail#21, UltiKits/UltiMail#22).
    @ConfigEntry(path = "messages.mail-received", comment = "{mail.config.messages_mail_received}")
    @NotEmpty
    private String mailReceivedMessage = BuiltInTexts.SHIPPED_MAIL_RECEIVED;

    // ========== 召回玩家功能配置 / recall feature ==========

    @ConfigEntry(path = "recall.server-name", comment = "{mail.config.recall_server_name}")
    @NotEmpty
    private String serverName = BuiltInTexts.SHIPPED_SERVER_NAME;

    @ConfigEntry(path = "recall.subject", comment = "{mail.config.recall_subject}")
    @NotEmpty
    private String recallSubject = BuiltInTexts.SHIPPED_RECALL_SUBJECT;

    @ConfigEntry(path = "recall.content", comment = "{mail.config.recall_content}")
    @NotEmpty
    private String recallContent = BuiltInTexts.SHIPPED_RECALL_CONTENT;

    // Preserve the public Lombok accessors for existing callers. These values are
    // no longer bound to the configuration file or used for delivery.
    @Deprecated
    private boolean emailEnabled = false;
    @Deprecated
    private String smtpHost = "smtp.example.com";
    @Deprecated
    private int smtpPort = 587;
    @Deprecated
    private String smtpUsername = "";
    @Deprecated
    private String smtpPassword = "";
    @Deprecated
    private String smtpFromEmail = "noreply@example.com";
    @Deprecated
    private boolean smtpSsl = false;
    @Deprecated
    private boolean smtpStartTls = true;
    @Deprecated
    private String recallEmailSubject = BuiltInTexts.SHIPPED_RECALL_EMAIL_SUBJECT;
    @Deprecated
    private String recallEmailContent = BuiltInTexts.SHIPPED_RECALL_EMAIL_CONTENT;

    public MailConfig() {
        super(CONFIG_FILE);
    }
}
