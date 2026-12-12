package net.xiaoyu.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.wifi.starrailexpress.api.data.RoleData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.entity.AddonEntities;
import net.xiaoyu.addon.entity.JiuhuFoxEntity;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 酒狐客户端渲染：玩家 → winefox 模型。
 *
 * <p>和 {@link AnimalDisguiseRenderer} 同一套「假实体」套路，区别只是实体类型是我们自己注册的
 * {@link JiuhuFoxEntity}（带 GeckoLib 动画），而不是原版动物。
 *
 * <h2>为什么不用「客户端自己就是酒狐」判断</h2>
 * 这里要画**所有**酒狐玩家（可能同时存在多只，见用户定案），所以按 UUID 查职业，
 * 而不是只看本地玩家。
 *
 * <h2>动画</h2>
 * 状态全部喂给假实体，由 {@link JiuhuFoxEntity#currentAnimation()} 按车万女仆的顺序挑：
 * 死亡/睡觉/游泳/下棋/载具/入水/受击/跳跃/跑/走/待机。
 * 这些原版字段（{@code walkAnimation.speed()}、{@code onGround()}、{@code isSprinting()}、
 * {@code hurtTime}）本来就同步，所以**不需要额外发包**。
 *
 * <p>{@code health} 也要同步：winefox 的 parallel1 用
 * {@code FOX.scale = query.health/query.max_health < 0.2 ? 1 : 0} 控制脚下 FOX 小狐狸，
 * 血量比例不对就永远看不到它。
 */
public final class JiuhuFoxRenderSupport {

    /** 玩家 UUID → 该玩家的假狐狸实体（永不加入世界）。 */
    private static final Map<UUID, JiuhuFoxEntity> FOXES = new HashMap<>();

    /**
     * 「这格棋盘是不是摆着」的每 tick 缓存。
     *
     * <p>棋盘状态是服务端同步过来的 RoleData，变化频率是「几秒一次」级别，却要在每帧的
     * 渲染同步里读。按 tick 缓存一次，把一个 CCA 组件查表摊薄到每帧一次 HashMap 查。
     */
    private static final Map<UUID, Boolean> BOARD_PLACED = new HashMap<>();
    private static long boardCacheTick = Long.MIN_VALUE;

    /** 坐姿补偿：chair 动画 Root 下沉 1 格，凳面抬高后需要补回 0.8 格。 */
    private static final double SEAT_Y_OFFSET = 0.8D;

    private JiuhuFoxRenderSupport() {
    }

    /**
     * 该玩家当前是不是酒狐。
     *
     * <p>判断逻辑统一在 {@link JiuhuRoles#isJiuhuClient(Player)}，这里用**不带早退**的版本：
     * 渲染路径只对屏幕内的玩家每帧调一次，代价可以接受；用带早退的版本反而会因为缓存
     * 晚一个 tick 而让刚变成酒狐的玩家闪一下原版模型。
     */
    public static boolean isJiuhu(AbstractClientPlayer player) {
        if (player == null || !JiuhuClientSupport.isJiuhu(player)) {
            return false;
        }
        if (!io.wifi.starrailexpress.SRE.isLobby && !io.wifi.starrailexpress.client.SREClient.isInLobby) {
            var worldModifiers = org.agmas.harpymodloader.component.WorldModifierComponent.KEY.getNullable(player.level());
            if (worldModifiers != null
                    && worldModifiers.isModifier(player, pro.fazeclan.river.stupid_express.constants.SEModifiers.JEB_)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 每 tick 扫一遍本层玩家，维护 {@link JiuhuRoles#clientHasFox}。
     *
     * <p>这是给「眼高」那个全局热方法用的早退开关：没有酒狐的对局里，
     * 每次 {@code getEyeHeight()} 都只做一次布尔判断。
     */
    public static void tickPresence(Minecraft minecraft) {
        boolean present = false;
        if (minecraft.level != null) {
            java.util.Set<UUID> aliveFoxIds = FOXES.isEmpty() ? null : new java.util.HashSet<>();
            for (Player player : minecraft.level.players()) {
                if (JiuhuClientSupport.isJiuhu(player)) {
                    present = true;
                    if (aliveFoxIds != null) {
                        aliveFoxIds.add(player.getUUID());
                    }
                }
            }
            if (aliveFoxIds != null) {
                FOXES.keySet().removeIf(id -> !aliveFoxIds.contains(id));
            }
        } else {
            FOXES.clear();
        }
        JiuhuRoles.setClientHasFox(present);
    }

    /**
     * 把玩家画成狐狸。
     *
     * @return {@code true} = 已经画过了，调用方应 {@code ci.cancel()} 取消原版玩家模型
     */
    public static boolean render(AbstractClientPlayer player, float yaw, float tickDelta,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        JiuhuFoxEntity fox = getFox(player);
        if (fox == null) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();

        // 第一人称不画头：相机就在头骨里，头发会糊满屏幕。
        // 只对自己隐藏（别人看你还是完整的），等价于原版第一人称不画头（小鱼 m03159）。
        fox.setHeadHidden(player == minecraft.player
                && minecraft.options.getCameraType().isFirstPerson());
        fox.setCameraDistanceSqr(minecraft.getEntityRenderDispatcher().distanceToSqr(player));

        // 假实体不 tick，走路动画与 tickCount 必须由我们喂
        boolean tickChanged = fox.tickCount != player.tickCount;
        if (tickChanged) {
            fox.walkAnimation.update(player.walkAnimation.speed(), 1.0F);
            fox.tickCount = player.tickCount;
        }
        fox.setPos(player.getX(), player.getY(), player.getZ());
        fox.xo = player.xo;
        fox.yo = player.yo;
        fox.zo = player.zo;
        fox.yBodyRot = player.yBodyRot;
        fox.yBodyRotO = player.yBodyRotO;
        fox.setYHeadRot(player.yHeadRot);
        fox.yHeadRotO = player.yHeadRotO;
        fox.setXRot(0.0F);
        fox.xRotO = 0.0F;
        fox.hurtTime = player.hurtTime;

        // 状态机输入：女仆用的就是这几个原版状态，照抄
        fox.setPose(player.getPose());
        fox.setSprinting(player.isSprinting());
        fox.setOnGround(player.onGround());
        fox.setSwimming(player.isSwimming());
        fox.setInvisible(player.isInvisible());
        // 坐凳子/沙发：假实体自己没骑东西，isPassenger() 恒 false，必须显式传
        fox.setSeated(player.isPassenger());
        // 入水：假实体不 tick，wasTouchingWater 永远是 false，必须显式传（否则泡水播 jump）
        fox.setWaterFlag(player.isInWater());

        // 挥手 / 使用物品：女仆的 swing、use 控制器读的就是这两个状态
        fox.swinging = player.swinging;
        fox.setUseHand(!player.isUsingItem() ? 0
                : (player.getUsedItemHand() == InteractionHand.MAIN_HAND ? 1 : 2));

        // 手持物：假实体的装备栏是空的，不把玩家的物品塞进去，JiuhuHeldItemLayer 就没东西可画。
        // 只在物品真的变了才写：LivingEntity#setItemSlot 会走 onEquipItem，每帧无条件写等于
        // 每帧白跑一次装备回调。
        ItemStack mainHand = player.getMainHandItem();
        ItemStack foxMain = fox.getMainHandItem();
        if (foxMain != mainHand && (tickChanged || foxMain.getItem() != mainHand.getItem() || foxMain.getCount() != mainHand.getCount())
                && !ItemStack.matches(foxMain, mainHand)) {
            fox.setItemSlot(EquipmentSlot.MAINHAND, mainHand);
        }
        ItemStack offHand = player.getOffhandItem();
        ItemStack foxOff = fox.getOffhandItem();
        if (foxOff != offHand && (tickChanged || foxOff.getItem() != offHand.getItem() || foxOff.getCount() != offHand.getCount())
                && !ItemStack.matches(foxOff, offHand)) {
            fox.setItemSlot(EquipmentSlot.OFFHAND, offHand);
        }

        // FOX 小狐狸靠血量比例开关（parallel1 里的 molang）
        float ratio = player.getMaxHealth() <= 0.0F ? 1.0F
                : Mth.clamp(player.getHealth() / player.getMaxHealth(), 0.0F, 1.0F);
        fox.setHealth(Math.max(0.01F, fox.getMaxHealth() * ratio));

        // 棋盘状态：每 tick 只查一次 RoleData，摊薄到每帧一次 HashMap 查
        long gameTime = minecraft.level == null ? 0L : minecraft.level.getGameTime();
        if (gameTime != boardCacheTick) {
            boardCacheTick = gameTime;
            BOARD_PLACED.clear();
        }
        Boolean boardPlaced = BOARD_PLACED.get(player.getUUID());
        if (boardPlaced == null) {
            JiuhuRoleData data = RoleData.getNullable(JiuhuRoleData.class, player);
            boardPlaced = data != null && data.isBoardPlaced();
            BOARD_PLACED.put(player.getUUID(), boardPlaced);
        }
        fox.setBoardPlaced(boardPlaced);

        @SuppressWarnings("unchecked")
        EntityRenderer<? super JiuhuFoxEntity> renderer =
                (EntityRenderer<? super JiuhuFoxEntity>) minecraft.getEntityRenderDispatcher().getRenderer(fox);

        // 坐姿：winefox 的 chair 动画把 Root 整体下沉 1 格（position [0,-16,0]），
        // 而 SeatEntity 已经把玩家放在座位高度上，于是模型陷进凳面。实测（用户 2026-11-30）
        // 需要抬回 +0.8 格才正好坐在凳面上。
        boolean seated = player.isPassenger();
        if (seated) {
            poseStack.pushPose();
            poseStack.translate(0.0D, SEAT_Y_OFFSET, 0.0D);
        }
        renderer.render(fox, yaw, tickDelta, poseStack, bufferSource, packedLight);
        if (seated) {
            poseStack.popPose();
        }
        return true;
    }

    /** 取（必要时创建）假狐狸实体；只创建、绝不 {@code addFreshEntity}。 */
    private static JiuhuFoxEntity getFox(AbstractClientPlayer player) {
        JiuhuFoxEntity existing = FOXES.get(player.getUUID());
        if (existing != null && existing.level() == player.level()) {
            return existing;
        }
        Entity created = AddonEntities.JIUHU_FOX.create(player.level());
        if (created == null) {
            return null;
        }
        if (created instanceof JiuhuFoxEntity fox) {
            fox.setSilent(true);
            fox.setInvulnerable(true);
            FOXES.put(player.getUUID(), fox);
            return fox;
        }
        return null;
    }

    /** 断线/换世界时清空，避免残留假实体。 */
    public static void clearAll() {
        FOXES.clear();
        BOARD_PLACED.clear();
        boardCacheTick = Long.MIN_VALUE;
        // 断开后没有"本层玩家"可扫了，直接关掉早退，免得下次进服的第一 tick 里
        // 相机还按上一个服务器的判断走。
        JiuhuRoles.setClientHasFox(false);
    }
}
