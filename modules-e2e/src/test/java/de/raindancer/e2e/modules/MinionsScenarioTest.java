package de.raindancer.e2e.modules;

import de.raindancer.e2e.Await;
import de.raindancer.e2e.Bot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A farmer minion on a real server: placed from /give, it harvests ripe wheat, replants it, and hands it over. */
@Tag("e2e")
class MinionsScenarioTest {

    private static final Duration WAIT = Duration.ofSeconds(20);

    private static boolean said(Bot bot, String text) {
        return bot.chatText().stream().anyMatch(line -> line.contains(text));
    }

    private static boolean harvested(Server server, int x, int y, int z) {
        return server.console("execute unless block " + x + " " + y + " " + z + " wheat[age=7]").contains("passed")
                && server.console("execute if block " + x + " " + y + " " + z + " wheat").contains("passed");
    }

    private static void click(Bot bot, String button) {
        bot.clickSlot(bot.window().orElseThrow().slotNamed(button).orElseThrow(() ->
                new AssertionError("no " + button + " in " + bot.window())));
    }

    /** Whether the minion's hitbox, which walks with it, stands within {@code within} of {@code (x, y, z)}. */
    private static boolean standsAt(Server server, double x, int y, double z, double within) {
        return server.console("execute if entity @e[type=interaction,x=" + x + ",y=" + y + ",z=" + z + ",distance=.."
                + within + "]").contains("passed");
    }

    /** The UUID of the one entity {@code selector} finds, read from its data. */
    private static java.util.UUID uuidOf(Server server, String selector) {
        String said = server.console("data get entity " + selector + " UUID");
        java.util.regex.Matcher ints = java.util.regex.Pattern.compile("\\[I;\\s*(-?\\d+),\\s*(-?\\d+),\\s*(-?\\d+),\\s*(-?\\d+)\\]")
                .matcher(said);
        assertThat(ints.find()).as("a UUID in: " + said).isTrue();
        long[] part = new long[4];
        for (int i = 0; i < 4; i++) {
            part[i] = Long.parseLong(ints.group(i + 1)) & 0xFFFFFFFFL;
        }
        return new java.util.UUID(part[0] << 32 | part[1], part[2] << 32 | part[3]);
    }

    private static String count(Server server, String selector) {
        return server.console("execute if entity " + selector);
    }

    private static boolean holdsWheat(Server server) {
        return server.console("execute if entity @e[type=item_display,nbt={item:{components:{\"minecraft:item_model\":"
                + "\"minecraft:wheat\"}}}]").contains("passed");
    }

    /**
     * A mythic minion holds 27 stacks: its storage is filled to one short of that the way an owner would edit it,
     * {@code /documents export}, change the file, {@code /documents import}, with the server running.
     *
     * @param asleep how long ago it then last worked, as if its chunk had been unloaded since
     */
    static void nearlyFull(Server server, Duration asleep) throws java.io.IOException {
        // /documents answers later, off the main thread: the exported file is what tells
        java.nio.file.Path edit = server.folder().resolve("plugins/RainsCore/edit");
        java.nio.file.Path file = Await.value("minions.yml is saved and exported", Duration.ofSeconds(90), () -> {
            server.console("documents export RainsMinions minions.yml");
            Await.ticks(20);
            if (!java.nio.file.Files.isDirectory(edit)) {
                return null;
            }
            try (var found = java.nio.file.Files.walk(edit)) {
                return found.filter(path -> path.getFileName().toString().equals("minions.yml")
                        && !path.toString().contains("applied")).findFirst().orElse(null);
            } catch (java.io.IOException notYet) {
                return null;
            }
        });
        List<String> kept = new java.util.ArrayList<>();
        boolean inStored = false;
        for (String line : java.nio.file.Files.readAllLines(file)) {
            if (line.equals("    stored:")) {
                inStored = true;
                continue;
            }
            if (inStored && line.startsWith("      ")) {
                continue;
            }
            inStored = false;
            kept.add(line.startsWith("    last-worked:")
                    ? "    last-worked: " + (System.currentTimeMillis() - asleep.toMillis()) : line);
            if (line.startsWith("    last-worked:")) {
                kept.add("    stored:");
                kept.add("      WHEAT_SEEDS: " + (27 * 64 - 1));
            }
        }
        java.nio.file.Files.write(file, kept);
        server.console("documents import");
        Await.until("the minions read the edit", Duration.ofSeconds(20), () -> server.paper.logLines(
                line -> line.contains("minions.yml was edited")).size() > 0);
    }

