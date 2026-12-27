package de.raindancer.e2e.modules;

import de.raindancer.e2e.Await;
import de.raindancer.e2e.Bot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What minions must not do: work a neighbour's claim, make items out of nothing, or destroy what they did not grow. */
@Tag("e2e")
class MinionsLimitsScenarioTest {

    private static final Duration WAIT = Duration.ofSeconds(20);
    /** A platform in the sky, away from whatever the seed put at spawn. */
    private static final int X = 8;
    private static final int Y = 120;
    private static final int Z = 8;

    private static boolean passes(Server server, String condition) {
        return server.console("execute if " + condition).contains("passed");
    }

    private static void platform(Server server) {
        Await.ticks(60);
        server.console("forceload add " + (X - 16) + " " + (Z - 16) + " " + (X + 16) + " " + (Z + 16));
        Await.ticks(40);
        server.console("fill " + (X - 8) + " " + (Y - 1) + " " + (Z - 8) + " " + (X + 8) + " " + (Y - 1) + " " + (Z + 8)
                + " stone");
        server.console("gamerule spawn_mobs false");
        server.console("gamerule random_tick_speed 0");
    }

    private static Bot at(Server server, String name, double x, double z) {
        Bot bot = server.player(name);
        server.console("gamemode survival " + name);
        server.console("tp " + name + " " + x + " " + Y + " " + z + " 180 30");
        Await.ticks(20);
        return bot;
    }

    private static void place(Server server, Bot bot, String minion, String title, int x, int z) {
        server.console("give " + bot.name() + " minions:" + minion);
        bot.expectItem(title, item -> item.name().contains(title));
        bot.hold(bot.hotbarSlotOf(item -> item.name().contains(title)));
        bot.forgetChat();
        bot.useOn(x, Y - 1, z);
        bot.expectChat("is at work");
    }

    @Test
    @DisplayName("a shepherd beside a claim leaves the neighbour's sheep, eggs and chest alone, and shop showpieces too")
    void respectsTheNeighbour() {
        try (Server server = Server.start("minions-neighbour", List.of("minions-standalone:RainsMinions-.*",
                "claims-standalone:RainsExtendedClaims-.*"), List.of("Minions is up", "Claims are up"))) {
            platform(server);
            assertThat(server.console("settings set limits.min-area-blocks 1")).contains("is now");

            // ---- Ada claims X-4..X, Z-2..Z+2; her chest is on the edge, right beside where the minion will stand
            Bot ada = at(server, "Ada", X - 1.5, Z + 0.5);
            ada.run("claim new");
            ada.expectChat("Marking out");
            ada.hold(ada.hotbarSlotOf(item -> item.material().toLowerCase().contains("stick")
                    || item.material().toLowerCase().contains("hoe")));
            ada.useOn(X - 4, Y - 1, Z - 2);
            ada.expectChat("Corner");
            ada.useOn(X, Y - 1, Z + 2);
            ada.expectChat("What should it be called?");
            ada.say("meadow");
            ada.expectChat("Claimed");
            server.console("tp Ada " + (X - 7.5) + " " + Y + " " + (Z - 7.5));
            server.console("setblock " + X + " " + Y + " " + Z + " chest");
            String sheep = "{NoAI:1b,Color:0b,Tags:[\"%s\"]}";
            server.console("summon sheep " + (X - 1.5) + " " + Y + " " + (Z + 0.5) + " " + sheep.formatted("adas"));
            server.console("summon item " + (X - 0.5) + " " + Y + " " + (Z + 1.5)
                    + " {Item:{id:\"minecraft:egg\",count:3},Age:-32768s,Tags:[\"adas_egg\"]}");

            // ---- Bo's shepherd stands in the wild one block off, with a sheep of his own and a shop's showpiece near
            server.console("summon sheep " + (X + 3.5) + " " + Y + " " + (Z + 0.5) + " " + sheep.formatted("bos"));
            server.console("summon item " + (X + 2.5) + " " + Y + " " + (Z + 2.5) + " {Item:{id:\"minecraft:leather\","
                    + "count:1},PickupDelay:32767s,Age:-32768s,Tags:[\"showpiece\"]}");
            Bot bo = at(server, "Bo", X + 2.5, Z - 1.5);
            place(server, bo, "shepherd-mythic", "Mythic Shepherd Minion", X + 1, Z);

            Await.until("it shears the sheep on its own side", Duration.ofSeconds(60),
                    () -> passes(server, "entity @e[tag=bos,nbt={Sheared:1b}]"));
            // two more turns, in which it could reach over the border
            Await.ticks(20 * 25);
            assertThat(passes(server, "entity @e[tag=adas,nbt={Sheared:0b}]")).as("Ada's sheep has its wool").isTrue();
            assertThat(passes(server, "entity @e[tag=adas_egg]")).as("Ada's eggs lie where they lay").isTrue();
            assertThat(passes(server, "entity @e[tag=showpiece]")).as("the showpiece is still on show").isTrue();
            assertThat(passes(server, "items block " + X + " " + Y + " " + Z + " container.* #minecraft:wool"))
                    .as("Bo's wool in Ada's chest").isFalse();
            assertThat(server.paper.errorsFrom("RainsCore", "RainsMinions")).isEmpty();
        }
    }

