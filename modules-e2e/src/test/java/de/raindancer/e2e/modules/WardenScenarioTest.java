package de.raindancer.e2e.modules;

import de.raindancer.e2e.Await;
import de.raindancer.e2e.Bot;
import de.raindancer.e2e.ShownDialog;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.GameMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static de.raindancer.e2e.modules.MiningBots.FLASHES;
import static de.raindancer.e2e.modules.MiningBots.FLOOR;
import static de.raindancer.e2e.modules.MiningBots.PICKAXE;
import static de.raindancer.e2e.modules.MiningBots.baitSeen;
import static de.raindancer.e2e.modules.MiningBots.rock;
import static de.raindancer.e2e.modules.MiningBots.sleep;
import static de.raindancer.e2e.modules.MiningBots.step;
import static org.assertj.core.api.Assertions.assertThat;

/** RainsWarden on a real server: bans, timeouts and mutes, and an x-ray user found, looked at and left alone. */
@Tag("e2e")
class WardenScenarioTest {

    private static final Duration SOON = Duration.ofSeconds(15);

    private static Server start(String name) {
        return Server.start(name, List.of("warden-standalone:RainsWarden-.*"), List.of("Warden is up"));
    }

    private static ShownDialog dialog(Bot bot, Runnable action) {
        int before = bot.dialogsShown();
        action.run();
        return bot.awaitDialog(before, SOON);
    }

    @Test
    @DisplayName("timeout, ban and mute do what they say, and only who asked is told")
    void sanctions() {
        try (Server server = start("warden-sanctions")) {
            Bot ada = server.admin("Ada");
            Bot eve = server.admin("Eve");
            Bot bob = server.player("Bob");
            Bot steve = server.player("Steve");
            eve.forgetChat();
            bob.forgetChat();

            ada.runAndExpect("timeout Steve", "How long?");
            ada.runAndExpect("timeout Steve 10m spam", "Steve is timed out for 10 minutes: spam");
            Await.until("Steve is off the server", SOON, () -> !steve.isOnline());
            assertThat(steve.disconnectReason()).contains("You are timed out").contains("spam").contains("Ends in");
            assertThat(server.paper.bot("Steve").joinRefused()).contains("You are timed out").contains("spam");

            ada.runAndExpect("unban Steve", "Steve can join again.");
            Bot back = server.paper.bot("Steve").join();

            ada.runAndExpect("mute Steve caps", "Steve is muted until somebody lifts it: caps");
            back.forgetChat();
            back.say("can anybody read this");
            back.expectChat("You are muted");
            back.forgetChat();
            back.run("msg Bob or this");
            back.expectChat("You are muted");
            ada.runAndExpect("unmute Steve", "Steve can talk again.");
            back.run("msg Bob now it works");
            bob.expectChat("now it works");
            assertThat(bob.chatText()).noneMatch(line -> line.contains("read this") || line.contains("or this"));

            ada.runAndExpect("ban Ada", "Not to yourself.");
            ada.runAndExpect("ban Eve rivalry", "Eve is protected.");
            bob.run("ban Steve because");
            sleep(1000);
            assertThat(back.isOnline()).as("Bob may not ban").isTrue();

            // The same through the pages.
            ShownDialog page = dialog(ada, () -> ada.run("warden Steve"));
            assertThat(page.text()).contains("Online").contains("Not banned").contains("Not muted");
            dialog(ada, () -> ada.pressDialogButton("Ban", Map.of()));
            dialog(ada, () -> ada.pressDialogButton("Ban Steve", Map.of("reason", "griefing <red>at spawn")));
            ada.expectChat("Steve is banned: griefing <red>at spawn");
            Await.until("Steve is off the server again", SOON, () -> !back.isOnline());
            assertThat(back.disconnectReason()).contains("You are banned").contains("griefing <red>at spawn").contains("does not expire");

            ShownDialog asked = dialog(ada, () -> ada.pressDialogButton("End ban", Map.of()));
            assertThat(asked.text()).contains("Steve can join again at once.");
            dialog(ada, () -> ada.pressDialogButton("End it", Map.of()));
            ada.expectChat("Steve can join again.");
            server.paper.bot("Steve").join();

            for (Bot other : List.of(eve, bob)) {
                assertThat(other.chatText()).as(other.name() + " was told")
                        .noneMatch(line -> line.contains("Steve is ") || line.contains("Steve can ") || line.contains("griefing") || line.contains("spam"));
            }
            assertThat(server.paper.errorsFrom("RainsCore", "RainsWarden")).isEmpty();
        }
    }

