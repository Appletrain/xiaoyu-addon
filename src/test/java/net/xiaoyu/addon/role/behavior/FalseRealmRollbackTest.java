package net.xiaoyu.addon.role.behavior;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.xiaoyu.addon.role.behavior.FalseRealmManager;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FalseRealmRollbackTest {

    @Test
    void computeRestoredPlayersExcludesTarotMeetingMembers() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();

        Set<UUID> restored = FalseRealmManager.computeRestoredPlayers(Set.of(a, b, c), Set.of(b));
        assertEquals(Set.of(a, c), restored);

        Set<UUID> emptyWhenAllExcluded = FalseRealmManager.computeRestoredPlayers(Set.of(a, b), Set.of(a, b));
        assertTrue(emptyWhenAllExcluded.isEmpty());
    }

    @Test
    void frameSamePoseAndBinaryLookupBehaveAccurately() {
        FalseRealmManager.Frame base = new FalseRealmManager.Frame(100L, 1.0, 64.0, -2.5, 45.0f, 10.0f);
        assertTrue(base.samePose(1.00001, 64.0, -2.5, 45.05f, 10.02f));
        assertFalse(base.samePose(1.01, 64.0, -2.5, 45.0f, 10.0f));

        List<FalseRealmManager.Frame> track = List.of(
                new FalseRealmManager.Frame(10L, 0, 0, 0, 0, 0),
                new FalseRealmManager.Frame(25L, 5, 0, 0, 0, 0),
                new FalseRealmManager.Frame(40L, 10, 0, 0, 0, 0)
        );
        assertNull(FalseRealmManager.findFrame(List.of(), 20L));
        assertEquals(10L, FalseRealmManager.findFrame(track, 5L).tick());
        FalseRealmManager.Frame at30 = FalseRealmManager.findFrame(track, 30L);
        assertNotNull(at30);
        assertEquals(25L, at30.tick());
        assertEquals(40L, FalseRealmManager.findFrame(track, 99L).tick());
    }

    @Test
    void repairModeCreativeAndExcludedPlayersAreSkippedAtCaptureAndRestore() {
        assertFalse(FalseRealmManager.shouldSkipForFalseRealm(false, false, true));
        assertTrue(FalseRealmManager.shouldSkipForFalseRealm(true, false, true));
        assertTrue(FalseRealmManager.shouldSkipForFalseRealm(false, true, true));
        assertTrue(FalseRealmManager.shouldSkipForFalseRealm(false, false, false));

        assertFalse(FalseRealmManager.shouldSkipAtRestore(false, false));
        assertTrue(FalseRealmManager.shouldSkipAtRestore(true, false));
        assertTrue(FalseRealmManager.shouldSkipAtRestore(false, true));
        assertTrue(FalseRealmManager.shouldSkipAtRestore(true, true));
    }

    @Test
    void spectatorTransitionNeverAppliesToCreativeOrExcludedPlayers() {
        assertTrue(FalseRealmManager.shouldSwitchToSpectator(false, false, false));
        assertFalse(FalseRealmManager.shouldSwitchToSpectator(true, false, false));
        assertFalse(FalseRealmManager.shouldSwitchToSpectator(false, true, false));
        assertFalse(FalseRealmManager.shouldSwitchToSpectator(false, false, true));
        assertFalse(FalseRealmManager.shouldSwitchToSpectator(false, true, true));
    }
}
