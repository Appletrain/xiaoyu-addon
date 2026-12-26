package net.xiaoyu.addon.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证太渊按键分流绝不会接管非太渊旁观者（例如死亡愚者）的共享技能键（G）。
 */
class TaiyuanControlKeysTest {

    @Test
    void nonTaiyuanSpectatorNeverOwnsSharedAbilityKey() {
        assertFalse(TaiyuanControlKeys.shouldOwnAbilityKey(false, false, false, true),
                "非太渊旁观者按 G 时，太渊控制器绝不能抢占共享技能键");
        assertFalse(TaiyuanControlKeys.shouldOwnAbilityKey(false, true, false, true));
        assertFalse(TaiyuanControlKeys.shouldOwnAbilityKey(false, false, true, false));
        assertFalse(TaiyuanControlKeys.shouldOwnAbilityKey(false, false, false, false));
    }

    @Test
    void taiyuanOwnsSharedAbilityKeyOnlyInPossessingRealmOrSpectatorFallback() {
        assertFalse(TaiyuanControlKeys.shouldOwnAbilityKey(true, false, false, false),
                "正常存活态太渊不抢占 G，以便走正常标记技能");
        assertTrue(TaiyuanControlKeys.shouldOwnAbilityKey(true, true, false, true));
        assertTrue(TaiyuanControlKeys.shouldOwnAbilityKey(true, true, false, false));
        assertTrue(TaiyuanControlKeys.shouldOwnAbilityKey(true, false, true, false));
        assertTrue(TaiyuanControlKeys.shouldOwnAbilityKey(true, false, false, true));
    }
}
