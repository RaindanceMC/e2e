package de.raindancer.e2e.modules;

import de.raindancer.e2e.Await;
import de.raindancer.e2e.Bot;
import de.raindancer.e2e.E2e;
import de.raindancer.e2e.RealClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static de.raindancer.e2e.modules.MiningBots.FLOOR;
import static de.raindancer.e2e.modules.MiningBots.PICKAXE;
import static org.assertj.core.api.Assertions.assertThat;

/** RainsWarden's pages, a find and the screen somebody timed out sees, photographed with the real client. */
@Tag("screenshots")
class WardenScreenshotsTest {

    /** A command run as the viewer, then clicks in the client's window; {@code s12} clicks slot 12 of a chest page. */
    private static final String WALKS = String.join(";", "warden", "warden|s19", "warden Notch", "warden Notch|488,505",
            "warden Notch|792,505", "xray", "xray Xray", "xray Xray|792,505");

    @Test
    @DisplayName("every page as a player sees it")
    void screenshots() {
        try (Server server = Server.start("warden-screenshots", List.of("warden-standalone:RainsWarden-.*"), List.of("Warden is up"))) {
            server.console("forceload add -16 -16 160 112");
            MiningBots.rock(server, 0, 0, 144, 96);
            server.console("fill 20 " + FLOOR + " 20 20 " + (FLOOR + 1) + " 20 minecraft:air");
            Bot notch = server.player("Notch");
            Bot xray = server.player("Xray");
            server.console("gamemode survival Xray");
            server.console("item replace entity Xray weapon.mainhand with " + PICKAXE);
            server.console("tp Xray 20.5 " + FLOOR + " 20.5");
            for (String line : List.of("timeout jeb_ 7d insulting people in chat", "ban Dinnerbone griefing the spawn village",
                    "mute Grumm 1h caps and spam", "mute Notch 10m advertising another server", "unmute Notch")) {
                String who = line.split(" ")[1];
                if (!who.equals("Notch")) {
                    server.player(who);
                }
                server.console(line);
                Await.ticks(10);
            }
            Await.ticks(60);
            MiningBots.chaseBaits(xray, new int[]{20, FLOOR, 20}, count -> count >= 8);

            Path shots = E2e.out().resolve("screenshots");
            List<Path> taken = new ArrayList<>();
            try (RealClient viewer = RealClient.join(server.paper, "Viewer")) {
                viewer.click(484, 408);   // Core's resource pack
                Await.ticks(300);
                server.console("op Viewer");
                Await.ticks(40);
                int walk = 0;
                for (String steps : System.getProperty("warden.walks", WALKS).split(";")) {
                    String[] parts = steps.split("\\|");
                    server.console("e2e as Viewer " + parts[0]);
                    Await.ticks(60);
                    for (int at = 1; at < parts.length; at++) {
                        if (parts[at].startsWith("s")) {
                            server.console("e2e click Viewer " + parts[at].substring(1));
                        } else {
                            String[] xy = parts[at].split(",");
                            viewer.click(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
                        }
                        Await.ticks(60);
                    }
                    taken.add(viewer.screenshot(shots.resolve("warden-" + walk++ + ".png")));
                }
                server.console("e2e as Viewer xray Xray");
                Await.ticks(60);
                viewer.click(488, 505);
                Await.ticks(80);
                taken.add(viewer.screenshot(shots.resolve("warden-find.png")));
                server.console("e2e as Viewer xray back");
                Await.ticks(40);
                server.console("deop Viewer");
                server.console("timeout Viewer 3d taking screenshots at the wrong moment");
                Await.ticks(60);
                taken.add(viewer.screenshot(shots.resolve("warden-timeout.png")));
            }
            assertThat(notch.isOnline()).isTrue();
            assertThat(taken).allSatisfy(path -> assertThat(path).exists());
            assertThat(server.paper.errorsFrom("RainsCore", "RainsWarden")).isEmpty();
        }
    }
}
