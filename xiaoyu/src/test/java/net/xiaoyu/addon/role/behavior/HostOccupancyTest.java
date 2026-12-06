package net.xiaoyu.addon.role.behavior;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.behavior.YouhunMechanics;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HostOccupancyTest {

    @BeforeEach
    @AfterEach
    void resetMaps() {
        TaiyuanMechanics.clearHostTrackingForTest();
    }

    @Test
    void preventsCrossRoleOverwriteAndWrongOwnerRelease() {
        UUID host = UUID.randomUUID();
        UUID taiyuan1 = UUID.randomUUID();
        UUID taiyuan2 = UUID.randomUUID();
        UUID youhun = UUID.randomUUID();

        assertTrue(TaiyuanMechanics.tryClaimHost(host, taiyuan1));
        assertEquals(taiyuan1, TaiyuanMechanics.occupierOfHost(host));
        assertTrue(TaiyuanMechanics.isHostOccupied(host, taiyuan2));
        assertFalse(TaiyuanMechanics.isHostOccupied(host, taiyuan1));

        // 另一个太渊或游魂不能覆盖或抢占同一宿主
        assertFalse(TaiyuanMechanics.tryClaimHost(host, taiyuan2));
        assertFalse(YouhunMechanics.tryClaimHold(host, youhun));
        assertEquals(taiyuan1, TaiyuanMechanics.occupierOfHost(host));

        // 错误持有者无法释放原持有者的占用
        assertFalse(TaiyuanMechanics.releaseHost(host, taiyuan2));
        assertFalse(YouhunMechanics.releaseHold(host, taiyuan1));
        assertEquals(taiyuan1, TaiyuanMechanics.occupierOfHost(host));

        // 原持有者释放后，游魂可以原子接管，且反过来也阻止太渊抢占
        assertTrue(TaiyuanMechanics.releaseHost(host, taiyuan1));
        assertNull(TaiyuanMechanics.occupierOfHost(host));
        assertTrue(YouhunMechanics.tryClaimHold(host, youhun));
        assertEquals(youhun, TaiyuanMechanics.occupierOfHost(host));
        assertFalse(TaiyuanMechanics.tryClaimHost(host, taiyuan1));

        assertTrue(YouhunMechanics.releaseHold(host, youhun));
        assertNull(TaiyuanMechanics.occupierOfHost(host));
    }
}