    @Test
    @DisplayName("a minion that slept for hours fills up and stops, it does not pour the rest on the ground")
    void asleepItStopsWhenFull() throws java.io.IOException {
        try (Server server = Server.start("minions-asleep", List.of("minions-standalone:RainsMinions-.*"),
                List.of("Minions is up"))) {
            platform(server);
            server.console("fill " + (X + 1) + " " + (Y - 1) + " " + (Z - 4) + " " + (X + 5) + " " + (Y - 1) + " "
                    + (Z + 4) + " farmland");
            server.console("fill " + (X + 1) + " " + Y + " " + (Z - 4) + " " + (X + 5) + " " + Y + " " + (Z + 4)
                    + " wheat[age=1]");
            Bot ada = at(server, "Ada", X - 1.5, Z + 0.5);
            place(server, ada, "farmer-mythic", "Mythic Farmer Minion", X, Z);

            MinionsScenarioTest.nearlyFull(server, Duration.ofHours(12));
            Await.until("it made up for the time and is full", Duration.ofSeconds(60),
                    () -> passes(server, "entity @e[type=item_display,nbt={item:{components:{\"minecraft:item_model\":"
                            + "\"rainsminions:star_full\"}}}]"));
            Await.ticks(10);
            assertThat(server.console("execute if entity @e[type=item,x=" + X + ",y=" + Y + ",z=" + Z
                    + ",distance=..12]")).as("items lying about").contains("failed");
            assertThat(server.paper.errorsFrom("RainsCore", "RainsMinions")).isEmpty();
        }
    }

    @Test
    @DisplayName("a chest put where the melon was while the minion walks over survives with everything in it")
    void doesNotCutAChest() {
        try (Server server = Server.start("minions-swapped", List.of("minions-standalone:RainsMinions-.*"),
                List.of("Minions is up"))) {
            platform(server);
            int melonX = X + 5;
            Bot ada = at(server, "Ada", X - 1.5, Z + 0.5);
            place(server, ada, "harvester-mythic", "Mythic Harvester Minion", X, Z);
            server.console("setblock " + melonX + " " + (Y - 1) + " " + (Z + 1) + " farmland");
            server.console("setblock " + melonX + " " + Y + " " + Z + " melon");
            server.console("setblock " + melonX + " " + Y + " " + (Z + 1) + " attached_melon_stem[facing=north]");
            Await.until("it sets off for the melon", Duration.ofSeconds(40), () -> !passes(server,
                    "entity @e[type=interaction,x=" + (X + 0.5) + ",y=" + Y + ",z=" + (Z + 0.5) + ",distance=..0.3]"));
            assertThat(passes(server, "block " + melonX + " " + Y + " " + Z + " melon")).as("not there yet").isTrue();
            server.console("setblock " + melonX + " " + Y + " " + Z
                    + " chest{Items:[{Slot:0b,id:\"minecraft:diamond\",count:5}]}");
            Await.ticks(20 * 12);
            assertThat(passes(server, "items block " + melonX + " " + Y + " " + Z + " container.* minecraft:diamond"))
                    .as("the chest and its diamonds").isTrue();
            assertThat(server.paper.errorsFrom("RainsCore", "RainsMinions")).isEmpty();
        }
    }
}
