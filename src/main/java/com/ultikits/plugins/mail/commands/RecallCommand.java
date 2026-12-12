package com.ultikits.plugins.mail.commands;

import com.ultikits.plugins.mail.config.BuiltInTexts;
import com.ultikits.plugins.mail.config.MailConfig;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.plugins.mail.util.Placeholders;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.command.*;
import com.ultikits.ultitools.abstracts.command.BaseCommandExecutor;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Command to recall players back to the server.
 * Sends in-game mail and/or real email to all registered players.
 *
 * <p>Usage: /mail recall [message...] or /callback [message...]
 *
 * @author wisdomme
 * @version 2.0.0
 */
@CmdExecutor(
    alias = {"callback"},
    permission = "ultimail.recall",
    description = "mail.command.recall.description"
)
public class RecallCommand extends BaseCommandExecutor {

    @Autowired
    private UltiToolsPlugin plugin;

    @Autowired
    private MailConfig config;

    @Autowired
    private MailService mailService;

    @Autowired
    private Messages messages;

    @Autowired
    private com.ultikits.ultitools.text.LocaleResolver localeResolver;

    @Autowired
    private Scheduler scheduler;

    /**
     * Send recall notifications with custom message.
     * <p>
     * The message is the rest of the command line: {@code <message...>} is the framework's varargs form, so
     * {@code /callback Come back, we miss you} sends the whole sentence, its words joined by single spaces. A plain
     * {@code <message>} took one word only and refused a sentence (UltiTools 6.3.0 Phase 19, D19-135).
     *
     * <p>
     * This one mapping also serves the bare {@code /callback}: 7.1.0 refuses a second mapping on the
     * empty path beside a greedy tail, because an omitted greedy tail is executable at that very
     * path (ULTI-4011). The behaviour players see is unchanged — bare sends the configured recall
     * text, words send them as the custom message.
     *
     * @param sender Command sender
     * @param messageWords the custom message's words; {@code null} or empty sends the configured recall text
     */
    @CmdMapping(format = "<message...>", permission = "ultimail.recall")
    public void sendRecallWithMessage(
            @CmdSender CommandSender sender,
            @CmdParam("message") String[] messageWords) {
        String message = messageWords == null || messageWords.length == 0 ? null : String.join(" ", messageWords);

        if (!sender.isOp() && !sender.hasPermission("ultimail.recall.admin")) {
            messages.send(sender, messages.key("mail.recall.no_permission"));
            return;
        }

        messages.send(sender, messages.key("mail.recall.sending"));

        String senderName = sender.getName();
        PlayerSnapshot snapshot = PlayerSnapshot.capture();
        scheduler.async().run(() -> {
            int[] results = sendRecallNotifications(senderName, message, snapshot);
            int totalPlayers = results[0];
            int gameMails = results[1];
            int emails = results[2];
            int failed = results[3];

            // Send result back on the global context (the sender may be the console)
            scheduler.global().run(() -> {
                messages.send(sender, messages.key("mail.recall.done"));
                messages.send(sender, messages.key("mail.recall.players_found"),
                        Arg.number("count", totalPlayers));
                messages.send(sender, messages.key("mail.recall.game_mails"),
                        Arg.number("count", gameMails));
                if (config.isEmailEnabled()) {
                    messages.send(sender, messages.key("mail.recall.emails"),
                            Arg.number("count", emails));
                }
                if (failed > 0) {
                    messages.send(sender, messages.key("mail.recall.failed"),
                            Arg.number("count", failed));
                }
            });
        });
    }

