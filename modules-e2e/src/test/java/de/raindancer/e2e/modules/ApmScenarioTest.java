package de.raindancer.e2e.modules;

import de.raindancer.e2e.Await;
import de.raindancer.e2e.Bot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Rain's Awesome Plugin Manager in the game, against the real Modrinth and Hangar. */
@Tag("e2e")
class ApmScenarioTest {

    private static final Duration WAIT = Duration.ofSeconds(15);
    private static final Duration WEB = Duration.ofSeconds(60);

    private static boolean said(Bot bot, String text) {
        return bot.chatText().stream().anyMatch(line -> line.contains(text));
    }

    private static void open(Bot bot, String command, String title) {
        bot.run(command);
        shown(bot, title, WAIT);
    }

    private static void shown(Bot bot, String title, Duration wait) {
        Await.until(() -> "a window \"" + title + "\" (shows " + bot.window().map(Bot.Window::title).orElse("none")
                + "; heard " + bot.chatText() + ")", wait,
                () -> bot.window().map(window -> window.title().contains(title)).orElse(false));
        Await.ticks(10);
    }

    /** Clicks, and again when the harness loses a click into a fresh window. */
    private static void click(Bot bot, String button, String waitingFor, java.util.function.BooleanSupplier done) {
        for (int attempt = 0; attempt < 3 && !done.getAsBoolean(); attempt++) {
            if (bot.window().flatMap(window -> window.slotNamed(button)).isPresent()) {
                bot.click(button);
            }
            Await.ticks(40);
        }
        Await.until(() -> waitingFor + " (heard " + bot.chatText() + ", sees " + bot.window() + ")", WAIT, done::getAsBoolean);
        Await.ticks(10);
    }

    private static boolean sees(Bot bot, String button) {
        return bot.window().flatMap(window -> window.slotNamed(button)).isPresent();
    }

    private static String lore(Bot bot, String button) {
        return bot.window().flatMap(window -> window.slotNamed(button).map(slot -> window.top().get(slot)))
                .map(item -> String.join(" | ", item.lore())).orElse("(no " + button + " in " + bot.window() + ")");
    }

    private static List<String> jars(Server server) {
        try (Stream<Path> files = Files.list(server.folder().resolve("plugins"))) {
            return files.map(path -> path.getFileName().toString()).filter(name -> name.contains(".jar")).sorted().toList();
        } catch (IOException failed) {
            throw new java.io.UncheckedIOException(failed);
        }
    }

    private static String text(Server server, String file) {
        try {
            return Files.readString(server.folder().resolve(file));
        } catch (IOException failed) {
            throw new java.io.UncheckedIOException(failed);
        }
    }

