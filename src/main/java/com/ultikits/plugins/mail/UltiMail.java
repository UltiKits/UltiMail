package com.ultikits.plugins.mail;

import com.ultikits.plugins.mail.config.RemovedConfigKeys;
import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.gui.ComposePage;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.UltiToolsModule;
import com.ultikits.ultitools.text.Messages;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.File;

/**
 * UltiMail - In-game mail system for Minecraft servers.
 * <p>
 * Features:
 * - Send mail to online/offline players
 * - Attach items to mail
 * - Mail notifications on join
 * - Mail history
 * </p>
 *
 * @author wisdomme
 * @version 3.0.0
 */
@UltiToolsModule(scanBasePackages = {"com.ultikits.plugins.mail"})
public class UltiMail extends UltiToolsPlugin {

    @Autowired
    private Messages messages;

    @Autowired
    private MailService mailService;

    @Override
    public boolean registerSelf() {
        String minecraft = runningMinecraftVersion();
        String framework = runningFrameworkVersion();
        StartupCompatibility.Decision decision = StartupCompatibility.evaluate(minecraft, framework);
        if (decision == StartupCompatibility.Decision.REFUSE) {
            getLogger().error(logText("mail.startup.framework_required",
                    "server", minecraft, "framework", framework));
            return false;
        }
        if (decision == StartupCompatibility.Decision.UNKNOWN) {
            getLogger().warn(logText("mail.startup.version_unknown",
                    "server", minecraft, "framework", framework));
        }
        getLogger().info(logText("mail.log.enabled"));
        // Deleting a key from MailConfig does nothing to the operator's existing file, so tell them
        // about any key this version no longer reads (UltiKits/UltiMail#23).
        warnAboutRemovedConfigKeys();
        return true;
    }

    // Package-private seams let lifecycle tests supply versions without booting the core plugin.
    String runningMinecraftVersion() {
        return Bukkit.getBukkitVersion();
    }

    String runningFrameworkVersion() {
        Plugin core = Bukkit.getPluginManager().getPlugin("UltiTools");
        return core == null ? null : core.getDescription().getVersion();
    }

    /**
     * Runs after the framework has re-read {@code mail.yml}, on every reload of this module -- a bare
     * {@code /ul reload} as well as {@code /ul reload UltiMail}. Repeats the removed-key warning, so
     * an operator who edits a key this version no longer reads and reloads is told it has no effect
     * (UltiKits/UltiMail#23). {@code reloadSelf()} itself is {@code final} and not overridden.
     * <p>
     * 7.x no longer rewrites text settings into the config file: built-in text follows the message
     * catalogue at display time (maintainer rule of 2026-12-04), so there is nothing to save here.
     */
    @Override
    protected void onReload() {
        warnAboutRemovedConfigKeys();
    }

    private void warnAboutRemovedConfigKeys() {
        // Advisory only: nothing it throws may cost the module its enable or its reload.
        try {
            RemovedConfigKeys.warnAboutLeftovers(operatorConfigFile(), getLogger()::warn, messages);
        } catch (RuntimeException e) {
            getLogger().warn(logText("mail.log.removed_key_check_failed",
                    "file", com.ultikits.plugins.mail.config.MailConfig.CONFIG_FILE));
        }
    }

    /**
     * The path of this module's configuration file, relative to its folder -- read from
     * {@link com.ultikits.plugins.mail.config.MailConfig#CONFIG_FILE}, the same constant that entity
     * binds, never a copy of it. Package-private so a test can require the two to be equal.
     *
     * @return {@code config/mail.yml}
     */
    String operatorConfigPath() {
        return com.ultikits.plugins.mail.config.MailConfig.CONFIG_FILE;
    }

    /**
     * The operator's own copy of this module's configuration file.
     * <p>
     * A seam, package-private on purpose. {@code UltiToolsPlugin#getConfigFile} is {@code protected}
     * and {@code final}, so a test in this package can neither call it nor stub it, and a mocked
     * plugin returns {@code null} from it -- which means that without this method the removed-key
     * check's wiring could not be asserted at all, only its predicate.
     *
     * @return the file {@code config/mail.yml} resolves to for this installation
     */
    File operatorConfigFile() {
        return getConfigFile(operatorConfigPath());
    }

    /**
     * Ends the sends that still wait for the mail's text, which returns their attachments; settles attached
     * commands that are recorded as executed but have not run (UltiKits/UltiMail#131); ends the sends that
     * still wait for their receiver's name to be looked up (UltiKits/UltiMail#136); and ends the broadcasts that
     * still store mails, whose attachment is in a mail already (UltiKits/UltiMail#143).
     * A page that writes a mail has returned its items when its session ended, unless it was between two sessions.
     * <p>
     * Open attachment selectors need no sweep: on 7.x the framework ends this module's UI
     * sessions BEFORE {@code onUnregister()} runs, and the attachment selector's container commits
     * its contents to the module (returning them to their owner through the GUI's own settlement).
     */
    @Override
    protected void onUnregister() {
        ComposePage.settleAll();
        if (mailService != null) {
            mailService.cancelOpenSends();
            mailService.cancelWaitingCommands();
            mailService.cancelReceiverLookups();
            mailService.stopBroadcasts();
        }
    }

    /** Renders a console-log line from the catalogue in the fallback language. */
    private String logText(String key, String... namesAndValues) {
        com.ultikits.ultitools.text.Arg[] args =
                new com.ultikits.ultitools.text.Arg[namesAndValues.length / 2];
        for (int i = 0; i + 1 < namesAndValues.length; i += 2) {
            // Unknown versions arrive as null; the console line names them "null", like 6.x did.
            args[i / 2] = com.ultikits.ultitools.text.Arg.string(namesAndValues[i],
                    String.valueOf(namesAndValues[i + 1]));
        }
        return PlainTextComponentSerializer.plainText()
                .serialize(messages.render(messages.key(key), Audience.empty(), args));
    }
}
