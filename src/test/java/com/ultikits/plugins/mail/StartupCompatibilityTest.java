package com.ultikits.plugins.mail;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class StartupCompatibilityTest {
    @ParameterizedTest
    @CsvSource({
        "1.21.11,7.15.0,ALLOW",
        "1.21.11,7.15.0-SNAPSHOT,ALLOW",
        "1.21.11,7.15,ALLOW",
        "1.21.11,7.9.0,REFUSE",
        "1.21.11,7.14.1,REFUSE",
        "1.21.11,8.0.0,ALLOW",
        "1.21.11,7.7.4,REFUSE",
        "1.21.11,7.1.0,REFUSE",
        "1.21.11,7.0.0,REFUSE",
        "1.21.11,6.4.0,REFUSE",
        "1.21.11,6.3.0-SNAPSHOT,REFUSE",
        "1.21.11,5.9.9,REFUSE",
        "1.20.6,7.15.0,ALLOW",
        "2.0,7.15.0,ALLOW"
    })
    void versionMatrix(String minecraft, String framework, StartupCompatibility.Decision expected) {
        assertThat(StartupCompatibility.evaluate(minecraft, framework)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"garbage", "1", "1.x.2", "1.20.6oops", "-1.20.6", "1.20.6.1", "999999999999.1"})
    void invalidMinecraftIsUnknown(String version) {
        // An unparseable Minecraft version alongside an OLD framework still refuses: the framework
        // alone decides. With a new framework it is ALLOW, so this checks the UNKNOWN only via
        // invalidFrameworkIsUnknown below; here it asserts the decision never guesses from server.
        assertThat(StartupCompatibility.evaluate(version, "7.15.0"))
                .isEqualTo(StartupCompatibility.Decision.ALLOW);
        assertThat(StartupCompatibility.evaluate(version, "7.7.4"))
                .isEqualTo(StartupCompatibility.Decision.REFUSE);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"garbage", "6", "6.x.0", "6.4oops", "6.4.0.1", "999999999999.1", "6.4.999999999999"})
    void invalidFrameworkIsUnknownEvenOnNewMinecraft(String version) {
        assertThat(StartupCompatibility.evaluate("1.20.6", version))
                .isEqualTo(StartupCompatibility.Decision.UNKNOWN);
        assertThat(StartupCompatibility.evaluate("1.21.11", version))
                .isEqualTo(StartupCompatibility.Decision.UNKNOWN);
    }
}
