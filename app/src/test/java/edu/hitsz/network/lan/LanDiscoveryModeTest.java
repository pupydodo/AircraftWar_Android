package edu.hitsz.network.lan;

import org.junit.Test;

import edu.hitsz.application.Difficulty;

import static edu.hitsz.network.lan.LanDiscovery.Mode.BATTLE;
import static edu.hitsz.network.lan.LanDiscovery.Mode.SPECTATE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public final class LanDiscoveryModeTest {
    @Test
    public void roomListsAreSeparateEvenWithIdenticalNamesAndNoTxtRecord() {
        assertEquals("AW1-HARD-", SPECTATE.prefix(Difficulty.HARD));
        assertEquals("AW3B-HARD-", BATTLE.prefix(Difficulty.HARD));
        for (Difficulty difficulty : Difficulty.values()) {
            String name = "夜航-小队 (2)";
            String host = SPECTATE.prefix(difficulty) + name;
            String duel = BATTLE.prefix(difficulty) + name;
            assertNull(BATTLE.parse(host, null));
            assertNull(SPECTATE.parse(duel, null));
            for (var mode : LanDiscovery.Mode.values()) {
                var room = mode.parse(mode.prefix(difficulty) + name, null);
                assertNotNull(room);
                assertEquals(name, room.name());
                assertEquals(difficulty, room.difficulty());
                assertEquals(mode == BATTLE ? 3 : 1, room.version());
            }
        }
    }

    @Test
    public void ignoresMalformedNamesAndUnsupportedProtocols() {
        for (var mode : LanDiscovery.Mode.values()) {
            assertNull(mode.parse(null, null));
            assertNull(mode.parse("AW2-HARD-房间", null));
            assertNull(mode.parse("AW2B-HARD-房间", null));
            assertNull(mode.parse(mode.prefix(Difficulty.EASY).replace("EASY", "UNKNOWN") + "房间", null));
            assertNull(mode.parse(mode.prefix(Difficulty.NORMAL) + "   ", null));
        }
    }
}
