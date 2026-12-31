package com.ultikits.plugins.mail.gui;

import com.ultikits.plugins.mail.UltiMail;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.ui.layout.Node;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(UltiMail.class)
class AttachmentIconTest {
    @Test
    void everyItemHasVisibleArt() throws IOException {
        var art = new Harbor<>();
        var names = Set.copyOf(Arrays.asList(Files.readString(Path.of("src/main/resources/mail-icons.txt")).split("\\s+")));
        assertThat(names).contains("diamond", "bundle").doesNotContain("shield", "clock");
        int tested = 0;
        for (Material item : Material.values()) {
            if (item.isLegacy() || !item.isItem() || item.isAir()) continue;
            tested++;
            var node = art.attachmentIcon(item);
            if (names.contains(item.name().toLowerCase(Locale.ROOT))) {
                assertThat(node).as(item.name()).isEqualTo(Node.icon(UiIcon.item(item), 16));
            } else if (node instanceof Node.Stack<?> drawing) {
                assertThat(drawing.layers()).as(item.name()).isNotEmpty();
            } else {
                assertThat(node).as(item.name()).isEqualTo(Node.icon(UiIcon.item(Material.BUNDLE), 16));
            }
        }
        System.out.println("Attachment materials checked: " + tested);
        assertThat(tested).isGreaterThan(1000);
        for (var item : Set.of(Material.SHIELD, Material.COMPASS, Material.CLOCK, Material.CHEST,
                Material.RED_BED, Material.BLUE_BANNER, Material.PLAYER_HEAD)) {
            assertThat(art.attachmentIcon(item)).as(item.name()).isInstanceOf(Node.Stack.class);
        }
    }
}
