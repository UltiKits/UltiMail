package com.ultikits.plugins.mail;

import com.ultikits.ultitools.UltiTools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.io.CleanupMode;

import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * P1-3 of the PR #75 review: proves that mail written by the <b>released</b> 6.x stack reads back
 * with zero attachment loss under UltiTools-API 7.17.0 on a real Paper 26.3 server. The fixture at
 * {@code src/test/resources/legacy/UltiMail-2.1.0.db} was produced end-to-end by UltiMail 2.1.0 /
 * UltiTools-API 6.5.0 on Paper 1.21.11 build 132 (see the README beside it); this test only copies
 * it into a staged server, boots the packaged module (the JAR this build just produced) and lets
 * {@link com.ultikits.plugins.mail.legacy.LegacyReadProbe} drive the module's own query and decode
 * paths field by field. The IT also pins console replies the 6.x/7.x command surface must keep.
 *
 * <p>Runs only when {@code ULTITOOLS_ACCEPT_MOJANG_EULA=true} (the workflow's {@code real-paper}
 * job), like the sibling framework and UltiLogin real-Paper tests.
 */
@EnabledIfEnvironmentVariable(named = "ULTITOOLS_ACCEPT_MOJANG_EULA", matches = "(?i)true")
final class LegacyMailPaperIT {

    private static final String PAPER_DIGEST = "c5df5fb9f6155e48380c67c6e2b2dc2581b7db1a4b665d2c3818057b7efb6692";
    private static final Pattern CHECK_LINE =
            Pattern.compile("LEGACY_MAIL_CHECK label=(.+?) result=OK$");
    private static final Pattern LEGACY_READ_ERROR = Pattern.compile("result=MISMATCH|LEGACY_MAIL_READ_THREW");
    private static final Pattern LOG_ERROR = Pattern.compile("^\\[\\d\\d:\\d\\d:\\d\\d (?:ERROR|SEVERE)\\]");

    @Test
    void releasedSixXMailReadsBackWithoutAttachmentLossOnRealPaper(@TempDir(cleanup = CleanupMode.ON_SUCCESS) Path directory)
            throws Exception {
        int port = loopbackPort();
        stage(directory, port);
        try (var paper = new PaperProcess(directory)) {
            await("Paper startup", () -> paper.log().matches("(?s).*Done \\(.*?s\\)! For help.*"), paper, 180);
            assertThat(paper.log()).contains("UltiMail loaded! Version: " + BuiltModule.version(Path.of("target")));
            assertThat(paper.log()).contains("[UltiTools] Enabling UltiTools v7.17.0");

            paper.expectReply("ultimaillegacyread", "LEGACY_MAIL_READ_COMPLETE mismatches=0", 120);
            String log = paper.log();
            assertThat(log).withFailMessage(() -> "Fixture read reported failures:\n" + log)
                    .doesNotContainPattern(LEGACY_READ_ERROR);

            String row = log.lines().filter(line -> line.contains("LEGACY_MAIL_ROW id=legacy-mail-0001 "))
                    .findFirst().orElseThrow(() -> new AssertionError("no LEGACY_MAIL_ROW line for the fixture row"));
            assertThat(row).contains("id=legacy-mail-0001")
                    .contains("senderuuid=0b7a2ee2-9a1d-4f4f-9f2e-2f0df83f0001").contains("sendername=LegacySender")
                    .contains("receiveruuid=6f1e0a34-0c2e-5a11-9d7b-7c2f4a10b321").contains("receivername=LegacyReceiver")
                    .contains("subject=Welcome back, soldier")
                    .contains("content=Your 6.x attachments are waiting.\\nSecond line.")
                    .contains("commands=[\"home\",\"console:give %player% stone 1\"]")
                    .contains("senttime=1750000000000").contains("read=false").contains("claimed=false");
            long checks = log.lines().filter(CHECK_LINE.asPredicate()).count();
            assertThat(checks).as("field-by-field LEGACY_MAIL_CHECK ok lines").isGreaterThanOrEqualTo(30);

            // Console replies the 7.x command surface must keep for a console sender.
            paper.expectReply("mail", "This command can only be performed in GAME!", 30);
            paper.expectReply("callback help", "/callback [message]", 30);
            paper.expectReply("mail recall", "Sending recall notifications...", 60);

            List<String> errors = log.lines()
                    .filter(line -> LOG_ERROR.matcher(line).find())
                    .filter(line -> !line.contains("LEGACY_MAIL_READ_THREW"))
                    .toList();
            assertThat(errors).as("server ERROR/SEVERE lines after the run:\n%s", String.join("\n", errors)).isEmpty();

            // Stops between a click and the tick that runs the mail's commands (UltiKits/UltiMail#131).
            paper.console("ultimailstop");
            assertThat(paper.process.waitFor(60, TimeUnit.SECONDS)).as("Paper stopped").isTrue();
            String stopped = paper.log().substring(log.length());
            assertThat(stopped).contains("LEGACY_MAIL_QUEUED commandsExecuted=true")
                    .contains("did not run before UltiMail stopped. They run when the mail is read again.")
                    .doesNotContain("LEGACY_MAIL_COMMAND_RAN").doesNotContain("attached commands ran");
            assertThat(commandsExecuted(directory, "legacy-mail-0001")).isFalse();

            // Stops while a broadcast with items stores its mails (UltiKits/UltiMail#143).
            assertThat(stopped).contains("BROADCAST_STARTED taken=true").doesNotContain("Broadcast write failed");
            var ended = Pattern.compile("The broadcast of BroadcastAdmin \\([-0-9a-f]+\\) ended early: (\\d+) of 1000 "
                    + "mails are confirmed as stored\\. Do not return its items to the sender: the stored mails hold "
                    + "them\\. Players without a mail: (.*)").matcher(stopped);
            assertThat(ended.find()).withFailMessage(() -> "No line about the broadcast:\n" + stopped).isTrue();
            int stored = Integer.parseInt(ended.group(1));
            List<String> receivers = broadcastReceivers(directory);
            assertThat(receivers).hasSize(stored).hasSizeBetween(1, 999);
            assertThat(List.of(ended.group(2).split(", "))).hasSize(1000 - stored).doesNotContainAnyElementsOf(receivers);
        }
    }

