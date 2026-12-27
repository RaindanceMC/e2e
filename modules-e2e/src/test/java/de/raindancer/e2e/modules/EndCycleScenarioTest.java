package de.raindancer.e2e.modules;

import de.raindancer.e2e.Await;
import de.raindancer.e2e.Bot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RainsEndCycle on a real server: the dragon dies and lays its egg; the End is started over by hand; whoever is on
 * the island is sent home, every egg from before is gone (inventory, a chest, a shulker box inside it), builds on
 * the island are gone, a gateway's frame and anything beyond the island stay; then the dragon comes back with its
 * respawn sequence and, beaten again, lays this month's egg although vanilla lays only one per world.
 */
@Tag("e2e")
class EndCycleScenarioTest {

    private static final Duration WAIT = Duration.ofSeconds(20);
    private static final Duration FIGHT = Duration.ofSeconds(150);
    private static final String END = "execute in minecraft:the_end ";

    private static boolean passes(Server server, String test) {
        return server.console("execute " + test).contains("passed");
    }

    private static boolean inEnd(Server server, String test) {
        return server.console(END + test).contains("passed");
    }

    private static boolean dragonAlive(Server server) {
        return passes(server, "if entity @e[type=minecraft:ender_dragon]");
    }

    private static OptionalInt eggOnPortal(Server server) {
        for (int y = 40; y < 100; y++) {
            if (inEnd(server, "if block 0 " + y + " 0 minecraft:dragon_egg")) {
                return OptionalInt.of(y);
            }
        }
        return OptionalInt.empty();
    }

    @Test
    @DisplayName("the End starts over: home, eggs gone, island rebuilt, gateways kept, dragon back with a new egg")
    void monthlyEnd() {
        try (Server server = Server.start("endcycle", List.of("endcycle-standalone:RainsEndCycle-.*"),
                List.of("End Cycle is up"))) {
            server.console("forceload add -16 -16 16 16");
            // A quarter at a time: one command takes at most 256 chunks and says so only in its answer.
            for (String quarter : List.of("-176 -176 -1 -1", "0 -176 176 -1", "-176 0 -1 176", "0 0 176 176")) {
                assertThat(server.console(END + "run forceload add " + quarter)).contains("Marked");
            }
            server.console(END + "run forceload add 288 0 304 16");

            Bot ada = server.admin("Ada");
            server.console("gamemode creative Ada");
            server.console(END + "run tp Ada 10 90 10");
            Await.until("a dragon is there", Duration.ofSeconds(90), () -> dragonAlive(server));

            // ---- the first dragon of the world dies and lays its egg, as in vanilla
            server.console("kill @e[type=minecraft:ender_dragon]");
            Await.until("the first egg is laid", Duration.ofSeconds(40), () -> eggOnPortal(server).isPresent());
            ada.runAndExpect("endcycle status", "has been beaten");

            // ---- eggs from this month, in three places, and things built in and around the island
            server.console("give Ada minecraft:dragon_egg 1");
            server.console("setblock 3 100 3 minecraft:chest");
            server.console("item replace block 3 100 3 container.0 with minecraft:dragon_egg");
            server.console("item replace block 3 100 3 container.1 with minecraft:shulker_box[minecraft:container="
                    + "[{slot:0,item:{id:\"minecraft:dragon_egg\",count:1}},{slot:1,item:{id:\"minecraft:stone\",count:5}}]]");
            server.console(END + "run setblock 20 100 20 minecraft:diamond_block");
            server.console(END + "run setblock 96 75 0 minecraft:gold_block");
            server.console(END + "run setblock 99 75 0 minecraft:gold_block");
            server.console(END + "run setblock 300 100 5 minecraft:emerald_block");
            assertThat(passes(server, "if items entity Ada container.* minecraft:dragon_egg")).isTrue();

            // ---- the reset, by hand
            assertThat(server.console("endcycle reset")).contains("confirm");
            server.console("endcycle reset confirm");
            Await.until("Ada is sent out of the End", WAIT,
                    () -> !server.console("data get entity Ada Dimension").contains("the_end"));
            Await.until("the End has started over", Duration.ofSeconds(240),
                    () -> server.log().contains("The End has started over."));

            assertThat(passes(server, "if items entity Ada container.* minecraft:dragon_egg"))
                    .as("the egg in Ada's inventory is gone").isFalse();
            // Exact paths: the console cuts long NBT short with "...".
            assertThat(passes(server, "if items block 3 100 3 container.* minecraft:dragon_egg"))
                    .as("the egg in the chest is gone").isFalse();
            String box = "data get block 3 100 3 Items[0].components.\"minecraft:container\"";
            assertThat(server.console("data get block 3 100 3 Items[0].id")).as("the shulker box stays")
                    .contains("shulker_box");
            assertThat(server.console(box + "[0].item.id")).as("what else was in the box stays").contains("stone");
            assertThat(server.console(box + "[1]")).as("the egg in the box is gone").doesNotContain("dragon_egg")
                    .doesNotContain("item");
            assertThat(inEnd(server, "if block 20 100 20 minecraft:air")).as("a build on the island").isTrue();
            assertThat(inEnd(server, "if block 99 75 0 minecraft:air")).as("next to a gateway").isTrue();
            assertThat(inEnd(server, "if block 96 75 0 minecraft:gold_block")).as("a gateway's frame").isTrue();
            assertThat(inEnd(server, "if block 300 100 5 minecraft:emerald_block")).as("beyond the island").isTrue();
            assertThat(eggOnPortal(server)).as("last month's egg on the portal").isEmpty();
            assertThat(server.log()).contains("The End's island is rebuilt");
            assertThat(server.console("endcycle status")).contains("month 1");

            // ---- an egg from before turning up later (another plugin's storage) does not stay
            server.console("give Ada minecraft:dragon_egg 1");
            Await.until("an old egg handed back is taken again", WAIT,
                    () -> !passes(server, "if items entity Ada container.* minecraft:dragon_egg"));

            // ---- back in the End: the dragon returns, and beaten it lays this month's egg
            server.console(END + "run tp Ada 10 90 10");
            Await.until("the dragon is back", FIGHT, () -> dragonAlive(server));
            Await.ticks(100);
            server.console("kill @e[type=minecraft:ender_dragon]");
            Await.until("this month's egg is laid", Duration.ofSeconds(40), () -> eggOnPortal(server).isPresent());
            ada.runAndExpect("endcycle status", "has been beaten");

            assertThat(server.paper.errorsFrom("RainsCore", "RainsEndCycle"))
                    .filteredOn(line -> !line.contains("resource pack server could not start"))
                    .filteredOn(line -> !line.contains("ran on the thread running the world")).isEmpty();
        }
    }
}
