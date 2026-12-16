package net.xiaoyu.addon.event;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ForceDeathContextTest {

    @Test
    void nestedDeathCallsRestoreTheOuterForceFlag() {
        UUID victim = UUID.randomUUID();
        UUID nestedVictim = UUID.randomUUID();

        ForceDeathContext.push(victim, true);
        try {
            assertTrue(ForceDeathContext.isForced(victim));
            assertFalse(ForceDeathContext.isForced(nestedVictim));

            ForceDeathContext.push(victim, false);
            try {
                assertFalse(ForceDeathContext.isForced(victim));
            } finally {
                ForceDeathContext.pop();
            }

            assertTrue(ForceDeathContext.isForced(victim));
        } finally {
            ForceDeathContext.pop();
        }

        assertFalse(ForceDeathContext.isForced(victim));
    }

    @Test
    void aNestedForcedDeathOnlyMarksItsOwnVictim() {
        UUID victim = UUID.randomUUID();
        UUID nestedVictim = UUID.randomUUID();

        ForceDeathContext.push(victim, false);
        try {
            ForceDeathContext.push(nestedVictim, true);
            try {
                assertTrue(ForceDeathContext.isForced(nestedVictim));
                assertFalse(ForceDeathContext.isForced(victim));
            } finally {
                ForceDeathContext.pop();
            }
            assertFalse(ForceDeathContext.isForced(victim));
        } finally {
            ForceDeathContext.pop();
        }
    }
}
