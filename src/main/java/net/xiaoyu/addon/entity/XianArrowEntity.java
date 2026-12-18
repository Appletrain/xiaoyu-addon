package net.xiaoyu.addon.entity;

import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.api.role.RoleRuntime;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.AddonItems;
import org.joml.Vector3f;

/**
 * 仙弓灵矢（长虹贯日凝唤的箭矢）实体。
 *
 * 只能由**长虹弓**射出（{@link net.xiaoyu.addon.item.ChanghongBowItem} 覆写 createProjectile 才会生成它；
 * 本模组的灵矢物品是普通 Item、不是 ArrowItem，所以原版弓/弩/发射器都不会消耗它）。
 *
 * 行为（用户需求逐条）：
 * <ul>
 * <li><b>双色旋转拖尾</b>：每 tick 沿飞行轴生成两颗相差 π 的粒子（青晶 {@code #7DF3FF} / 赤霞 {@code #C2452E}，
 * 用 {@code DustParticleOptions} 精确取色），绕轴旋转形成螺旋光尘；</li>
 * <li><b>命中触发 3×3×3 范围爆炸</b>：范围内玩家直接**阵亡** —— 走源 Mod 自己的击杀机制
 * {@code GameUtils.killPlayer(victim, true, shooter, deathReason)}（与游侠箭击杀/毒箭击杀同一条路径，
 * 因此误杀平民的反噬、尸体、回放全部由源 Mod 处理）；</li>
 * <li><b>命中玩家 与 命中方块 走的是同一段判定代码</b>：{@code onHitEntity} 与 {@code onHitBlock}
 * 都调用 {@link #detonate} —— 所以「击中玩家」同样会产生 3×3×3 阵亡盒 + 5×5×5 击飞，
 * 唯一区别只在爆心取点（见下）；</li>
 * <li><b>未命中落地也在原地爆炸</b>：{@code onHitBlock} 用同一套爆炸逻辑；</li>
 * <li><b>5×5×5 范围内一律向外击飞两格（含中心）</b>：5×5×5 之内的活体（阵亡盒里的也算）按「背离爆心」的方向
 * {@code knockback(strength, -dirX, -dirZ)}（原版 knockback 的位移方向取负，故传负值即向外）。
 * 用户 2026-09-15 改定：原先只击飞 3×3×3~5×5×5 之间的环带，现在**中心也击飞**；
 * 其中**被灵矢直接命中的那名玩家按「背离射手（长虹仙）」的方向飞出**（见 {@link #detonate} 的击飞段）；</li>
 * <li>爆炸**不破坏方块**（没有调用 {@code level.explode}），只做击杀/击飞 + 视听效果。</li>
 * </ul>
 *
 * <h2>爆心位置（2026-09-15 修 bug：命中玩家却不阵亡）</h2>
 * 爆心取 <b>真实命中点</b> {@code EntityHitResult#getLocation()}，<b>不能</b>用 {@code this.position()}：
 * <pre>
 * AbstractArrow.tick() 的字节码顺序（javap -c，1.21.1 官方映射）:
 *   offset 364~514 : 命中判定（findHitEntity / hitTargetOrDeflectSelf → Projectile.onHit → onHitEntity）
 *   offset 847     : setPos(this.getX() + dx, ...)   &lt;-- 方法**最后**才更新自身坐标
 * </pre>
 * 也就是说命中回调触发时 {@code this.position()} 还是**本 tick 移动前**的坐标；满蓄力长虹弓的箭
 * 每 tick 飞约 3 格，于是爆心可能落在目标身后近 3 格 —— 3×3×3（半径 1.5）判定盒经常框不到目标，
 * 实机现象就是「灵矢打到玩家不造成阵亡」。改用命中点后，爆心必定落在目标身上。
 *
 * <h2>为什么还要自己扫一次玩家命中（2026-09-15 追加的兜底）</h2>
 * 原版 {@code AbstractArrow.tick()} 在找到实体命中后还有一道门（javap 反编译，1.21.1 官方映射）：
 * <pre>
 * if (hit is ENTITY &amp;&amp; target instanceof Player &amp;&amp; owner instanceof Player
 *         &amp;&amp; !((Player) owner).canHarmPlayer((Player) target)) { hit = null; }
 * </pre>
 * 而 {@code ServerPlayer.canHarmPlayer} = {@code isPvpAllowed() &amp;&amp; Player.canHarmPlayer}；后者对
 * 「同一原版计分板队伍且关闭友伤」返回 false。这道门一关，箭会**从玩家身上穿过去**，
 * {@code onHitEntity} 一次都不触发 —— 表现同样是「只能击飞、不能阵亡」（爆心落到了身后的方块）。
 * 本模组的灵矢击杀走的是**源 Mod 自己的击杀系统**（不是原版伤害），所以这里按原版同样的几何
 * （同一条移动线段 + 先做方块裁剪）补扫一次玩家命中，由 {@link #SWEEP_PLAYER_HITS} 控制开关；
 * {@link #detonate} 的 detonated 标志保证正常命中时不会重复爆炸。
 *
 * 死因复用源 Mod 的箭矢死因 {@code GameConstants.DeathReasons.ARROW}（=「被箭射死」/击杀日志显示「箭」），
 * 与用户对毒箭的要求保持一致（"改成原版合适的文案"）。
 *
 * ⚠️ 数值都在本类顶部的常量里，方便微调。
 */
