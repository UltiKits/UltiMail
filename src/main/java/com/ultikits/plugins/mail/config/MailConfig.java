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

    // ========== 真实邮件发送配置 / real-email feature ==========

    @ConfigEntry(path = "email.enabled", comment = "{mail.config.email_enabled}")
    private boolean emailEnabled = false;

    @ConfigEntry(path = "email.smtp-host", comment = "{mail.config.email_smtp_host}")
    @NotEmpty
    private String smtpHost = "smtp.example.com";

    @ConfigEntry(path = "email.smtp-port", comment = "{mail.config.email_smtp_port}")
    @Range(min = 1, max = 65535)
    private int smtpPort = 587;

    @ConfigEntry(path = "email.smtp-username", comment = "{mail.config.email_smtp_username}")
    private String smtpUsername = "";

    @ConfigEntry(path = "email.smtp-password", comment = "{mail.config.email_smtp_password}")
    private String smtpPassword = "";

    @ConfigEntry(path = "email.smtp-from-email", comment = "{mail.config.email_smtp_from_email}")
    @NotEmpty
    private String smtpFromEmail = "noreply@example.com";

    @ConfigEntry(path = "email.smtp-ssl", comment = "{mail.config.email_smtp_ssl}")
    private boolean smtpSsl = false;

    @ConfigEntry(path = "email.smtp-starttls", comment = "{mail.config.email_smtp_starttls}")
    private boolean smtpStartTls = true;

    @ConfigEntry(path = "email.recall-subject", comment = "{mail.config.email_recall_subject}")
    @NotEmpty
    private String recallEmailSubject = BuiltInTexts.SHIPPED_RECALL_EMAIL_SUBJECT;

    @ConfigEntry(path = "email.recall-content", comment = "{mail.config.email_recall_content}")
    @NotEmpty
    private String recallEmailContent = BuiltInTexts.SHIPPED_RECALL_EMAIL_CONTENT;

    public MailConfig() {
        super(CONFIG_FILE);
    }
}
