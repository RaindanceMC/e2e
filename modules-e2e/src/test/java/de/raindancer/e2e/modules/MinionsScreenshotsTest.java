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
 * one close up in a burst of shots, so the walk, the strokes and the carry to the chest show:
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
            server.console("forceload add -32 -32 64 32");
            server.console("fill -24 " + (Y - 1) + " -24 56 " + (Y - 1) + " 16 minecraft:grass_block");
            server.console("fill -24 " + Y + " -24 56 " + (Y + 12) + " 16 minecraft:air");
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
            // stone under the sand: the world below is generated, and falling sand drops the cane as items
            server.console("fill " + (h - 2) + " " + (Y - 2) + " 1 " + (h + 2) + " " + (Y - 2) + " 4 stone");
            server.console("fill " + (h - 2) + " " + (Y - 1) + " 2 " + (h + 2) + " " + (Y - 1) + " 3 sand");
            server.console("fill " + (h - 2) + " " + (Y - 1) + " 2 " + (h + 2) + " " + (Y - 1) + " 2 water");
            server.console("fill " + (h - 2) + " " + Y + " 3 " + (h + 2) + " " + (Y + 2) + " 3 sugar_cane");

            // ---- the lumberjack's oak grows just before its close-up, or it is felled before anyone looks

            // ---- the shepherd's pen: sheep inside a fence, wheat in the chest beside him to breed them
            int s = xOf(3);
            server.console("fill " + (s - 3) + " " + Y + " 1 " + (s + 3) + " " + Y + " 5 oak_fence");
            server.console("fill " + (s - 2) + " " + Y + " 2 " + (s + 2) + " " + Y + " 4 air");
            for (int n = 0; n < 4; n++) {
                server.console("summon sheep " + (s - 1.5 + n) + " " + Y + " 3.5 {Age:0}");
            }

            // ---- Ada and Bo place them facing the camera's side: three slots each by default
            List<Bot> placers = List.of(server.admin("Ada"), server.admin("Bo"));
            for (int job = 0; job < JOBS.size(); job++) {
                int x = xOf(job);
                Bot who = placers.get(job / 3);
                server.console("setblock " + (x + 1) + " " + Y + " -1 chest");
                server.console("tp " + who.name() + " " + (x + 0.5) + " " + Y + " -2.5 0 35");
                Await.ticks(10);
                server.console("give " + who.name() + " minions:" + JOBS.get(job) + "-mythic");
                String title = "Mythic " + Character.toUpperCase(JOBS.get(job).charAt(0)) + JOBS.get(job).substring(1)
                        + " Minion";
                who.expectItem(title, item -> item.name().contains(title));
                who.hold(who.hotbarSlotOf(item -> item.name().contains(title)));
                who.forgetChat();
                who.useOn(x, Y - 1, -1);
                Await.until(() -> title + " is at work (heard " + who.chatText() + ")", Duration.ofSeconds(20),
                        () -> said(who, "is at work"));
            }
            server.console("item replace block " + (s + 1) + " " + Y + " -1 container.0 with wheat 32");
            server.console("tp Ada -6 " + Y + " -7");
            server.console("tp Bo -7 " + Y + " -7");

            // ---- the real client looks on
            try (RealClient viewer = RealClient.join(server.paper, "Viewer")) {
                Path shots = E2e.out().resolve("screenshots");
                viewer.click(484, 408);
                Await.ticks(300);
                viewer.press(java.awt.event.KeyEvent.VK_F1, 60); // no hotbar, no arm in the picture
                server.console("tp Viewer 15.5 " + (Y + 6) + " -12 0 28");
                Await.ticks(60);
                viewer.screenshot(shots.resolve("minions-0-overview.png"));
                for (int job = 0; job < JOBS.size(); job++) {
                    int x = xOf(job);
                    if (job == 1) {
                        server.console("fill " + (x - 2) + " " + Y + " 3 " + (x + 2) + " " + (Y + 2) + " 3 sugar_cane");
                    } else if (job == 2) {
                        server.console("place feature minecraft:oak " + x + " " + Y + " 3");
                    }
                    server.console("tp Viewer " + (x + 0.5) + " " + (Y + 1) + " -4.6 0 22");
                    Await.ticks(40);
                    // a shot every 0.6 s across one work interval: walking out, the strokes, carrying back, the chest
                    for (int shot = 1; shot <= 16; shot++) {
                        viewer.screenshot(shots.resolve("minions-" + (job + 1) + "-" + JOBS.get(job) + "-"
                                + String.format("%02d", shot) + ".png"));
                        Await.ticks(12);
                    }
                    server.console("tp Viewer " + (x - 2.6) + " " + (Y + 1.4) + " -3.2 -40 22");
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
