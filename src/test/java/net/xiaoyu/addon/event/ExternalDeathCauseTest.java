package net.xiaoyu.addon.event;

import org.junit.jupiter.api.Test;

import static net.xiaoyu.addon.event.ExternalDeathCause.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ExternalDeathCauseTest {
    @Test
    void onlyPlayerMeleeDependsOnHeldKnife() {
        assertEquals(KNIFE, classify("player", true));
        assertEquals(GENERAL_ATTACK, classify("player", false));
        for (boolean holdingKnife : new boolean[]{false, true}) {
            assertEquals(ARROW, classify("arrow", holdingKnife));
            assertEquals(TRIDENT, classify("trident", holdingKnife));
            assertEquals(FALL_DAMAGE, classify("fall", holdingKnife));
            assertEquals(DROWNED, classify("drown", holdingKnife));
            assertEquals(LAVA, classify("lava", holdingKnife));
            assertEquals(GENERIC, classify("unknown_source", holdingKnife));
            assertEquals(GENERIC, classify("", holdingKnife));
        }
    }
}