    @Test
    @DisplayName("search and install by typing, edit a config by clicking, update everything, restart, park, uninstall, purge")
    void menus() {
        Path jars = Path.of(System.getProperty("e2e.reactor"), "apm");
        try (Server server = Server.start("apm", List.of(),
                List.of(jars.resolve("apm-1.2.0.jar"), jars.resolve("Chunky-Paper-1.5.116.jar")),
                Map.of("plugins/APM/installed.yml", """
                        installed:
                          Chunky:
                            source: hangar
                            query: hangar:Chunky
                            file: Chunky-Paper-1.5.116.jar
                            version: 1.5.116
                            installed-at: '2026-12-01T00:00:00Z'
                        """), List.of())) {
            Await.ticks(60);
            Bot op = server.admin("Op");
            Bot guest = server.player("Guest");

            // ---- not for everybody
            guest.run("apm");
            Await.ticks(20);
            assertThat(guest.window()).as("a player without rights sees no menu").isEmpty();

            // ---- the main menu, and a search typed into chat that nobody else reads
            open(op, "apm", "Plugin Manager");
            System.out.println("MAIN " + op.window().orElseThrow().top());
            click(op, "Search for plugins", "asked for a term", () -> said(op, "a search term"));
            guest.forgetChat();
            op.say("minimotd");
            shown(op, "results for", WEB);
            System.out.println("RESULTS " + op.window().orElseThrow().top());
            assertThat(said(guest, "minimotd")).as("the typed term stays out of public chat").isFalse();
            op.forgetChat();
            op.click("MiniMOTD");
            Await.until(() -> "MiniMOTD is installed (heard " + op.chatText() + ")", WEB, () -> said(op, "Installed MiniMOTD"));
            System.out.println("INSTALL " + op.chatText());
            assertThat(jars(server)).anyMatch(name -> name.toLowerCase().contains("minimotd"));
            assertThat(server.console("apm list")).contains("MiniMOTD").contains("Chunky");
            op.closeWindow();

            // ---- a config value toggled by clicking: in the file, the comments kept, a backup next to it
            open(op, "apm config Chunky", "Chunky");
            System.out.println("CONFIGS " + op.window().orElseThrow().top());
            String before = text(server, "plugins/Chunky/config.yml");
            click(op, "config.yml", "the values are shown", () -> sees(op, "continue-on-restart"));
            op.click("continue-on-restart");
            Await.until(() -> "the value is written (" + text(server, "plugins/Chunky/config.yml") + ")", WAIT,
                    () -> text(server, "plugins/Chunky/config.yml").contains("continue-on-restart: true"));
            assertThat(before).contains("continue-on-restart: false");
            assertThat(text(server, "plugins/Chunky/config.yml").lines().filter(line -> line.strip().startsWith("#")))
                    .containsAll(before.lines().filter(line -> line.strip().startsWith("#")).toList());
            op.closeWindow();

            // ---- everything at once: asked first, one report, the old version and the new
            open(op, "apm", "Plugin Manager");
            op.forgetChat();
            click(op, "Update everything", "asked first", () -> sees(op, "Yes, do it"));
            op.click("Yes, do it");
            shown(op, "update report", WEB);
            System.out.println("REPORT " + op.chatText() + " / " + op.window().orElseThrow().top());
            assertThat(lore(op, "Chunky")).contains("1.5.116 → ");
            assertThat(lore(op, "MiniMOTD")).contains("current");
            assertThat(jars(server)).filteredOn(name -> name.contains("Chunky")).hasSize(1).doesNotContain("Chunky-Paper-1.5.116.jar");
            op.closeWindow();

            // ---- after a restart the new build runs, with the settings it had
            server.paper.restartKeepingBots();
            Await.ticks(60);
            op.rejoin();
            Await.ticks(20);
            String list = server.console("apm list");
            System.out.println("LIST " + list);
            assertThat(list).doesNotContain("1.5.116");
            assertThat(text(server, "plugins/Chunky/config.yml")).contains("continue-on-restart: true");

            // ---- parked and brought back
            open(op, "apm info Chunky", "Chunky");
            click(op, "Disable permanently", "asked first", () -> sees(op, "Yes, do it"));
            op.click("Yes, do it");
            shown(op, "Chunky", WAIT);
            assertThat(jars(server)).anyMatch(name -> name.contains("Chunky") && name.endsWith(".apm-disabled"));
            op.forgetChat();
            click(op, "Enable", "it is back", () -> said(op, "un-parked"));
            System.out.println("ENABLE " + op.chatText());
            assertThat(jars(server)).noneMatch(name -> name.endsWith(".apm-disabled"));
            op.closeWindow();

            // ---- uninstalled: the settings stay; purged: they go, asked twice
            open(op, "apm info MiniMOTD", "MiniMOTD");
            click(op, "Uninstall", "asked first", () -> sees(op, "Yes, do it"));
            op.click("Yes, do it");
            shown(op, "Plugin Manager", WAIT);
            assertThat(jars(server)).noneMatch(name -> name.toLowerCase().contains("minimotd"));
            assertThat(server.folder().resolve("plugins/MiniMOTD")).isDirectory();
            open(op, "apm info Chunky", "Chunky");
            click(op, "Purge", "asked first", () -> sees(op, "Yes, do it"));
            op.click("Yes, do it");
            Await.until("asked a second time", WAIT, () -> op.window().flatMap(w -> w.slotNamed("Last chance")).isPresent());
            Await.ticks(10);
            op.click("Yes, do it");
            Await.until("its folder is gone", WAIT, () -> !Files.exists(server.folder().resolve("plugins/Chunky")));
            assertThat(server.folder().resolve("plugins/APM")).isDirectory();
            assertThat(server.folder().resolve("plugins/MiniMOTD")).isDirectory();

            assertThat(server.paper.errorsFrom("APM")).isEmpty();
        }
    }
}
