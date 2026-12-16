package net.xiaoyu.addon.mixin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JiuhuExternalDeathMixinTest {

    @Test
    void mapsExternalDeathSourcesToOfficialReasons() {
        assertEquals(JiuhuExternalDeathMixin.DamageCause.KNIFE,
                JiuhuExternalDeathMixin.mapDamageCause("player", true));
        assertEquals(JiuhuExternalDeathMixin.DamageCause.GENERAL_ATTACK,
                JiuhuExternalDeathMixin.mapDamageCause("player", false));
        assertEquals(JiuhuExternalDeathMixin.DamageCause.ARROW,
                JiuhuExternalDeathMixin.mapDamageCause("arrow", false));
        assertEquals(JiuhuExternalDeathMixin.DamageCause.TRIDENT,
                JiuhuExternalDeathMixin.mapDamageCause("trident", false));
        assertEquals(JiuhuExternalDeathMixin.DamageCause.FALL_DAMAGE,
                JiuhuExternalDeathMixin.mapDamageCause("fall", false));
        assertEquals(JiuhuExternalDeathMixin.DamageCause.DROWNED,
                JiuhuExternalDeathMixin.mapDamageCause("drown", false));
        assertEquals(JiuhuExternalDeathMixin.DamageCause.LAVA,
                JiuhuExternalDeathMixin.mapDamageCause("lava", false));
        assertEquals(JiuhuExternalDeathMixin.DamageCause.GENERIC,
                JiuhuExternalDeathMixin.mapDamageCause("unrecognized", false));
    }
}
