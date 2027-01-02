package com.ultikits.plugins.mail;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure startup policy; unknown versions must never cause a guessed refusal. */
final class StartupCompatibility {
    enum Decision { ALLOW, REFUSE, UNKNOWN }

    private static final Pattern VERSION = Pattern.compile(
            "^(\\d+)\\.(\\d+)(?:\\.(\\d+))?(?:[-+][A-Za-z0-9][A-Za-z0-9.+-]*)?$");

    private StartupCompatibility() { }

    static Decision evaluate(String minecraft, String framework) {
        // 7.x module: the only floor checked here is the framework's (7.17); the server floor is
        // enforced by plugin.yml's api-version, so the Minecraft version no longer gates the
        // decision (it is kept in the signature because the refusal log line names both).
        int[] core = parse(framework);
        if (core == null) {
            return Decision.UNKNOWN;
        }
        return below(core, 7, 17) ? Decision.REFUSE : Decision.ALLOW;
    }

    private static boolean below(int[] version, int major, int minor) {
        return version[0] < major || (version[0] == major && version[1] < minor);
    }

    private static int[] parse(String text) {
        if (text == null) {
            return null;
        }
        Matcher match = VERSION.matcher(text);
        if (!match.matches()) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                    match.group(3) == null ? 0 : Integer.parseInt(match.group(3))};
        } catch (NumberFormatException invalid) {
            return null;
        }
    }
}
