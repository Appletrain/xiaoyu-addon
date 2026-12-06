package net.xiaoyu.addon.role.state;

import io.wifi.starrailexpress.api.data.RoleDataContext;
import io.wifi.starrailexpress.api.impl.SimpleRoleData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import net.xiaoyu.addon.role.action.HuangThrallSkills;
import net.xiaoyu.addon.role.behavior.InheritedSkills;
/**
 * 倒戈者的角色数据：他继承了哪个职业的能力。
 *
 * <p>为什么不直接给对方加上原职业的技能：阵营与技能表都挂在同一个 {@code SRERole} 对象上
 * （见 {@link InheritedSkills} 的注释），换了角色就必然换掉技能表；
 * 所以「继承」只记一个职业 id，真正的效果由倒戈者自己的 {@link HuangThrallSkills}
 * 通过模仿者表施放 —— 与万法符同一条链路。
 *
 * <p>这个数据要同步：HUD 上「继承之力」那一行需要知道有没有内容，
 * 而且客户端在断线重连后也要能恢复提示。
 */
public class HuangThrallRoleData extends SimpleRoleData {

    private static final String TAG_GRANTED = "GrantedRole";

    /** 继承来的职业 id；null = 还没继承。 */
    @Nullable
    private ResourceLocation grantedRole;

    public HuangThrallRoleData(RoleDataContext context) {
        super(context);
    }

    @Nullable
    public ResourceLocation getGrantedRole() {
        return grantedRole;
    }

    /** 记录继承；只在真的变化时同步（换职业只发生一次，不必每 tick 同步）。 */
    public void grant(ResourceLocation roleId) {
        if (roleId == null || roleId.equals(grantedRole)) {
            return;
        }
        grantedRole = roleId;
        sync();
    }

    public void clearGrant() {
        if (grantedRole != null) {
            grantedRole = null;
            sync();
        }
    }

    @Override
    public void writeToSyncNbt(CompoundTag nbt, HolderLookup.Provider registryLookup) {
        if (grantedRole != null) {
            nbt.putString(TAG_GRANTED, grantedRole.toString());
        }
    }

    @Override
    public void readFromSyncNbt(CompoundTag nbt, HolderLookup.Provider registryLookup) {
        grantedRole = ResourceLocation.tryParse(nbt.getString(TAG_GRANTED));
    }
}
