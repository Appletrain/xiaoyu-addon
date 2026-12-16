package net.xiaoyu.addon.role.behavior;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BloodRulesTest {
    @Test
    void chargeOnlyForConfirmedRevivalEvenWhenLaterCallbackFails() {
        var balance = new java.util.concurrent.atomic.AtomicInteger(100);
        Runnable failure = () -> { throw new IllegalStateException(); };
        assertFalse(BloodRules.settle(100, balance::addAndGet, failure, () -> false, e -> {}));
        assertEquals(100, balance.get());
        assertFalse(BloodRules.settle(100, balance::addAndGet, () -> {}, () -> false, e -> fail()));
        assertEquals(100, balance.get());
        assertTrue(BloodRules.settle(100, balance::addAndGet, failure, () -> true, e -> {}));
        assertEquals(0, balance.get());
    }

    @AfterEach
    void clear() {
        Traitors.clear();
        Traitors.replaceAll(List.of());
    }

    @Test
    void onlyConfirmedEliminatedSpectatorsOrRestingPlayersQualify() {
        assertTrue(BloodRules.eligible(true, true, true, false));
        assertTrue(BloodRules.eligible(true, true, false, true));
        assertFalse(BloodRules.eligible(false, true, true, false));
        assertFalse(BloodRules.eligible(true, false, true, false));
        assertFalse(BloodRules.eligible(true, false, false, false));
        assertFalse(BloodRules.eligible(true, true, false, false));
    }

    @Test
    void clientAndServerCannotEraseEachOthersRoster() {
        UUID id = UUID.randomUUID();
        UUID caster = UUID.randomUUID();
        var role = ResourceLocation.fromNamespaceAndPath("test", "doctor");
        Traitors.mark(id, caster, role);
        Traitors.mark(id, caster, role);
        assertEquals(1, Traitors.size());
        assertEquals(caster, Traitors.casterOf(id));
        assertEquals(role, Traitors.originalRoleOf(id));
        assertNull(Traitors.casterOf(caster));
        assertNull(Traitors.originalRoleOf(caster));
        assertEquals(Traitors.sorted(), Traitors.snapshot());
        var survivors = List.of(caster, id);
        assertFalse(Traitors.onlyTraitorsAlive(survivors, p -> false, p -> p));
        assertTrue(Traitors.onlyTraitorsAlive(survivors, caster::equals, p -> p));
        assertFalse(Traitors.onlyTraitorsAlive(survivors, p -> true, p -> p));
        assertFalse(Traitors.onClient(id));
        Traitors.replaceAll(Traitors.snapshot());
        Traitors.replaceAll(List.of());
        assertTrue(Traitors.isTraitor(id));
        assertFalse(Traitors.countsForSurvival(true, id));
        assertTrue(Traitors.countsForSurvival(true, caster));
        assertFalse(Traitors.countsForSurvival(false, caster));
        Traitors.replaceAll(Traitors.snapshot());
        Traitors.clear();
        assertTrue(Traitors.onClient(id));
        assertFalse(Traitors.isTraitor(id));
    }
}