    /** Who has a mail of the broadcast that holds the items. */
    private static List<String> broadcastReceivers(Path directory) throws SQLException {
        List<String> receivers = new java.util.ArrayList<>();
        try (var connection = DriverManager.getConnection(database(directory));
             var query = connection.prepareStatement("SELECT receiver_uuid FROM mail_messages "
                     + "WHERE content = 'Slow' AND items IS NOT NULL");
             var rows = query.executeQuery()) {
            while (rows.next()) {
                receivers.add(rows.getString(1));
            }
        }
        return receivers;
    }

    /** Makes every mail with the content {@code Slow} take about 20 ms, so that a stop hits the broadcast. */
    private static void slowBroadcastWrites(Path directory) throws SQLException {
        try (var connection = DriverManager.getConnection(database(directory)); var statement = connection.createStatement()) {
            statement.execute("CREATE VIEW slow_mail AS WITH RECURSIVE c(x) AS (SELECT 1 UNION ALL "
                    + "SELECT x + 1 FROM c WHERE x < 200000) SELECT max(x) AS x FROM c");
            statement.execute("CREATE TRIGGER slow_mail_insert AFTER INSERT ON mail_messages "
                    + "WHEN NEW.content = 'Slow' BEGIN SELECT x FROM slow_mail; END");
        }
    }

    private static String database(Path directory) {
        return "jdbc:sqlite:" + directory.resolve("plugins/UltiTools/sqliteDB/UltiMail.db");
    }

    private static boolean commandsExecuted(Path directory, String mail) throws SQLException {
        try (var connection = DriverManager.getConnection(database(directory));
             var query = connection.prepareStatement("SELECT commands_executed FROM mail_messages WHERE id = ?")) {
            query.setString(1, mail);
            try (var rows = query.executeQuery()) {
                assertThat(rows.next()).as("stored mail " + mail).isTrue();
                return rows.getInt(1) != 0;
            }
        }
    }

    private static int loopbackPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static void stage(Path directory, int port) throws Exception {
        Files.writeString(directory.resolve("eula.txt"), "eula=true\n");
        Files.writeString(directory.resolve("server.properties"), """
                online-mode=false
                enforce-secure-profile=false
                server-port=%d
                level-type=minecraft\\:normal
                view-distance=2
                simulation-distance=2
                spawn-protection=0
                max-players=3
                """.formatted(port));
        stagePaperJar(directory.resolve("paper.jar"));

        Path plugins = Files.createDirectories(directory.resolve("plugins"));
        Files.copy(Path.of(UltiTools.class.getProtectionDomain().getCodeSource().getLocation().toURI()),
                plugins.resolve("UltiTools-API.jar"));
        Path framework = Files.createDirectories(plugins.resolve("UltiTools"));
        Files.createDirectories(framework.resolve("plugins"));
        Files.writeString(framework.resolve("config.yml"),
                "datasource:\n  type: sqlite\nlanguage: en\nfallback-language: en\n");
        try (InputStream fixture = resource("/legacy/UltiMail-2.1.0.db")) {
            Files.copy(fixture, Files.createDirectories(framework.resolve("sqliteDB")).resolve("UltiMail.db"));
        }
        slowBroadcastWrites(directory);
        Files.copy(moduleJar(), framework.resolve("plugins").resolve("UltiMail.jar"));
        stageProbePlugin(plugins.resolve("LegacyReadProbe.jar"));
    }

