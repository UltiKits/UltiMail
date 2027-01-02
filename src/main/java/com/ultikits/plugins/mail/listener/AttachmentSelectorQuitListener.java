package com.ultikits.plugins.mail.listener;

import com.ultikits.plugins.mail.gui.AttachmentSelectorPage;
import com.ultikits.plugins.mail.gui.ComposePage;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import com.ultikits.ultitools.annotations.EventListener;

/**
 * Settles every pending attachment selector and the page that writes a mail when its viewer quits, WITHIN the quit event (75 review
 * P1-2; replaces the role 6.x's {@code AttachmentGUIListener#onPlayerQuit} played).
 * <p>
 * <b>Why the return cannot wait for the GUI close callback.</b> On 7.8.0 the framework completes
 * a quitting viewer's declarative-GUI result in a later tick — the viewer's entity context is
 * gone, so the close work runs on the global pump — while Paper 26.3 runs
 * {@code closeContainer -> PlayerQuitEvent -> CraftPlayer.disconnect -> save(player)} inside one
 * synchronous call. A return made from {@code onGuiClose} therefore reaches an already-saved,
 * removed player and the items are lost; a return made here is still covered by that save.
 * <p>
 * Runs at {@link EventPriority#MONITOR} like 6.x did: by the time it settles, every earlier
 * listener has had its chance to look at the page, and the settlement is still inside the event.
 */
@EventListener
public class AttachmentSelectorQuitListener implements Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        try {
            AttachmentSelectorPage.settleOnQuit(event.getPlayer().getUniqueId());
        } finally {
            ComposePage.settleOnQuit(event.getPlayer().getUniqueId());
        }
    }
}
