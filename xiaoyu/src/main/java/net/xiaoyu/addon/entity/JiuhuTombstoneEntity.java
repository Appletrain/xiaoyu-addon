package net.xiaoyu.addon.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.behavior.JiuhuMechanics;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.UUID;

/**
 * 酒狐的墓碑（设计文档 D 段 / m00536「墓碑走 A」）。
 *
 * <p>为什么是**实体**而不是方块：
 * <ul>
 *   <li>不能破坏、不能被推动、不占地方格 —— 方块会被拆/被活塞推/被爆炸炸掉；</li>
 *   <li>死亡点可能悬空、在楼梯上、在水里，方块的碰撞与朝向会带来一堆边界情况；</li>
 *   <li>官方锁相机的 {@code DeathPenaltyComponent#setPenaltyWithCameraLimit} 需要一个
 *       {@link Entity} 作为相机目标，墓碑本身就是实体最省事。</li>
 * </ul>
 *
 * <p>它只存三个字段：墓主（酒狐）、主人（唯一有权右键复活的人）、显示用名字。
 * 是否「能复活」由 {@code JiuhuMechanics#tryRevive} 判，这里不做权限逻辑。
 *
 * <h2>为什么 implements GeoAnimatable</h2>
 * 墓碑模型是车万女仆的 bedrock 几何，用 GeckoLib 的 {@code GeoEntityRenderer} 画；
 * 它没有动画，但 GeckoLib 要求渲染对象是 {@link GeoAnimatable}（控制器注册为空即可）。
 */
public class JiuhuTombstoneEntity extends Entity implements GeoAnimatable {

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);


    private static final String TAG_OWNER = "JhOwner";
    private static final String TAG_MASTER = "JhMaster";
    private static final String TAG_OWNER_NAME = "JhOwnerName";

    private UUID ownerId;
    private UUID masterId;
    private String ownerName = "";

    public JiuhuTombstoneEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    // ---------- 数据 ----------

    private UUID roundId;

    public UUID getRoundId() {
        return roundId;
    }

    public void setRoundId(UUID roundId) {
        this.roundId = roundId;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(UUID ownerId) {
        this.ownerId = ownerId;
    }

    public UUID getMasterId() {
        return masterId;
    }

    public void setMasterId(UUID masterId) {
        this.masterId = masterId;
    }

    public String getOwnerName() {
        return ownerName == null ? "" : ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName == null ? "" : ownerName;
    }

    // ---------- Entity 必需 ----------

    @Override
    protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
        // 没有需要同步的字段：名字/归属都在服务端，客户端只按实体类型画模型
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID(TAG_OWNER)) {
            this.ownerId = tag.getUUID(TAG_OWNER);
        }
        if (tag.hasUUID(TAG_MASTER)) {
            this.masterId = tag.getUUID(TAG_MASTER);
        }
        this.ownerName = tag.getString(TAG_OWNER_NAME);
        this.roundId = tag.hasUUID("Round") ? tag.getUUID("Round") : null;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        if (this.ownerId != null) {
            tag.putUUID(TAG_OWNER, this.ownerId);
        }
        if (this.masterId != null) {
            tag.putUUID(TAG_MASTER, this.masterId);
        }
        tag.putString(TAG_OWNER_NAME, getOwnerName());
        if (roundId != null) {
            tag.putUUID("Round", roundId);
        }
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity serverEntity) {
        return new net.minecraft.network.protocol.game.ClientboundAddEntityPacket(this, serverEntity);
    }

    // ---------- 不能被玩坏的属性 ----------

    @Override
    public boolean isPickable() {
        return true;   // 需要能被右键到（但只有主人右键才有反应，判定在 Mechanics 里）
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;  // 不挡路、不挡视线
    }

    @Override
    public boolean isAttackable() {
        return false;  // 打不掉
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSqr) {
        return distanceSqr < 65536.0D;   // 256 格内都画
    }

    // 注：普通 Entity 的 checkDespawn() 是空实现，所以额外在 tick 里校验所属回合令牌与主人失效标记，
    // 防止跨局/崩溃恢复/重连或主人失踪时的区块重载残留墓碑。
    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide() && this.level() instanceof ServerLevel serverLevel) {
            if (this.tickCount == 1 || this.tickCount % 20 == 0) {
                UUID liveRound = AddonRoundCleanup.roundId(serverLevel);
                if (liveRound == null || !liveRound.equals(this.roundId)
                        || JiuhuMechanics.isTombstoneInvalidated(this.getUUID())) {
                    this.discard();
                }
            }
        }
    }

    // ---------- GeoAnimatable（静态模型，无控制器） ----------

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // 墓碑是静态模型，不注册任何控制器
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    public double getTick(Object animatable) {
        return this.tickCount;
    }
}
