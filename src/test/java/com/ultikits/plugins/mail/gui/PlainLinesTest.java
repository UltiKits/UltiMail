package com.ultikits.plugins.mail.gui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PlainLinesTest {
    @ParameterizedTest
    @ValueSource(strings = {"", " ", "short", "  two  spaces  ", "a word that is followed by many other words in one paragraph",
            "WWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWWW",
            "字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字字", "😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀😀"})
    void linesPutTogetherAreTheParagraph(String paragraph) {
        var lines = PlainLines.wrap(paragraph);
        assertThat(String.join("", lines)).isEqualTo(paragraph);
        assertThat(lines).allSatisfy(line -> {
            assertThat(line.strip().codePoints().map(cp -> cp < 0x80 ? 6 : 9).sum()).isLessThanOrEqualTo(196);
            assertThat(line).doesNotMatch("(?s).*[\\x{D800}-\\x{DBFF}]$");
        });
    }

    @Test
    void breaksBetweenWords() {
        assertThat(PlainLines.wrap("The quick brown fox jumps over the lazy dog"))
                .containsExactly("The quick brown fox jumps over ", "the lazy dog");
    }
}
