package de.raindancer.e2e.modules;

import de.raindancer.e2e.Await;
import de.raindancer.e2e.Bot;
import de.raindancer.e2e.E2e;
import de.raindancer.e2e.RealClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The four minions at work in the real client, wearing the pack: a farmer in ripe wheat, a harvester at sugar cane, a
 * lumberjack under an oak and a shepherd among sheep, all mythic so they work every ten seconds. An overview, then each
 * one close up in a burst of shots, so a swing and the harvest show:
 * {@code mvn -o -Pscreenshots test -pl modules-e2e -Dtest=MinionsScreenshotsTest} (in CI: screenshots ✓).
 */
@Tag("screenshots")
class MinionsScreenshotsTest {

    private static final int Y = 64;
    private static final List<String> JOBS = List.of("farmer", "harvester", "lumberjack", "shepherd");

    private static boolean said(Bot bot, String text) {
        return bot.chatText().stream().anyMatch(line -> line.contains(text));
    }

    /** Where each job's minion stands: one every ten blocks along x. */
    private static int xOf(int job) {
        return job * 10;
    }

    @Test
    @DisplayName("farmer, harvester, lumberjack and shepherd, each at its own farm, seen working")
    void minionsAtWork() throws java.io.IOException {
        try (Server server = Server.start("minions-looks", List.of("minions-standalone:RainsMinions-.*"),
                List.of("Minions is up"))) {
            server.console("forceload add -16 -16 48 16");
            server.console("fill -8 " + (Y - 1) + " -8 40 " + (Y - 1) + " 10 minecraft:grass_block");
            server.console("fill -8 " + Y + " -8 40 " + (Y + 12) + " 10 minecraft:air");
            server.console("time set 6000");
            server.console("gamerule advance_time false");
            server.console("gamerule spawn_mobs false");

            // ---- the farmer's field: two rows of ripe wheat, watered from the middle
            int f = xOf(0);
            server.console("fill " + (f - 2) + " " + (Y - 1) + " 1 " + (f + 2) + " " + (Y - 1) + " 3 farmland[moisture=7]");
            server.console("setblock " + f + " " + (Y - 1) + " 2 water");
            server.console("fill " + (f - 2) + " " + Y + " 1 " + (f + 2) + " " + Y + " 1 wheat[age=7]");
            server.console("fill " + (f - 2) + " " + Y + " 3 " + (f + 2) + " " + Y + " 3 wheat[age=7]");

            // ---- the harvester's cane: sand along a water channel, cane three high
            int h = xOf(1);
            server.console("fill " + (h - 2) + " " + (Y - 1) + " 2 " + (h + 2) + " " + (Y - 1) + " 3 sand");
            server.console("fill " + (h - 2) + " " + (Y - 1) + " 2 " + (h + 2) + " " + (Y - 1) + " 2 water");
            server.console("fill " + (h - 2) + " " + Y + " 3 " + (h + 2) + " " + (Y + 2) + " 3 sugar_cane");

            // ---- the lumberjack's oak, grown by the world so its leaves are natural
            int l = xOf(2);
            server.console("place feature minecraft:oak " + l + " " + Y + " 3");

            // ---- the shepherd's pen: sheep inside a fence, wheat in the chest beside him to breed them
            int s = xOf(3);
            server.console("fill " + (s - 3) + " " + Y + " 1 " + (s + 3) + " " + Y + " 5 oak_fence");
            server.console("fill " + (s - 2) + " " + Y + " 2 " + (s + 2) + " " + Y + " 4 air");
            for (int n = 0; n < 4; n++) {
                server.console("summon sheep " + (s - 1.5 + n) + " " + Y + " 3.5 {Age:0}");
            }

            // ---- Ada places each minion facing the camera's side
            Bot ada = server.admin("Ada");
            for (int job = 0; job < JOBS.size(); job++) {
                int x = xOf(job);
                server.console("setblock " + (x + 1) + " " + Y + " -1 chest");
                server.console("tp Ada " + (x + 0.5) + " " + Y + " -2.5 0 35");
                Await.ticks(10);
                server.console("give Ada minions:" + JOBS.get(job) + "-mythic");
                String title = "Mythic " + Character.toUpperCase(JOBS.get(job).charAt(0)) + JOBS.get(job).substring(1)
                        + " Minion";
                ada.expectItem(title, item -> item.name().contains(title));
                ada.hold(ada.hotbarSlotOf(item -> item.name().contains(title)));
                ada.forgetChat();
                ada.useOn(x, Y - 1, -1);
                Await.until(() -> title + " is at work (heard " + ada.chatText() + ")", Duration.ofSeconds(20),
                        () -> said(ada, "is at work"));
            }
            server.console("item replace block " + (s + 1) + " " + Y + " -1 container.0 with wheat 32");
            server.console("tp Ada -6 " + Y + " -7");

            // ---- the real client looks on
            try (RealClient viewer = RealClient.join(server.paper, "Viewer")) {
                Path shots = E2e.out().resolve("screenshots");
                viewer.click(484, 408);
                Await.ticks(300);
                server.console("tp Viewer 15.5 " + (Y + 6) + " -12 0 28");
                Await.ticks(60);
                viewer.screenshot(shots.resolve("minions-0-overview.png"));
                for (int job = 0; job < JOBS.size(); job++) {
                    int x = xOf(job);
                    server.console("tp Viewer " + (x + 0.5) + " " + (Y + 0.6) + " -4.6 0 12");
                    Await.ticks(40);
                    // a shot every second and a half across one work interval, so a swing and its result show
                    for (int shot = 1; shot <= 8; shot++) {
                        viewer.screenshot(shots.resolve("minions-" + (job + 1) + "-" + JOBS.get(job) + "-" + shot + ".png"));
                        Await.ticks(30);
                    }
                    server.console("tp Viewer " + (x + 3.6) + " " + (Y + 1.4) + " -3.2 40 22");
                    Await.ticks(30);
                    viewer.screenshot(shots.resolve("minions-" + (job + 1) + "-" + JOBS.get(job) + "-side.png"));
                }

                assertThat(server.paper.errorsFrom("RainsCore", "RainsMinions")).isEmpty();
                String log = Files.readString(E2e.out().resolve("client-Viewer").resolve("client.log"));
                assertThat(log).as("the client found every model and texture")
                        .doesNotContain("rainsminions:").doesNotContain("rainscore:");
            }
        }
    }
}