public class XianArrowEntity extends AbstractArrow {

    /** 3×3×3 阵亡判定盒的半边长（1.5 → 边长 3 格） */
    public static final double KILL_BOX_HALF = 1.5D;

    /** 5×5×5 击飞判定盒的半边长（2.5 → 边长 5 格） */
    public static final double KNOCK_BOX_HALF = 2.5D;

    /** 击飞强度（原版 knockback 的 strength；约等于位移格数，2.0 ≈ 两格） */
    public static final double KNOCKBACK_STRENGTH = 2.0D;

    /** 拖尾粒子颜色：青晶（取自长虹弓贴图 #7DF3FF） */
    private static final Vector3f TRAIL_CYAN = new Vector3f(0.49F, 0.95F, 1.00F);

    /** 拖尾粒子颜色：赤霞（取自长虹弓贴图 #C2452E） */
    private static final Vector3f TRAIL_CRIMSON = new Vector3f(0.76F, 0.27F, 0.18F);

    /** 拖尾螺旋半径 */
    private static final double TRAIL_RADIUS = 0.16D;

    /** 拖尾每 tick 旋转角度 */
    private static final double TRAIL_SPIN = 0.55D;

    /** 是否已爆炸（防重入：onHitEntity 与 onHitBlock 都可能被触发一次） */
    private boolean detonated = false;

    /**
     * 是否在每 tick 自己补扫一次「玩家命中」（默认开）。
     *
     * 开的原因见类注释「为什么还要自己扫一次玩家命中」：原版的 PvP/队伍门可能让
     * {@code onHitEntity} 永不触发，那时灵矢就只剩「击飞」而没有阵亡。
     * 想严格只走原版命中判定时，把它改成 false 即可（其余逻辑不变）。
     */
    public static final boolean SWEEP_PLAYER_HITS = true;

    /** 自主扫描时包围盒的外扩量（与原版 AbstractArrow.findHitEntity 的 inflate(1.0) 对齐） */
    private static final double HIT_SWEEP_INFLATE = 1.0D;

    /** 爆炸来源标签（只用于日志：实机定位到底是哪条路径炸的） */
    private static final String SOURCE_HIT_ENTITY = "命中实体";
    private static final String SOURCE_HIT_BLOCK = "命中方块";
    private static final String SOURCE_SWEEP = "自主扫描";

    public XianArrowEntity(EntityType<? extends XianArrowEntity> type, Level level) {
        super(type, level);
        this.pickup = Pickup.DISALLOWED;   // 消耗品：射出后不可拾回
        this.setSoundEvent(SoundEvents.ARROW_HIT);
    }

    public XianArrowEntity(Level level, double x, double y, double z, ItemStack pickup, ItemStack weapon) {
        super(AddonEntities.XIAN_ARROW, x, y, z, level, pickup, weapon);
        this.pickup = Pickup.DISALLOWED;
    }

