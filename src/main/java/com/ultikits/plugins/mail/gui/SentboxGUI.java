package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.entity.MailData;
import com.ultikits.plugins.mail.service.MailService;
import com.ultikits.ultitools.abstracts.gui.declarative.core.BuildContext;
import com.ultikits.ultitools.abstracts.gui.declarative.core.Widget;
import com.ultikits.ultitools.abstracts.gui.declarative.engine.DeclarativeGui;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.Container;
import com.ultikits.ultitools.abstracts.gui.declarative.widgets.ItemDisplay;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.UiService;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Paginated screen for mails the viewer has sent.
 * <p>
 * Sent mails are read-only here: clicking one prints the mail's receiver and content to chat, as
 * in 6.x. As of 7.x this is a {@link DeclarativeGui} with the same accepted default-click
 * behaviour as the inbox.
 *
 * @author wisdomme
 * @version 2.0.0
 */
public class SentboxGUI extends DeclarativeGui {

    private static final int SLOTS_PER_PAGE = 45;
    private static final Component DIVIDER = Component.text("---", NamedTextColor.GRAY);

    private final MailService mailService;
    private final Messages messages;
    private int page;

    public SentboxGUI(UiService ui, Scheduler scheduler, Messages messages,
                      Player player, MailService mailService) {
        super(ui, scheduler, player, "sentbox",
                Text.of(messages.key("mail.gui.sent.title"), Arg.string("player", player.getName())), 6);
        this.mailService = mailService;
        this.messages = messages;
    }

    @Override
    public Widget build(BuildContext context) {
        List<MailData> mails = mailService.getSentMails(viewer().getUniqueId());
        int pages = Math.max(1, (int) Math.ceil((double) mails.size() / SLOTS_PER_PAGE));
        page = Math.clamp(page, 0, pages - 1);
        int start = page * SLOTS_PER_PAGE;
        int end = Math.min(start + SLOTS_PER_PAGE, mails.size());

        var root = Container.builder();
        if (mails.isEmpty()) {
            root.child(ItemDisplay.builder(ItemSpec.builder(Material.PAPER)
                    .name(Text.of(messages.key("mail.gui.empty"))).build()).slot(22).build());
        }
        for (int index = start; index < end; index++) {
            MailData mail = mails.get(index);
            root.child(ItemDisplay.builder(mailIcon(mail)).slot(index - start)
                    .onClick(click -> showMail(mail)).build());
        }
        addNavigation(root, pages);
        return root.build();
    }

    /** Creates the icon for one sent mail (map when read, paper when unread). */
    ItemSpec mailIcon(MailData mail) {
        Material material = mail.isRead() ? Material.MAP : Material.PAPER;
        Text status = Text.of(messages.key(
                mail.isRead() ? "mail.sent.status.read" : "mail.sent.status.unread"));
        List<Text> lore = new ArrayList<>();
        lore.add(Text.of(messages.key("mail.lore.to"), Arg.string("receiver", mail.getReceiverName())));
        lore.add(Text.of(messages.key("mail.lore.time"),
                Arg.string("time", MailboxGUI.formatTime(mail.getSentTime()))));
        lore.add(Text.plain(""));
        lore.add(Text.of(messages.key("mail.lore.content")));
        lore.add(Text.of(messages.key("mail.lore.preview"),
                Arg.string("preview", MailboxGUI.preview(mail.getContent()))));
        if (mail.hasItems()) {
            lore.add(Text.plain(""));
            if (mail.isClaimed()) {
                lore.add(Text.of(messages.key("mail.sent.status.claimed")));
            } else {
                lore.add(Text.of(messages.key("mail.sent.status.has_items")));
            }
        }
        return ItemSpec.builder(material)
                .name(Text.of(messages.key("mail.gui.mail.name"),
                        Arg.text("status", status), Arg.string("subject", mail.getSubject())))
                .lore(lore)
                .build();
    }

    /** Prints the mail's receiver and content to chat, as the 6.x click handler did. */
    void showMail(MailData mail) {
        Player player = viewer();
        player.sendMessage(DIVIDER);
        messages.send(player, messages.key("mail.lore.to"),
                Arg.string("receiver", mail.getReceiverName()));
        player.sendMessage(Component.text(String.valueOf(mail.getContent()), NamedTextColor.WHITE));
        player.sendMessage(DIVIDER);
    }

    private void addNavigation(Container.Builder root, int pages) {
        var glass = ItemSpec.builder(Material.BLACK_STAINED_GLASS_PANE).name(Text.plain(" ")).build();
        for (int slot = SLOTS_PER_PAGE; slot < 54; slot++) {
            if (slot != 45 && slot != 49 && slot != 53) {
                root.child(ItemDisplay.builder(glass).slot(slot).build());
            }
        }
        if (page > 0) {
            root.child(ItemDisplay.builder(ItemSpec.builder(Material.ARROW)
                    .name(Text.of(messages.key("mail.gui.previous_page"))).build()).slot(45)
                    .onClick(click -> setState(() -> page--)).build());
        }
        root.child(ItemDisplay.builder(ItemSpec.builder(Material.BARRIER)
                .name(Text.of(messages.key("mail.gui.close"))).build()).slot(49)
                .onClick(click -> click.session().close()).build());
        if (page < pages - 1) {
            root.child(ItemDisplay.builder(ItemSpec.builder(Material.ARROW)
                    .name(Text.of(messages.key("mail.gui.next_page"))).build()).slot(53)
                    .onClick(click -> setState(() -> page++)).build());
        }
    }
}
