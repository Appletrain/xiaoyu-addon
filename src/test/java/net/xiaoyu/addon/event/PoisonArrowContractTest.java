package net.xiaoyu.addon.event;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies Changhong Xian registers both poison-arrow permission and hit-kill hooks on SRE.
 */
class PoisonArrowContractTest {

    @Test
    void addonEventsRegistersChanghongXianPoisonArrowPermissionAndHitKill() throws IOException {
        String source = Files.readString(Path.of("src/main/java/net/xiaoyu/addon/event/AddonEvents.java"));
        assertTrue(source.contains("WeaponCombatEvents.ALLOW_POISON_ARROW.register"),
                "AddonEvents must register Changhong Xian on WeaponCombatEvents.ALLOW_POISON_ARROW");
        assertTrue(source.contains("WeaponCombatEvents.ARROW_HIT.register"),
                "AddonEvents must register Changhong Xian on WeaponCombatEvents.ARROW_HIT");
        assertTrue(source.contains("AddonRoles.CHANGHONG_XIAN"),
                "Poison arrow hooks must scope authorization to AddonRoles.CHANGHONG_XIAN");
    }
}