    @Test
    @DisplayName("full, it takes its harvest back out to the field and sulks there; emptied, it walks home and works on")
    void fullFarmerSulks() throws java.io.IOException {
        try (Server server = Server.start("minions-sulk", List.of("minions-standalone:RainsMinions-.*"),
                List.of("Minions is up"))) {
            Bot ada = server.admin("Ada");
            var at = ada.position();
            int x = (int) Math.floor(at.getX()) + 2;
            int y = (int) Math.floor(at.getY());
            int z = (int) Math.floor(at.getZ());
            server.console("fill " + (x - 1) + " " + (y - 1) + " " + (z - 1) + " " + (x + 4) + " " + (y - 1) + " "
                    + (z + 1) + " stone");
            server.console("fill " + (x - 1) + " " + y + " " + (z - 1) + " " + (x + 4) + " " + (y + 2) + " "
                    + (z + 1) + " air");
            // no chest: what it gets goes into its own storage
            server.console("give Ada minions:farmer-mythic");
            ada.expectItem("a mythic farmer", item -> item.name().contains("Mythic Farmer Minion"));
            ada.hold(ada.hotbarSlotOf(item -> item.name().contains("Mythic Farmer Minion")));
            ada.forgetChat();
            ada.useOn(x, y - 1, z);
            Await.until(() -> "it is at work (heard " + ada.chatText() + ")", WAIT, () -> said(ada, "is at work"));

            // ---- one short of full
            nearlyFull(server, Duration.ZERO);
            Bot back = ada;
            double homeX = x + 0.5;
            double homeZ = z + 0.5;

            // ---- wheat two and three blocks off: one harvest fills it
            for (int dx = 2; dx <= 3; dx++) {
                server.console("setblock " + (x + dx) + " " + (y - 1) + " " + z + " farmland");
                server.console("setblock " + (x + dx) + " " + y + " " + z + " wheat[age=7]");
            }
            Await.until("one plant is harvested", Duration.ofSeconds(30),
                    () -> harvested(server, x + 2, y, z) || harvested(server, x + 3, y, z));

            // ---- it carries that harvest home first (out at the crop with wheat is the ordinary trip, not sulking)
            Await.until("it brings the harvest home", Duration.ofSeconds(30),
                    () -> standsAt(server, homeX, y, homeZ, 0.3) && !holdsWheat(server));

            // ---- full: back out to the field with the wheat in its arms, and it stays there
            Await.until("it walks back out holding its wheat", Duration.ofSeconds(30),
                    () -> !standsAt(server, homeX, y, homeZ, 0.8) && holdsWheat(server));
            Await.ticks(80);
            assertThat(standsAt(server, homeX, y, homeZ, 0.8)).as("still out sulking").isFalse();
            assertThat(holdsWheat(server)).as("still holding its wheat").isTrue();

            // ---- emptied: home it goes
            back.run("minions");
            back.awaitWindow("Your minions");
            Await.ticks(10);
            click(back, "Mythic Farmer Minion");
            back.awaitWindow("Farmer Minion");
            Await.ticks(10);
            back.forgetChat();
            click(back, "Collect");
            Await.until(() -> "collected (heard " + back.chatText() + ")", WAIT, () -> said(back, "Collected"));
            back.closeWindow();
            Await.until("it walks home and puts its wheat away", Duration.ofSeconds(30),
                    () -> standsAt(server, homeX, y, homeZ, 0.3) && !holdsWheat(server));
            assertThat(server.paper.errorsFrom("RainsCore", "RainsMinions")).isEmpty();
        }
    }

