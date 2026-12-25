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

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.*;

/**
 * Command to recall players back to the server.
 * Sends in-game mail to offline players.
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
     * This one mapping also serves the bare {@code /callback}: 7.8.0 refuses a second mapping on the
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
            int failed = results[2];

            // Send result back on the global context (the sender may be the console)
            scheduler.global().run(() -> {
                messages.send(sender, messages.key("mail.recall.done"));
                messages.send(sender, messages.key("mail.recall.players_found"),
                        Arg.number("count", totalPlayers));
                messages.send(sender, messages.key("mail.recall.game_mails"),
                        Arg.number("count", gameMails));
                if (failed > 0) {
                    messages.send(sender, messages.key("mail.recall.failed"),
                            Arg.number("count", failed));
                }
            });
        });
    }

    // Copy Bukkit data on the server thread before the asynchronous storage work.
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

    /** Returns the number of known players, in-game deliveries and failed inserts. */
    int[] sendRecallNotifications(String senderName, String customMessage, PlayerSnapshot snapshot) {
        Map<String, String> players = knownPlayers(snapshot);
        int delivered = 0;
        int failed = 0;
        for (var player : players.entrySet()) {
            if (snapshot.online().contains(player.getKey())) {
                continue;
            }
            try {
                sendGameMail(player.getKey(), player.getValue(), senderName, customMessage);
                delivered++;
            } catch (Exception e) {
                failed++;
            }
        }
        return new int[]{players.size(), delivered, failed};
    }

    // Include past mail recipients even if Bukkit no longer has their profile.
    Map<String, String> knownPlayers(PlayerSnapshot snapshot) {
        Map<String, String> players = new LinkedHashMap<>();
        for (MailData mail : plugin.getDataOperator(MailData.class).getAll()) {
            String uuid = mail.getReceiverUuid();
            if (uuid != null && !"SYSTEM".equals(uuid)) {
                players.putIfAbsent(uuid.toLowerCase(Locale.ROOT), mail.getReceiverName());
            }
        }
        snapshot.names().forEach(players::putIfAbsent);
        return players;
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
        // No sender UUID: no player sent it, so the row goes as soon as the receiver deletes it (UltiMail#137).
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
            default -> throw new IllegalArgumentException("No such text setting: " + configPath);
        };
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