    // Copy Bukkit data on the server thread before the asynchronous storage and email work.
    record PlayerSnapshot(Map<String, String> names, Set<String> online) {
        static PlayerSnapshot capture() {
            Map<String, String> names = new LinkedHashMap<>();
            for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
                String name = player.getName();
                if (name != null) {
                    names.put(player.getUniqueId().toString(), name);
                }
            }
            Set<String> online = new HashSet<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                online.add(player.getUniqueId().toString());
            }
            return new PlayerSnapshot(names, online);
        }
    }

    /**
     * Send recall notifications to all players.
     *
     * @param senderName Name of the sender
     * @param customMessage Optional custom message
     * @return Array of [total, gameMails, emails, failed]
     */
    int[] sendRecallNotifications(String senderName, String customMessage, PlayerSnapshot snapshot) {
        AtomicInteger total = new AtomicInteger(0);
        AtomicInteger gameMails = new AtomicInteger(0);
        AtomicInteger emails = new AtomicInteger(0);
        AtomicInteger failed = new AtomicInteger(0);

        // Get all registered players from mail data (unique receivers)
        Set<String> processedPlayers = new HashSet<>();

        // Try to get players from login plugin if available
        List<PlayerInfo> allPlayers = getAllRegisteredPlayers(snapshot);

        for (PlayerInfo playerInfo : allPlayers) {
            if (processedPlayers.contains(playerInfo.uuid)) {
                continue;
            }
            processedPlayers.add(playerInfo.uuid);
            total.incrementAndGet();

            // Skip currently online players
            if (snapshot.online().contains(playerInfo.uuid)) {
                continue;
            }

            // Send in-game mail
            try {
                sendGameMail(playerInfo.uuid, playerInfo.name, senderName, customMessage);
                gameMails.incrementAndGet();
            } catch (Exception e) {
                failed.incrementAndGet();
            }

            // Send real email if enabled and player has email
            if (config.isEmailEnabled() && playerInfo.email != null && !playerInfo.email.isEmpty()) {
                try {
                    sendRealEmail(playerInfo.email, playerInfo.name, senderName, customMessage);
                    emails.incrementAndGet();
                } catch (Exception e) {
                    // Email failed, but game mail may have succeeded
                    plugin.getLogger().warn(emailFailureLine(playerInfo.email, e.getMessage()));
                }
            }
        }

        return new int[]{total.get(), gameMails.get(), emails.get(), failed.get()};
    }

    /**
     * Send in-game mail to a player. Text settings that are still built-in text follow the message
     * catalogue; operator-edited values are used as written, their {@code {SERVER}}/{@code {SENDER}}
     * placeholders filled (maintainer rule of 2026-12-04). The subject ALWAYS comes from the
     * recall.subject text — a custom message replaces the CONTENT only, as 6.x
     * ({@code origin/master} {@code sendGameMail}) did; PR #75 UAT batch 2 caught this build
     * substituting the subject too.
     */
    private void sendGameMail(String receiverUuid, String receiverName, String senderName, String customMessage) {
        // Paper 26.3 build 258 exposes no last-known locale for offline players (javap: no
        // OfflinePlayer#getLocale), so viewer-less recall text renders in the server's configured
        // language (forced mode) or the fallback language (auto mode) — 6.x rendered it in the
        // language mail.yml had been materialised into at start.
        String serverName = serverNameText();
        String subject = text("recall.subject", serverName, receiverName, senderName,
            Arg.string("server", serverName));
        String content = customMessage != null
            ? fill(customMessage, serverName, senderName, receiverName)
            : text("recall.content", serverName, receiverName, senderName,
                Arg.string("server", serverName), Arg.string("sender", senderName));

        MailData mail = new MailData();
        mail.setSenderUuid("SYSTEM");
        mail.setSenderName(serverName);
        mail.setReceiverUuid(receiverUuid);
        mail.setReceiverName(receiverName);
        mail.setSubject(subject);
        mail.setContent(content);
        mail.setSentTime(System.currentTimeMillis());

        DataOperator<MailData> dataOperator = plugin.getDataOperator(MailData.class);
        dataOperator.insert(mail);
    }

    /**
     * Resolve one text setting: built-in text renders through the message catalogue in the
     * viewer-less recall language ({@link #viewerlessLocale()}); an operator value is returned with
     * its {@code {NAME}} placeholders filled from the pairs that follow.
     */
    private String text(String configPath, String serverName, String playerName,
                        String senderName, Arg... builtInArgs) {
        String operatorValue = configuredValue(configPath);
        if (BuiltInTexts.isBuiltIn(configPath, operatorValue)) {
            String key = BuiltInTexts.catalogueKey(configPath);
            var component = messages.render(messages.key(key), viewerlessLocale(), builtInArgs);
            return PlainTextComponentSerializer.plainText().serialize(component);
        }
        return fill(operatorValue, String.valueOf(serverName), senderName, playerName);
    }

    /**
     * The language recall text takes when it has no viewer to ask: the forced language when the
     * operator configured one, the fallback language in auto mode. This is the closest standing
     * equivalent of 6.x, whose recall text was the mail.yml value materialised into the server
     * language at start.
     */
    private Locale viewerlessLocale() {
        return localeResolver.forced().orElseGet(localeResolver::fallback);
    }

    /**
     * The server name as it stands on every recall text: built-in server name renders through the
     * message catalogue; an operator's value is used AS WRITTEN -- 6.x inserted getServerName()
     * verbatim, so a name containing {SENDER} must not be filled twice (UltiKits/UltiMail#37).
     */
    private String serverNameText() {
        String operatorValue = config.getServerName();
        if (!BuiltInTexts.isBuiltIn("recall.server-name", operatorValue)) {
            return operatorValue;
        }
        return PlainTextComponentSerializer.plainText().serialize(messages.render(
                messages.key(BuiltInTexts.catalogueKey("recall.server-name")), viewerlessLocale()));
    }

    /** Fills {@code {NAME}} placeholders of an operator-written value, as 6.x did. */
    private static String fill(String value, String serverName, String senderName, String playerName) {
        return Placeholders.fill(value,
            "{SERVER}", String.valueOf(serverName),
            "{SENDER}", String.valueOf(senderName),
            "{PLAYER}", String.valueOf(playerName));
    }

    private String configuredValue(String configPath) {
        return switch (configPath) {
            case "recall.server-name" -> config.getServerName();
            case "recall.subject" -> config.getRecallSubject();
            case "recall.content" -> config.getRecallContent();
            case "email.recall-subject" -> config.getRecallEmailSubject();
            case "email.recall-content" -> config.getRecallEmailContent();
            default -> throw new IllegalArgumentException("No such text setting: " + configPath);
        };
    }

    /**
     * Send real email to a player using reflection to avoid hard dependency on javax.mail.
     * This allows the plugin to work even without the mail library.
     */
    private void sendRealEmail(String emailAddress, String playerName, String senderName, String customMessage) throws Exception {
        if (!config.isEmailEnabled()) {
            return;
        }

        // Emails have no client to render for: built-in text follows the server's configured
        // language (viewerlessLocale), the 6.x parity for recall text.
        String serverName = serverNameText();
        String subject = text("email.recall-subject", serverName, playerName, senderName,
            Arg.string("server", serverName));
        String content = customMessage != null
            ? fill(customMessage, serverName, senderName, playerName)
            : text("email.recall-content", serverName, playerName, senderName,
                Arg.string("server", serverName),
                Arg.string("player", playerName),
                Arg.string("sender", senderName));

        // Use reflection to load javax.mail classes to avoid ClassNotFoundException
        // when the library is not present
        try {
            // Setup mail properties
            Properties props = new Properties();
            props.put("mail.smtp.host", config.getSmtpHost());
            props.put("mail.smtp.port", String.valueOf(config.getSmtpPort()));
            props.put("mail.smtp.auth", "true");

            if (config.isSmtpSsl()) {
                props.put("mail.smtp.ssl.enable", "true");
                props.put("mail.smtp.socketFactory.class", "javax.net.ssl.SSLSocketFactory");
            } else if (config.isSmtpStartTls()) {
                props.put("mail.smtp.starttls.enable", "true");
            }

            // Load classes via reflection
            Class<?> sessionClass = Class.forName("javax.mail.Session");
            Class<?> authenticatorClass = Class.forName("javax.mail.Authenticator");
            Class<?> passwordAuthClass = Class.forName("javax.mail.PasswordAuthentication");
            Class<?> mimeMessageClass = Class.forName("javax.mail.internet.MimeMessage");
            Class<?> internetAddressClass = Class.forName("javax.mail.internet.InternetAddress");
            Class<?> messageClass = Class.forName("javax.mail.Message");
            Class<?> recipientTypeClass = Class.forName("javax.mail.Message$RecipientType");
            Class<?> transportClass = Class.forName("javax.mail.Transport");

            // Create authenticator via dynamic proxy or anonymous class workaround
            final String username = config.getSmtpUsername();
            final String password = config.getSmtpPassword();

            // Note: PasswordAuthentication object created for potential future use with authenticator
            // Currently using direct SMTP credentials in session properties
            passwordAuthClass.getConstructor(String.class, String.class)
                .newInstance(username, password);

            // Create session with null authenticator first, then set auth manually
            Object session = sessionClass.getMethod("getInstance", Properties.class)
                .invoke(null, props);

            // Create message
            Object message = mimeMessageClass.getConstructor(sessionClass).newInstance(session);

            // Set from address
            Object fromAddress = internetAddressClass.getConstructor(String.class, String.class)
                .newInstance(config.getSmtpFromEmail(), serverName);
            mimeMessageClass.getMethod("setFrom", Class.forName("javax.mail.Address"))
                .invoke(message, fromAddress);

            // Set recipient
            Object toField = recipientTypeClass.getField("TO").get(null);
            Object[] toAddresses = (Object[]) internetAddressClass.getMethod("parse", String.class)
                .invoke(null, emailAddress);
            mimeMessageClass.getMethod("setRecipients", recipientTypeClass, Class.forName("[Ljavax.mail.Address;"))
                .invoke(message, toField, toAddresses);

            // Set subject and content
            mimeMessageClass.getMethod("setSubject", String.class).invoke(message, subject);
            mimeMessageClass.getMethod("setText", String.class).invoke(message, content);

            // Send with auth
            transportClass.getMethod("send", messageClass, String.class, String.class)
                .invoke(null, message, username, password);

        } catch (ClassNotFoundException e) {
            throw new Exception("javax.mail library not found. Please add mail library to enable email functionality.");
        }
    }

    /**
     * The console line for a recall email that could not be sent.
     *
     * @param email the address the email was sent to
     * @param error the failure's message
     * @return the filled {@code mail.log.recall_email_failed} line
     */
    String emailFailureLine(String email, String error) {
        return PlainTextComponentSerializer.plainText().serialize(messages.render(
                messages.key("mail.log.recall_email_failed"), Audience.empty(),
                Arg.string("email", String.valueOf(email)),
                Arg.string("error", String.valueOf(error))));
    }

    /**
     * Get all registered players.
     * Tries to get from login plugin, falls back to mail data.
     */
    List<PlayerInfo> getAllRegisteredPlayers(PlayerSnapshot snapshot) {
        List<PlayerInfo> players = new ArrayList<>();

        // Try to get from UltiLogin plugin via reflection (avoid hard dependency)
        try {
            Class<?> loginClass = Class.forName("com.ultikits.plugins.login.UltiLogin");
            Object loginInstance = loginClass.getMethod("getInstance").invoke(null);

            // Get DataOperator for AccountData
            Class<?> accountDataClass = Class.forName("com.ultikits.plugins.login.entity.AccountData");
            Object dataOperator = loginClass.getMethod("getDataOperator", Class.class)
                .invoke(loginInstance, accountDataClass);

            // Get all accounts
            @SuppressWarnings("unchecked")
            List<Object> accounts = (List<Object>) dataOperator.getClass()
                .getMethod("getAll")
                .invoke(dataOperator);

            for (Object account : accounts) {
                String uuid = (String) account.getClass().getMethod("getPlayerUuid").invoke(account);
                String name = (String) account.getClass().getMethod("getPlayerName").invoke(account);
                String email = null;
                try {
                    email = (String) account.getClass().getMethod("getEmail").invoke(account);
                } catch (Exception e) {
                    // Email field may not exist
                }

                if (uuid != null) {
                    players.add(new PlayerInfo(uuid, name, email));
                }
            }
        } catch (Exception e) {
            // UltiLogin not available, fall back to mail data
            plugin.getLogger().info(PlainTextComponentSerializer.plainText().serialize(
                    messages.render(messages.key("mail.log.recall_no_ultilogin"), Audience.empty())));
        }

        // Also check mail data for any receivers
        if (players.isEmpty()) {
            DataOperator<MailData> mailOperator = plugin.getDataOperator(MailData.class);
            List<MailData> allMails = mailOperator.getAll();
            Set<String> seen = new HashSet<>();

            for (MailData mail : allMails) {
                String uuid = mail.getReceiverUuid();
                if (uuid == null || "SYSTEM".equals(uuid)) {
                    continue;
                }
                PlayerInfo receiver = new PlayerInfo(uuid, mail.getReceiverName(), null);
                if (seen.add(receiver.uuid)) {
                    players.add(receiver);
                }
            }
        }

        Set<String> known = new HashSet<>();
        for (PlayerInfo player : players) {
            known.add(player.uuid);
        }
        snapshot.names().forEach((uuid, name) -> {
            if (!known.contains(uuid)) {
                players.add(new PlayerInfo(uuid, name, null));
            }
        });

        return players;
    }

    /**
     * Simple data class for player info.
     */
    private static class PlayerInfo {
        final String uuid;
        final String name;
        final String email;

        PlayerInfo(String uuid, String name, String email) {
            // Bukkit snapshots use the lowercase spelling returned by UUID.toString().
            this.uuid = uuid.toLowerCase(Locale.ROOT);
            this.name = name;
            this.email = email;
        }
    }

    @Override
    protected void handleHelp(CommandSender sender) {
        showRecallHelp(sender, "/callback");
    }

    void showRecallHelp(CommandSender sender, String command) {
        Arg route = Arg.string("command", command);
        messages.send(sender, messages.key("mail.help.recall.header"));
        messages.send(sender, messages.key("mail.help.recall.default"), route);
        messages.send(sender, messages.key("mail.help.recall.custom"), route);
    }
}
