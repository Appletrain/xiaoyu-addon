package net.xiaoyu.addon.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import net.xiaoyu.addon.role.state.JiuhuRoleData;
/**
 * 只用于**渲染**的酒狐狐狸实体（winefox 模型）。
 *
 * <p>做法照搬本工程 {@code AnimalDisguiseRenderer} 的「假实体」范式：客户端为每个酒狐玩家
 * 创建一只**从不加入世界**的这个实体，每帧把玩家的位置/朝向/行走速度复制过去，
 * 再交给 GeckoLib 的 {@code GeoEntityRenderer} 画出来；真正的玩家模型由
 * {@code mixin/client/JiuhuFoxRenderMixin} 取消。
 *
 * <p>为什么是 {@link PathfinderMob} 而不是 {@code Entity}：{@code yBodyRot} / {@code yHeadRot} /
 * {@code hurtTime} 这些字段定义在 {@code LivingEntity} 上；原版 {@code AnimalDisguiseRenderer}
 * 也是靠「原版动物的 Mob 实体」来做这层状态同步的。AI 在构造器里就 {@code setNoAi(true)} 关掉。
 *
 * <h2>动画分工照抄车万女仆</h2>
 * 女仆那边是 {@code GeckoMaidEntity#registerControllers} + {@code AnimationRegister}：
 * <ul>
 *   <li>主控制器：death → sleep → swim → gomoku/joy → boat/chair/sit → swim_stand →
 *       attacked → jump → run → walk → idle（先匹配先赢）</li>
 *   <li>swing / use 控制器在主控制器之后，处理挥手与使用物品</li>
 *   <li>8 个 pre_parallelN + 8 个 parallelN 控制器无条件循环播放同名动画，
 *       <b>它们是「叠加层」</b>：女仆的 AnimationProcessor 会把 {@code parallel_} 开头的控制器
 *       放到最后再叠一次，所以并行层能盖住主层</li>
 * </ul>
 * 我们用官方 GeckoLib 4（没有女仆那套 fork），但控制器是按注册顺序依次写骨骼的，
 * 因此**并行层最后注册**即可得到同样的「盖住主层」效果。
 *
 * <p>winefox 里真正存在的并行动画只有 {@code pre_parallel0}、{@code pre_parallel1}、
 * {@code parallel1} 三条，其余名字模型里没有，注册了也是空转，所以只挂这三条。
 *
 * <p>{@code parallel1} 是 FOX 小狐狸的开关：
 * {@code FOX.scale = (query.health/query.max_health) < 0.2 ? 1 : 0}，即**血量低于 20% 才显形**。
 */
public class JiuhuFoxEntity extends PathfinderMob implements GeoAnimatable {

    /** 动画名（与 {@code assets/xiaoyu/animations/jiuhu_fox.animation.json} 里的键一致）。 */
    public static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");
    public static final RawAnimation WALK = RawAnimation.begin().thenLoop("walk");
    public static final RawAnimation RUN = RawAnimation.begin().thenLoop("run");
    public static final RawAnimation GOMOKU = RawAnimation.begin().thenLoop("gomoku");
    public static final RawAnimation CHAIR = RawAnimation.begin().thenLoop("chair");
    public static final RawAnimation SLEEP = RawAnimation.begin().thenLoop("sleep");
    public static final RawAnimation JUMP = RawAnimation.begin().thenLoop("jump");
    /** 模型没有 `swim`，只有 `swim_stand`（女仆里 `swim` 优先、`swim_stand` 是入水站立）。 */
    public static final RawAnimation SWIM = RawAnimation.begin().thenLoop("swim_stand");
    public static final RawAnimation ATTACKED = RawAnimation.begin().thenPlay("attacked");
    public static final RawAnimation DEATH = RawAnimation.begin().thenPlay("death");
    public static final RawAnimation SWING = RawAnimation.begin().thenPlay("swing_hand");
    public static final RawAnimation USE_MAINHAND = RawAnimation.begin().thenPlay("use_mainhand");
    public static final RawAnimation USE_OFFHAND = RawAnimation.begin().thenPlay("use_offhand");

    /** 并行动画（女仆的「叠加层」）。 */
    public static final RawAnimation PRE_PARALLEL0 = RawAnimation.begin().thenLoop("pre_parallel0");
    public static final RawAnimation PRE_PARALLEL1 = RawAnimation.begin().thenLoop("pre_parallel1");
    public static final RawAnimation PARALLEL1 = RawAnimation.begin().thenLoop("parallel1");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    /** 是否正在下棋（渲染方每帧从 {@code JiuhuRoleData} 写进来）。 */
    private boolean boardPlaced;

    /**
     * 玩家是否正坐在载具上（凳子/沙发/船）。
     *
     * <p>不能直接用 {@link #isPassenger()}：状态机跑在**假实体**上，假实体从来不骑任何东西，
     * {@code isPassenger()} 恒为 false。而坐凳子时玩家的 {@code onGround()} 是 false，
     * 于是会掉进 {@code jump} 分支——用户 2026-11-30 实测「坐下动作和跳起来是同一个动作」就是这个原因。
     */
    private boolean seated;

