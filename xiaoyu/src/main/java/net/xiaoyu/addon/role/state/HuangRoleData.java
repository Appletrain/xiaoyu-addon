package net.xiaoyu.addon.role.state;

import io.wifi.starrailexpress.api.data.RoleDataContext;
import io.wifi.starrailexpress.api.impl.SimpleRoleData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.xiaoyu.addon.role.behavior.WanyeBloodMechanic;
/**
 * 荒的角色数据：万业真血已经拉起过谁。
 *
 * <p>用户定案（2026-10-31 追认）「一局能复活尸体两次」按**人数**落地：
 * 一局最多拉起 {@link WanyeBloodMechanic#MAX_BLOOD_TARGETS} 人（每次右键一具尸体算一次）
 * （见 {@link WanyeBloodMechanic}），拉满后技能入口直接拒绝。记录被拉起者是为了：
 * <ol>
 * <li>防止同一个玩家被重复拉起（换职业后再拉起会再发一份商店物品）；</li>
 * <li>回合结束清扫时能确认状态（数据本身随对局重置）。</li>
 * </ol>
 */
public class HuangRoleData extends SimpleRoleData {

    private final Set<UUID> bloodTargets = new HashSet<>();

    public HuangRoleData(RoleDataContext context) {
        super(context);
    }

    public int getBloodUsed() {
        return bloodTargets.size();
    }

    public boolean hasBloodTarget(UUID id) {
        return bloodTargets.contains(id);
    }

    /** 记录一名被拉起者；只有真的新增才同步（低频事件，不必每 tick 同步）。 */
    public void addBloodTarget(UUID id) {
        if (bloodTargets.add(id)) {
            sync();
        }
    }

    public void clearBloodTargets() {
        if (!bloodTargets.isEmpty()) {
            bloodTargets.clear();
            sync();
        }
    }

    @Override
    public void writeToSyncNbt(CompoundTag nbt, HolderLookup.Provider registryLookup) {
        long[] raw = new long[bloodTargets.size() * 2];
        int i = 0;
        for (UUID id : bloodTargets) {
            raw[i++] = id.getMostSignificantBits();
            raw[i++] = id.getLeastSignificantBits();
        }
        nbt.putLongArray("BloodTargets", raw);
    }

    @Override
    public void readFromSyncNbt(CompoundTag nbt, HolderLookup.Provider registryLookup) {
        bloodTargets.clear();
        long[] raw = nbt.getLongArray("BloodTargets");
        for (int i = 0; i + 1 < raw.length; i += 2) {
            bloodTargets.add(new UUID(raw[i], raw[i + 1]));
        }
    }
}