    @Test
    @DisplayName("placed, it harvests and replants ripe wheat; collected and picked up from its menu")
    void farmer() {
        try (Server server = Server.start("minions", List.of("minions-standalone:RainsMinions-.*"),
                List.of("Minions is up"))) {
            Bot ada = server.admin("Ada");
            var at = ada.position();
            int x = (int) Math.floor(at.getX()) + 2;
            int y = (int) Math.floor(at.getY());
            int z = (int) Math.floor(at.getZ());
            server.console("fill " + (x - 1) + " " + (y - 1) + " " + (z - 1) + " " + (x + 3) + " " + (y - 1) + " "
                    + (z + 1) + " stone");
            server.console("fill " + (x - 1) + " " + y + " " + (z - 1) + " " + (x + 3) + " " + (y + 2) + " "
                    + (z + 1) + " air");
            for (int dx = 1; dx <= 2; dx++) {
                server.console("setblock " + (x + dx) + " " + (y - 1) + " " + z + " farmland");
                server.console("setblock " + (x + dx) + " " + y + " " + z + " wheat[age=7]");
            }

            // ---- every job at every tier comes out of /give
            server.console("give Ada minions:shepherd-epic");
            ada.expectItem("an epic shepherd", item -> item.name().contains("Epic Shepherd Minion"));
            server.console("give Ada minions:farmer-mythic");
            Bot.Item minion = ada.expectItem("a mythic farmer", item -> item.name().contains("Mythic Farmer Minion"));
            assertThat(minion.lore()).anyMatch(line -> line.contains("every 10 s"));

            // ---- placed on the stone, it stands and starts
            ada.hold(ada.hotbarSlotOf(item -> item.name().contains("Mythic Farmer Minion")));
            ada.forgetChat();
            ada.useOn(x, y - 1, z);
            Await.until(() -> "it is at work (heard " + ada.chatText() + ")", WAIT, () -> said(ada, "is at work"));
            ada.expectNoItem("the placed minion", item -> item.name().contains("Mythic Farmer Minion"));

            // ---- for Bedrock players it also stands there as small armor stands, one per bone, sent to nobody else
            Await.until("its Bedrock stand-ins stand", WAIT, () -> count(server,
                    "@e[type=armor_stand,nbt={Small:1b,Invisible:1b,Marker:1b}]").contains("Count: 9"));
            String head = "@e[type=armor_stand,limit=1,nbt={equipment:{head:{components:{\"minecraft:item_model\":"
                    + "\"rainsminions:farmer_head\"}}}}]";
            assertThat(count(server, head)).as("the head stand wears the farmer's head").contains("passed");
            Await.ticks(20);
            assertThat(ada.sees(uuidOf(server, head))).as("a Java player is never sent a stand-in").isFalse();
            assertThat(ada.sees(uuidOf(server, "@e[type=interaction,limit=1,sort=nearest,x=" + (x + 0.5) + ",y=" + y
                    + ",z=" + (z + 0.5) + "]"))).as("but is sent the minion's hitbox").isTrue();
            Await.until("a stand-in holds the wheat while it carries it", Duration.ofSeconds(30), () -> count(server,
                    "@e[type=armor_stand,nbt={equipment:{mainhand:{id:\"minecraft:wheat\"}}}]").contains("passed"));

            // ---- both ripe plants are harvested and planted again, one every 10 seconds
            Await.until("the wheat is harvested and replanted", Duration.ofSeconds(45),
                    () -> harvested(server, x + 1, y, z) && harvested(server, x + 2, y, z));
            assertThat(server.paper.errorsFrom("RainsCore", "RainsMinions")).isEmpty();

            // ---- its menu: what it holds into the inventory, then the minion itself
            ada.run("minions");
            ada.awaitWindow("Your minions");
            Await.ticks(10);
            click(ada, "Mythic Farmer Minion");
            ada.awaitWindow("Farmer Minion");
            Await.ticks(10);
            ada.forgetChat();
            click(ada, "Collect");
            Await.until(() -> "the harvest is collected (heard " + ada.chatText() + ")", WAIT,
                    () -> said(ada, "Collected"));
            ada.expectItem("the wheat", item -> item.is("wheat"));
            Await.ticks(10);
            ada.forgetChat();
            click(ada, "Pick up");
            Await.until("it is picked up", WAIT, () -> said(ada, "Picked up"));
            ada.expectItem("the minion back", item -> item.name().contains("Mythic Farmer Minion"));
        }
    }
}