    /**
     * 玩家是否在水里（渲染方每帧写入）。
     *
     * <p>不能直接用 {@link #isInWater()}：它读的是 {@code wasTouchingWater} 字段，而这个字段只在
     * {@code Entity#baseTick} 里的 {@code updateInWaterStateAndDoFluidPushing} 更新。
     * 假实体从不 tick → 字段永远是 false → 泡在水里（但没在游泳）时会掉进 {@code jump} 分支，
     * 和「坐下被播成 jump」是同一类 bug。用户 2026-11-30 问「其他动作会不会也有这些问题」，这就是第二条。
     */
    private boolean waterFlag;

    /**
     * 第一人称下是不是要藏掉整个脑袋（含头发/耳朵/脸）。
     *
     * <p>第一人称时相机就落在头骨内部，头发会糊满屏幕（小鱼 m03159：「人看不到自己头」）。
     * 只对**本人**的这个假实体生效，别人看你还是完整的。
     */
    private boolean headHidden;

    /** 0 = 没用物品，1 = 主手用，2 = 副手用（渲染方每帧写入）。 */
    private int useHand;

    /** 当前相机到该实体的距离平方（供远距动画采样节流使用，近距保持全帧率）。 */
    private double cameraDistanceSqr;

    /**
     * 属性表：LivingEntity 的构造器会通过 {@code DefaultAttributeRegistry} 取这张表，
     * 没有注册过就会在 {@code AttributeMap} 里空指针（1.21.1 实测崩溃）。
     * 这只实体只是渲染载体，数值无所谓，但必须给。
     */
    public static AttributeSupplier.Builder createFoxAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.3D)
                .add(Attributes.FOLLOW_RANGE, 8.0D);
    }

    public JiuhuFoxEntity(EntityType<? extends JiuhuFoxEntity> type, Level level) {
        super(type, level);
        this.setNoAi(true);          // 假实体没有 AI，位置由渲染方每帧写入
        this.noPhysics = true;
        this.setNoGravity(true);
        this.setInvisible(false);
    }

    public void setBoardPlaced(boolean boardPlaced) {
        this.boardPlaced = boardPlaced;
    }

    public void setSeated(boolean seated) {
        this.seated = seated;
    }

    public void setWaterFlag(boolean inWater) {
        this.waterFlag = inWater;
    }

    public boolean isHeadHidden() {
        return headHidden;
    }

    public void setHeadHidden(boolean headHidden) {
        this.headHidden = headHidden;
    }

    public void setUseHand(int useHand) {
        this.useHand = useHand;
    }

    public double getCameraDistanceSqr() {
        return cameraDistanceSqr;
    }

    public void setCameraDistanceSqr(double cameraDistanceSqr) {
        this.cameraDistanceSqr = cameraDistanceSqr;
    }

    /** 主控制器：顺序与车万女仆 `AnimationRegister` 一致（先匹配先赢）。 */
    private RawAnimation currentAnimation() {
        if (this.isDeadOrDying()) {
            return DEATH;
        }
        if (this.getPose() == Pose.SLEEPING) {
            return SLEEP;
        }
        if (this.isVisuallySwimming()) {
            return SWIM;
        }
        if (this.boardPlaced) {
            return GOMOKU;
        }
        if (this.seated || this.isPassenger()) {
            return CHAIR;
        }
        if (this.waterFlag) {
            return SWIM;
        }
        if (this.hurtTime > 0) {
            return ATTACKED;
        }
        if (!this.onGround() && !this.waterFlag) {
            return JUMP;
        }
        if (this.isSprinting()) {
            return RUN;
        }
        if (this.walkAnimation.speed() > 0.05F) {
            return WALK;
        }
        return IDLE;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // 主层
        controllers.add(new AnimationController<>(this, "main", 2,
                state -> state.setAndContinue(currentAnimation())));

        // 手臂层：女仆里 swing / use 都在 main 之后注册，所以能盖住 main 的手臂动作
        controllers.add(new AnimationController<>(this, "swing", 2, state -> {
            if (this.swinging) {
                return state.setAndContinue(SWING);
            }
            return PlayState.STOP;
        }));
        controllers.add(new AnimationController<>(this, "use", 2, state -> {
            if (this.useHand == 1) {
                return state.setAndContinue(USE_MAINHAND);
            }
            if (this.useHand == 2) {
                return state.setAndContinue(USE_OFFHAND);
            }
            return PlayState.STOP;
        }));

        // 并行层（女仆的叠加层，最后注册 → 最后写骨骼）
        controllers.add(new AnimationController<>(this, "pre_parallel_0_controller", 0,
                state -> state.setAndContinue(PRE_PARALLEL0)));
        controllers.add(new AnimationController<>(this, "pre_parallel_1_controller", 0,
                state -> state.setAndContinue(PRE_PARALLEL1)));
        controllers.add(new AnimationController<>(this, "parallel_1_controller", 0,
                state -> state.setAndContinue(PARALLEL1)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public double getTick(Object animatable) {
        return this.tickCount;
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        // 不落盘
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        // 不落盘
    }
}