    public XianArrowEntity(Level level, LivingEntity owner, ItemStack pickup, ItemStack weapon) {
        super(AddonEntities.XIAN_ARROW, owner, level, pickup, weapon);
        this.pickup = Pickup.DISALLOWED;
    }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return new ItemStack(AddonItems.XIAN_ARROW);
    }

    // ---------- 拖尾 ----------

    @Override
    public void tick() {
        // 先补扫一次玩家命中（原版 PvP/队伍门可能吞掉 onHitEntity，见类注释）
        this.sweepPlayerHits();
        super.tick();
        if (this.level().isClientSide || !this.isAlive()) {
            return;
        }
        this.spawnTrail();
    }

    /**
     * 按原版几何补扫一次「本 tick 移动线段」上的玩家命中（仅服务端、仅非大厅）。
     *
     * <p>与 {@code AbstractArrow.tick()} 的差别：只认**玩家**（弓弩/其他生物不在补偿范围内，
     * 它们本来就不过那道门），且排除射手自己（灵矢不击杀自己，与 {@link #detonate} 的击杀循环一致）。
     * 线段先做方块裁剪，避免出现「隔着墙把玩家炸了」。
     */
    private void sweepPlayerHits() {
        if (!SWEEP_PLAYER_HITS || this.detonated || this.level().isClientSide || RoleRuntime.inLobby()) {
            return;
        }
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }
        Vec3 move = this.getDeltaMovement();
        if (move.lengthSqr() < 1.0E-4D) {
            return;
        }
        ServerPlayer shooter = this.getOwner() instanceof ServerPlayer sp ? sp : null;
        Vec3 start = this.position();
        Vec3 end = start.add(move);
        BlockHitResult clip = server.clip(new ClipContext(start, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        Vec3 limit = clip.getType() == HitResult.Type.MISS ? end : clip.getLocation();

        EntityHitResult hit = ProjectileUtil.getEntityHitResult(server, this, start, limit,
                this.getBoundingBox().expandTowards(move).inflate(HIT_SWEEP_INFLATE),
                candidate -> candidate instanceof ServerPlayer target
                        && target.isAlive()
                        && !target.isSpectator()
                        && (shooter == null || !target.getUUID().equals(shooter.getUUID())));
        if (hit != null) {
            this.detonate(hit.getLocation(), SOURCE_SWEEP, hit.getEntity());
        }
    }

    /**
     * 双色旋转拖尾：沿飞行轴构造一组正交基，在垂直于飞行方向的圆上取相差 π 的两点，
     * 每 tick 旋转 {@link #TRAIL_SPIN}，于是两条不同颜色的光尘互相伴旋并留下拖尾。
     */
    private void spawnTrail() {
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }
        Vec3 motion = this.getDeltaMovement();
        if (motion.lengthSqr() < 1.0E-4D) {
            return;
        }
        Vec3 axis = motion.normalize();
        Vec3 reference = Math.abs(axis.y) > 0.99D ? new Vec3(1.0D, 0.0D, 0.0D) : new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 side = axis.cross(reference).normalize();
        Vec3 up = side.cross(axis).normalize();

        double angle = this.tickCount * TRAIL_SPIN;
        ParticleOptions[] colours = {
                new DustParticleOptions(TRAIL_CYAN, 1.0F),
                new DustParticleOptions(TRAIL_CRIMSON, 1.0F)
        };
        for (int i = 0; i < colours.length; i++) {
            double a = angle + i * Math.PI;
            Vec3 offset = side.scale(Math.cos(a) * TRAIL_RADIUS).add(up.scale(Math.sin(a) * TRAIL_RADIUS));
            Vec3 pos = this.position().add(offset);
            server.sendParticles(colours[i], pos.x, pos.y, pos.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
        // 偶尔补一点发光尘埃，让轨迹更"玄妙"
        if (this.tickCount % 3 == 0) {
            server.sendParticles(ParticleTypes.END_ROD,
                    this.getX(), this.getY(), this.getZ(), 1, 0.02D, 0.02D, 0.02D, 0.0D);
        }
    }

    // ---------- 命中 ----------

    @Override
    protected void onHitEntity(EntityHitResult result) {
        // 不调用 super：避免走原版箭矢伤害/插在实体上，改为一击绽放。
        // ⚠️ 爆心必须用命中点：AbstractArrow.tick() 直到方法末尾才 setPos 到本 tick 的落点，
        //    因此在 onHitEntity 里 this.position() 仍是移动前坐标（满蓄力约差 3 格）→ 判定盒框不到目标。
        //    第 3 个参数是被直接命中的实体（它的击飞方向要背离射手，见 detonate）。
        this.detonate(result.getLocation(), SOURCE_HIT_ENTITY, result.getEntity());
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        // 未命中也在原地产生同样的爆炸
        this.detonate(result.getLocation(), SOURCE_HIT_BLOCK, null);
    }

    /**
     * 爆炸：3×3×3 内玩家阵亡（源 Mod 击杀机制），5×5×5 内的活体**一律**向外击飞两格（含中心），不破坏方块。
     *
     * @param center 爆心（命中点 / 落点）
     * @param source 来源标签（命中实体 / 命中方块 / 自主扫描，仅用于日志）
     * @param directHit 被灵矢**直接命中**的实体（命中方块时为 null）；它的击飞方向取「背离射手」
     */
    private void detonate(Vec3 center, String source, Entity directHit) {
        if (this.detonated) {
            return;
        }
        this.detonated = true;

        if (!(this.level() instanceof ServerLevel server)) {
            this.discard();
            return;
        }

        ServerPlayer shooter = this.getOwner() instanceof ServerPlayer sp ? sp : null;

        // ① 3×3×3：直接阵亡
        AABB killBox = AABB.ofSize(center, KILL_BOX_HALF * 2.0D, KILL_BOX_HALF * 2.0D, KILL_BOX_HALF * 2.0D);
        int killed = 0;
        // 安全时间（开局）：弓已经拦了拉弓，这里兜「安全时间前射出、落地时已在安全时间」的箭。
        // 不判死，但保留下面的击飞 —— 击飞不致命，符合「安全时间禁止杀伤」而不是「禁止一切物理交互」。
        boolean safeTime = net.xiaoyu.addon.item.SafeTimeGuard.isBanned(shooter);
        io.wifi.starrailexpress.cca.SREGameWorldComponent arrowGame =
                io.wifi.starrailexpress.cca.SREGameWorldComponent.KEY.get(server);
        boolean gameRunning = arrowGame != null && arrowGame.isRunning();
        for (ServerPlayer victim : server.getEntitiesOfClass(ServerPlayer.class, killBox)) {
            if (!victim.isAlive() || victim.isSpectator()) {
                continue;
            }
            if (shooter != null && victim.getUUID().equals(shooter.getUUID())) {
                continue;   // 不会炸到自己
            }
            // 源 Mod 的击杀机制：误杀反噬 / 尸体 / 回放 / 死因文案全部由它处理
            if (!safeTime && gameRunning) {
                GameUtils.killPlayer(victim, true, shooter, GameConstants.DeathReasons.ARROW);
                killed++;
            }
        }

        // ② 5×5×5 范围内（含阵亡盒）：一律向外击飞两格
        //    用户 2026-09-15 改定：原来是「3×3×3 之外、5×5×5 之内」的环带才击飞，现在中心也击飞。
        //    被 ① 打死的玩家此时已是旁观者，下面的 isSpectator 过滤会自然跳过他们。
        AABB knockBox = AABB.ofSize(center, KNOCK_BOX_HALF * 2.0D, KNOCK_BOX_HALF * 2.0D, KNOCK_BOX_HALF * 2.0D);
        int knocked = 0;
        for (Entity entity : server.getEntitiesOfClass(Entity.class, knockBox)) {
            if (!(entity instanceof LivingEntity living) || !living.isAlive()) {
                continue;
            }
            if (living instanceof ServerPlayer p && (p.isSpectator() || !p.isAlive())) {
                continue;
            }
            // 击飞方向（用户 2026-09-15 定案）：
            //   · 被灵矢**直接命中**的那名玩家 → 「背离射手（长虹仙）」= 顺着箭飞来的方向被推走。
            //     为什么必须特判：爆心现在就在被命中者身上（用的是 EntityHitResult#getLocation），
            //     所以「背离爆心」在这名玩家身上会退化成零向量，掉进下面的兜底 (0,0,1) →
            //     实机表现就是"每次都被推向同一个固定方向"。
            //   · 爆心附近的其他人 → 仍按「背离爆心」（经典爆炸方向）。
            Vec3 dir = living == directHit && shooter != null
                    ? living.position().subtract(shooter.position())
                    : living.position().subtract(center);
            dir = new Vec3(dir.x, 0.0D, dir.z);
            if (dir.lengthSqr() < 1.0E-4D) {
                dir = new Vec3(0.0D, 0.0D, 1.0D);
            }
            dir = dir.normalize();
            // 原版 knockback(strength, x, z) 的位移方向是 (-x, -z)，所以传负值 = 背离爆心向外
            living.knockback(KNOCKBACK_STRENGTH, -dir.x, -dir.z);
            living.hurtMarked = true;
            knocked++;
        }

        // ③ 视听效果（不破坏方块）
        server.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, center.x, center.y, center.z,
                40, 1.2D, 1.2D, 1.2D, 0.02D);
        server.sendParticles(new DustParticleOptions(TRAIL_CYAN, 1.4F), center.x, center.y, center.z,
                24, 1.0D, 1.0D, 1.0D, 0.0D);
        server.sendParticles(new DustParticleOptions(TRAIL_CRIMSON, 1.4F), center.x, center.y, center.z,
                24, 1.0D, 1.0D, 1.0D, 0.0D);
        server.playSound(null, center.x, center.y, center.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.0F, 1.4F);
        server.playSound(null, center.x, center.y, center.z,
                SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.2F);

        XiaoyuAddon.LOGGER.info("[仙弓灵矢] 爆炸: 来源={} 爆心={} 击杀={} 击飞={} 射手={}",
                source, center, killed, knocked, shooter == null ? "无" : shooter.getName().getString());

        this.discard();
    }
}
