package com.ultikits.plugins.mail.listener;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.ui.layout.ItemNames;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/** The first lookup in a language starts its download, so it has to come before the first letter. */
@UltiToolsTest(UltiMail.class)
class ItemNameListenerTest {
    @Test
    void asksOnJoinAndAfterALanguageChange(ServerMock server) {
        var asked = new ArrayList<Locale>();
        try (var names = mockStatic(ItemNames.class)) {
            names.when(() -> ItemNames.of(any(), any(Player.class))).thenAnswer(call -> {
                asked.add(call.<Player>getArgument(1).locale());
                return Component.empty();
            });
            var player = server.addPlayer("names");
            assertThat(asked).hasSize(1);
            asked.clear();

            // Announces the change first and applies it afterwards, as the server does.
            player.setLocale(Locale.SIMPLIFIED_CHINESE);
            assertThat(asked).isEmpty();
            new TestTime(server).advanceTicks(2);
            assertThat(asked).isEqualTo(List.of(Locale.SIMPLIFIED_CHINESE));
        }
    }
}
