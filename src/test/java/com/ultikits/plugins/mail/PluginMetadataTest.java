package com.ultikits.plugins.mail;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The release metadata the framework reads from the shipped {@code plugin.yml}, pinned against the
 * repository's own records (UltiKits/UltiMail#7, UltiKits/UltiTools-Reborn#474).
 * <ul>
 *   <li>{@code api-version} is the lowest UltiTools level this build runs on. This module is built
 *       against UltiTools 7.17.0 and calls its {@code DataOperator} methods, so it must declare
 *       {@code 71700}: an older framework then refuses it at load instead of failing later with a
 *       {@code NoSuchMethodError} on the first mailbox read or write.</li>
 *   <li>{@code identify-string} is the key the framework's update check and {@code /upm update} use to
 *       find this module in the UltiCloud catalogue; a module without it is skipped by both. It must
 *       equal {@code identifyString} in {@code ultikits.json}, the record the catalogue entry is
 *       published from.</li>
 *   <li>The README's UltiTools-API badge, and every "X.Y.Z or later" framework claim in its prose,
 *       must name the same floor, compared as a {@code (major, minor)} pair so a two-digit patch
 *       ({@code 6.2.10}) cannot pass for the next minor version.</li>
 * </ul>
 * Files outside the test classpath are found from the project directory Surefire reports
 * ({@code basedir}), not from whatever directory the runner started in.
 */
@DisplayName("Release metadata: api-version 71700, identify-string and the README's framework floor")
class PluginMetadataTest {

    /** The UltiTools level this module needs: 7.17, encoded the way {@code api-version} encodes it. */
    private static final int REQUIRED_API_VERSION = 71700;

    /** The README's UltiTools-API badge, e.g. {@code UltiTools--API-7.17.0%2B-blue}. */
    private static final Pattern BADGE = Pattern.compile("UltiTools--API-(\\d+\\.\\d+\\.\\d+)(?:%2B|\\+)?-");

    /**
     * A minimum-version claim in prose: {@code 7.17.0+}, {@code 7.17.0 或更高版本}, {@code 7.17.0 or later}.
     * Only major versions 6 and 7 are read, which in these READMEs are always the framework (module versions are
     * 1.x/2.x; Paper and Java are written with two components).
     */
    private static final Pattern MINIMUM_CLAIM =
            Pattern.compile("\\b([67]\\.\\d+\\.\\d+)(?:\\+|%2B|\\s*或更高|\\s+or (?:later|newer|higher))");

    private static YamlConfiguration shippedPluginYml() throws IOException {
        InputStream in = PluginMetadataTest.class.getClassLoader().getResourceAsStream("plugin.yml");
        assertThat(in).as("shipped plugin.yml on the test classpath").isNotNull();
        try {
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } finally {
            in.close();
        }
    }

    /** A file in the project directory ({@code basedir}, set by Surefire), else the working directory. */
    private static Path projectFile(String name) {
        String basedir = System.getProperty("basedir");
        if (basedir != null) {
            Path candidate = Paths.get(basedir, name);
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return Paths.get(name);
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    /**
     * Whether {@code major.minor.patch} is exactly the framework level {@code apiVersion} encodes:
     * {@code 71700} is major 7, minor 17. The patch never counts.
     */
    static boolean namesLevel(String version, int apiVersion) {
        String[] parts = version.split("\\.");
        int major = Integer.parseInt(parts[0]);
        int minor = Integer.parseInt(parts[1]);
        return major == apiVersion / 10000 && minor == (apiVersion % 10000) / 100;
    }

    @Test
    @DisplayName("plugin.yml declares api-version 71700")
    void declaresApiVersion71700() throws Exception {
        YamlConfiguration yml = shippedPluginYml();
        // Control: this is the module's own descriptor, not some other plugin.yml on the classpath.
        assertThat(yml.getString("main")).as("control: main class").isEqualTo(UltiMail.class.getName());

        assertThat(yml.getInt("api-version", -1)).as("api-version").isEqualTo(REQUIRED_API_VERSION);
    }

    @Test
    @DisplayName("plugin.yml's identify-string equals ultikits.json's identifyString")
    void identifyStringMatchesUltikitsJson() throws Exception {
        JsonObject json = JsonParser.parseString(read(projectFile("ultikits.json"))).getAsJsonObject();
        String expected = json.get("identifyString").getAsString();
        // Control: the catalogue record really carries a value, so equality below is not vacuous.
        assertThat(expected).as("control: ultikits.json identifyString").isNotBlank();

        assertThat(shippedPluginYml().getString("identify-string"))
                .as("plugin.yml identify-string")
                .isEqualTo(expected);
    }

    @Test
    @DisplayName("the README's badge and every framework minimum in its prose name UltiTools 7.17")
    void readmeNamesTheDeclaredFloor() throws Exception {
        String text = read(projectFile("README.md"));
        Matcher badge = BADGE.matcher(text);
        // Control: the badge is really there and parsed, so the comparison below is not vacuous.
        assertThat(badge.find()).as("README carries the UltiTools-API badge").isTrue();
        assertThat(namesLevel(badge.group(1), REQUIRED_API_VERSION))
                .as("badge %s names UltiTools 7.17", badge.group(1))
                .isTrue();

        List<String> stale = new ArrayList<>();
        Matcher claim = MINIMUM_CLAIM.matcher(text);
        while (claim.find()) {
            if (!namesLevel(claim.group(1), REQUIRED_API_VERSION)) {
                stale.add(claim.group());
            }
        }
        assertThat(stale).as("framework minimums in the README that are not 7.17").isEmpty();
    }

    @Test
    @DisplayName("control: 7.17.0 and 7.17.12 name 71700; 6.2.0, 6.2.10, 6.8.0 and 7.1.0 do not")
    void levelComparison() {
        assertThat(namesLevel("7.17.0", 71700)).isTrue();
        assertThat(namesLevel("7.17.12", 71700)).isTrue();
        assertThat(namesLevel("6.2.0", 71700)).isFalse();
        assertThat(namesLevel("6.2.10", 71700)).isFalse();
        assertThat(namesLevel("6.8.0", 71700)).isFalse();
        assertThat(namesLevel("7.1.0", 71700)).isFalse();
    }

    @Test
    @DisplayName("control: the prose pattern finds each minimum form for both major versions")
    void minimumClaimPatternFindsEachForm() {
        for (String version : new String[] {"6.2.0", "7.1.0"}) {
            for (String form : new String[] {"UltiTools-API %s+ 框架", "%s 或更高版本", "%s or later"}) {
                String sample = form.formatted(version);
                Matcher m = MINIMUM_CLAIM.matcher(sample);
                assertThat(m.find()).as(sample).isTrue();
                assertThat(m.group(1)).isEqualTo(version);
            }
        }
    }
}