    private static Path moduleJar() throws IOException {
        return BuiltModule.jar(Path.of("target"), "UltiMail");
    }

    private static void stagePaperJar(Path destination) throws Exception {
        String cached = System.getenv("ULTIMAIL_PAPER_JAR");
        if (cached == null) {
            URI url = URI.create("https://fill-data.papermc.io/v1/objects/" + PAPER_DIGEST + "/paper-26.3-258.jar");
            try (var client = java.net.http.HttpClient.newBuilder()
                    .followRedirects(java.net.http.HttpClient.Redirect.NORMAL).build()) {
                var request = java.net.http.HttpRequest.newBuilder(url).timeout(java.time.Duration.ofMinutes(2))
                        .header("User-Agent", "UltiMail/3.0 (+https://github.com/UltiKits/UltiMail)").build();
                var response = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofFile(destination));
                assertThat(response.statusCode()).as("Paper download response").isEqualTo(200);
            }
        } else {
            Files.copy(Path.of(cached), destination);
        }
        var digest = MessageDigest.getInstance("SHA-256");
        try (var input = new java.security.DigestInputStream(Files.newInputStream(destination), digest)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        assertThat(HexFormat.of().formatHex(digest.digest())).as("Pinned Paper binary SHA-256").isEqualTo(PAPER_DIGEST);
    }

    private static void stageProbePlugin(Path destination) throws Exception {
        Path testClasses = Path.of(LegacyMailPaperIT.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI());
        try (var jar = new JarOutputStream(Files.newOutputStream(destination))) {
            jar.putNextEntry(new JarEntry("plugin.yml"));
            try (InputStream input = resource("/legacy/probe-plugin.yml")) {
                input.transferTo(jar);
            }
            jar.closeEntry();
            Path probe = testClasses.resolve("com/ultikits/plugins/mail/legacy");
            try (Stream<Path> files = Files.list(probe)) {
                for (Path classFile : files.filter(path -> path.getFileName().toString().endsWith(".class")).toList()) {
                    jar.putNextEntry(new JarEntry(testClasses.relativize(classFile).toString().replace('\\', '/')));
                    Files.copy(classFile, jar);
                    jar.closeEntry();
                }
            }
        }
    }

    private static InputStream resource(String path) {
        InputStream stream = LegacyMailPaperIT.class.getResourceAsStream(path);
        assertThat(stream).as(path).isNotNull();
        return stream;
    }

    private static void await(String label, java.util.function.BooleanSupplier result, PaperProcess paper, long seconds)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        do {
            assertThat(paper.alive()).withFailMessage(() -> "Paper stopped before " + label + "\n" + paper.log())
                    .isTrue();
            if (result.getAsBoolean()) {
                return;
            }
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        fail("Timed out waiting for " + label + "\n" + paper.log());
    }

    private static final class PaperProcess implements AutoCloseable {
        private final Path logFile;
        private final Process process;

        private PaperProcess(Path directory) throws IOException {
            logFile = directory.resolve("console.log");
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            process = new ProcessBuilder(java, "-XX:ActiveProcessorCount=4", "-Xmx1200m", "-jar", "paper.jar", "--nogui")
                    .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(logFile.toFile()).start();
            System.out.println("Legacy-mail Paper console: " + logFile);
        }

        private String log() {
            try {
                return Files.readString(logFile, StandardCharsets.UTF_8);
            } catch (IOException exception) {
                return "";
            }
        }

        private boolean alive() {
            return process.isAlive();
        }

        private void expectReply(String command, String expected, long seconds) throws InterruptedException {
            int start = log().length();
            console(command);
            await("console reply to " + command, () -> log().indexOf(expected, start) >= 0, this, seconds);
        }

        private void console(String command) {
            try {
                var stdin = process.outputWriter();
                stdin.write(command);
                stdin.newLine();
                stdin.flush();
            } catch (IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }

        @Override
        public void close() throws IOException, InterruptedException {
            if (process.isAlive()) {
                try {
                    console("stop");
                    process.waitFor(30, TimeUnit.SECONDS);
                } finally {
                    if (process.isAlive()) {
                        process.destroyForcibly().waitFor();
                    }
                }
            }
        }
    }
}