    @Test
    @DisplayName("who digs to fake ore is found, nobody is alerted, and the team can go and look")
    void xray() {
        try (Server server = start("warden-xray")) {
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
            Await.until("the x-ray bot is shown fake ore", Duration.ofSeconds(30), () -> baitSeen(xray).size() >= 8);

            int[] here = {96, FLOOR, 10};
            for (int t = 0; t < 110; t++) {
                here = step(honest, here, new int[]{here[0] + (t < 35 ? 1 : 0), FLOOR, here[2] + (t < 35 ? 0 : 1)});
            }
            // Twelve can still end below "almost certainly" when many controls lie on the way; twenty do not.
            int reached = MiningBots.chaseBaits(xray, new int[]{20, FLOOR, 20}, count -> count >= 20);
            System.out.println("baits reached: " + reached);
            assertThat(reached).as("the x-ray bot reached its baits").isGreaterThanOrEqualTo(14);
            sleep(500);
            assertThat(FLASHES.stream().filter(MiningBots.Flash::happened).toList()).as("fake ore shown next to a block being dug").isEmpty();

            assertThat(ada.chatText()).as("the team is not messaged").noneMatch(line -> line.contains("Xray") || line.contains("x-ray"));
            assertThat(xray.isOnline()).as("nothing happens by itself").isTrue();

            ada.runAndOpen("xray", "X-ray watch");
            Bot.Window list = ada.awaitWindow("X-ray watch");
            System.out.println("x-ray list: " + list.top().values().stream().map(item -> item.name() + " " + item.lore()).toList());
            assertThat(list.top().values()).anyMatch(item -> item.name().contains("Xray") && item.lore().stream().anyMatch(line -> line.contains("Almost certainly x-ray")));
            assertThat(list.top().values()).noneMatch(item -> item.name().contains("Honest")
                    && item.lore().stream().anyMatch(line -> line.contains("Suspicious") || line.contains("Almost")));

            ShownDialog why = dialog(ada, () -> ada.click("Xray"));
            System.out.println("x-ray page: " + why.text());
            assertThat(why.text()).contains("Almost certainly x-ray").contains("Fake ore dug up: ");

            var before = ada.position();
            GameMode was = ada.gameMode();
            ada.forgetEffects();
            ada.pressDialogButton("Go to the latest find", Map.of());
            ada.expectGameMode(GameMode.SPECTATOR);
            ada.expectChat("dug to by Xray");
            Await.until("Ada is in the tunnel", SOON, () -> ada.position().getY() < 0 && ada.position().getX() >= 0 && ada.position().getX() < 144);
            Await.until("the tunnel is drawn", SOON, () -> !ada.particlesSeen().isEmpty());

            ada.runAndExpect("xray back", "You are back where you were.");
            ada.expectGameMode(was);
            Await.until("Ada is back", SOON, () -> ada.position().distance(before) < 1);

            // A find from the list as well, and logging out while away.
            dialog(ada, () -> ada.run("xray Xray"));
            ada.pressDialogButton("All finds", Map.of());
            Bot.Window finds = ada.awaitWindow("Finds");
            int bait = finds.slotNamed("Fake ore").orElseThrow();
            ada.clickSlot(bait);
            ada.expectGameMode(GameMode.SPECTATOR);
            ada.forgetChat();
            ada.rejoin();
            ada.expectChat("You are back where you were.");
            ada.expectGameMode(was);
            Await.until("Ada is back again", SOON, () -> ada.position().distance(before) < 1);

            assertThat(server.paper.errorsFrom("RainsCore", "RainsWarden")).isEmpty();
        }
    }
}
