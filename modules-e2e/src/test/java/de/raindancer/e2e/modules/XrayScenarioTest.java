package de.raindancer.e2e.modules;

import de.raindancer.e2e.Await;
import de.raindancer.e2e.Bot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static de.raindancer.e2e.modules.MiningBots.FLASHES;
import static de.raindancer.e2e.modules.MiningBots.FLOOR;
import static de.raindancer.e2e.modules.MiningBots.PICKAXE;
import static de.raindancer.e2e.modules.MiningBots.baitSeen;
import static de.raindancer.e2e.modules.MiningBots.rock;
import static de.raindancer.e2e.modules.MiningBots.sleep;
import static de.raindancer.e2e.modules.MiningBots.step;

/**
 * Bait ores on a real server. One bot behaves like an x-ray client: it reads the ores the server
 * shows only to it — fake ones sealed in rock — and tunnels straight for them. Another digs a plain
 * straight tunnel through the same kind of rock. Only the first is reported.
 *
 * <p>Both dig with a pickaxe that breaks stone at once, and a real client shows the block behind a
 * broken one before the server can answer. So neither may ever dig next to a bait it is still shown —
 * that would flash a fake ore at an honest player.
 */
@Tag("e2e")
class XrayScenarioTest {

    private static boolean xrayReported(Bot staff) {
        return staff.chatText().stream().anyMatch(line -> line.contains("Xray") && line.contains("x-ray"));
    }

    @Test
    @DisplayName("tunnelling straight to bait ores files an x-ray report; an honest tunnel does not")
    void baitCatchesXray() {
        try (Server server = Server.start("xray",
                List.of("moderation-standalone:RainsModeration-.*"), List.of("Moderation is up"))) {
            server.console("forceload add -16 -16 160 112");
            rock(server, 0, 0, 144, 96);
            server.console("fill 20 " + FLOOR + " 20 20 " + (FLOOR + 1) + " 20 minecraft:air");
            server.console("fill 96 " + FLOOR + " 10 96 " + (FLOOR + 1) + " 10 minecraft:air");

            Bot ada = server.admin("Ada");
            Bot xray = server.player("Xray");
            Bot honest = server.player("Honest");
            for (String name : List.of("Xray", "Honest")) {
                server.console("gamemode survival " + name);
                server.console("item replace entity " + name + " weapon.mainhand with " + PICKAXE);
                server.console("effect give " + name + " minecraft:night_vision infinite 0 true");
            }
            server.console("tp Xray 20.5 " + FLOOR + " 20.5");
            server.console("tp Honest 96.5 " + FLOOR + " 10.5");
            ada.forgetChat();

            Await.until("the x-ray bot is shown bait ores", Duration.ofSeconds(30), () -> baitSeen(xray).size() >= 8);

            // The honest bot: a straight two-high tunnel, eastward, blind to everything.
            int[] here = {96, FLOOR, 10};
            for (int t = 0; t < 110; t++) {
                here = step(honest, here, new int[]{here[0] + (t < 35 ? 1 : 0), FLOOR, here[2] + (t < 35 ? 0 : 1)});
            }

            // The x-ray bot: always toward the nearest bait it can see, until enough are reached.
            // Until staff hear of it, not a fixed number of baits: on a loaded machine some moves are refused,
            // so the same number of baits can carry less evidence. The honest bot is still checked below.
            int reached = MiningBots.chaseBaits(xray, new int[]{20, FLOOR, 20}, count -> count >= 10 && xrayReported(ada));
            assertThat(reached).as("the x-ray bot reached its baits").isGreaterThanOrEqualTo(8);
            sleep(500);
            assertThat(FLASHES.stream().filter(MiningBots.Flash::happened).toList()).as("a bait shown next to a block being dug").isEmpty();

            Await.until("staff hear about the x-ray", Duration.ofSeconds(20), () ->
                    ada.chatText().stream().anyMatch(line -> line.contains("Xray") && line.contains("x-ray")));
            assertThat(ada.chatText()).noneMatch(line -> line.contains("Honest") && line.contains("x-ray"));
            assertThat(server.paper.errorsFrom("RainsCore", "RainsModeration")).isEmpty();
        }
    }
}
