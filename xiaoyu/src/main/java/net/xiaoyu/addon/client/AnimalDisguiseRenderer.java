package net.xiaoyu.addon.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.xiaoyu.addon.role.state.AnimalForm;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 妖姬【变形】的客户端渲染器：把被变形的玩家渲染成一只**原版动物**。
 *
 * <h2>做法（照搬源 Mod 皮革噶得的 {@code LeatherPigDisguiseRenderer}）</h2>
 * 每个被变形的玩家，客户端持有一只**不入世界**的假实体（{@code EntityType#create(level)}），
 * 每帧把玩家的位置 / 朝向 / 行走动画复制过去，然后交给**原版那套实体渲染器**绘制。
 * 好处：
 * <ul>
 * <li>完全不注册自定义实体（假实体永远不 {@code addFreshEntity}）；</li>
 * <li>动画、模型、贴图全是原版的，不用自己画；</li>
 * <li>同步只需要一个「谁 + 哪种动物」的包（见 {@code YaqiAnimalSyncPayload}）。</li>
 * </ul>
 *
 * <h2>与皮革噶得的差异</h2>
 * <ul>
 * <li>它固定是猪，这里支持 4 种（鸡/猪/猫/狗），所以按 {@link AnimalForm} 建对应类型；</li>
 * <li>它额外在猪头上叠画玩家皮肤的脸；妖姬需求里没有这一条，所以**不画脸**，
 * 保持"就是一只动物"的效果。</li>
 * </ul>
 *
 * <p>真正的"把玩家模型换掉"由 {@link net.xiaoyu.addon.mixin.client.AnimalDisguiseRenderMixin}
 * 完成（取消 {@code PlayerRenderer.render}）。
 */
public final class AnimalDisguiseRenderer {

    /** 玩家 UUID -> 该玩家的假动物实体。 */
    private static final Map<UUID, Entity> ANIMALS = new HashMap<>();

    /** 玩家 UUID -> 当前物种（用来判断要不要重建实体）。 */
    private static final Map<UUID, AnimalForm> FORMS = new HashMap<>();

    private AnimalDisguiseRenderer() {
    }

    // ---------- 状态同步（由客户端网络接收器调用） ----------

    /** 设置某玩家为某物种（换物种会自动重建假实体）。 */
    public static void set(UUID player, AnimalForm form) {
        AnimalForm current = FORMS.get(player);
        if (current == form) {
            return;
        }
        FORMS.put(player, form);
        ANIMALS.remove(player);   // 强制下次取用时按新物种重建
    }

    /** 解除某玩家的动物形态。 */
    public static void clear(UUID player) {
        FORMS.remove(player);
        ANIMALS.remove(player);
    }

    /** 是否处于动物形态。 */
    public static boolean isAnimal(AbstractClientPlayer player) {
        return player != null && FORMS.containsKey(player.getUUID());
    }

    /** 清空（断线 / 换世界时调用，避免残留）。 */
    public static void clearAll() {
        FORMS.clear();
        ANIMALS.clear();
    }

    // ---------- 渲染 ----------

    /** 当前物种。 */
    public static AnimalForm formOf(UUID player) {
        return FORMS.get(player);
    }

    /**
     * 渲染某玩家对应的动物。
     *
     * @return {@code true} 表示已经渲染成功（调用方应取消原版玩家模型渲染）
     */
    public static boolean render(AbstractClientPlayer player, float yaw, float tickDelta,
            com.mojang.blaze3d.vertex.PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        Entity animal = getAnimal(player);
        if (animal == null) {
            return false;
        }
        if (!(animal instanceof net.minecraft.world.entity.LivingEntity living)) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();

        // 行走动画每 tick 只推进一次；其余状态逐帧复制（与皮革噶得一致）
        if (living.tickCount != player.tickCount) {
            living.walkAnimation.update(player.walkAnimation.speed(), 1.0f);
            living.tickCount = player.tickCount;
        }
        living.setPos(player.getX(), player.getY(), player.getZ());
        living.xo = player.xo;
        living.yo = player.yo;
        living.zo = player.zo;
        living.yBodyRot = player.yBodyRot;
        living.yBodyRotO = player.yBodyRotO;
        living.setYHeadRot(player.yHeadRot);
        living.yHeadRotO = player.yHeadRotO;
        // 俯仰恒为 0：四足模型把头写到 head.xRot，玩家稍微低头就会让头扎进地面
        living.setXRot(0.0F);
        living.xRotO = 0.0F;
        living.setInvisible(player.isInvisible());
        living.hurtTime = player.hurtTime;
        // 动物形态期间不显示自定义名（源 Mod 皮革噶得同样处理）
        living.setCustomName(null);
        living.setCustomNameVisible(false);

        @SuppressWarnings("unchecked")
        EntityRenderer<? super net.minecraft.world.entity.LivingEntity> renderer =
                (EntityRenderer<? super net.minecraft.world.entity.LivingEntity>)
                        minecraft.getEntityRenderDispatcher().getRenderer(living);
        renderer.render(living, yaw, tickDelta, poseStack, bufferSource, packedLight);
        return true;
    }

    /**
     * 取（必要时创建）某玩家的假动物实体。
     *
     * <p>⚠️ 实体只创建、**绝不** {@code addFreshEntity} —— 它不参与任何服务端逻辑，
     * 纯粹是个"渲染用的模型载体"。
     */
    private static Entity getAnimal(AbstractClientPlayer player) {
        AnimalForm form = FORMS.get(player.getUUID());
        if (form == null) {
            return null;
        }
        Entity existing = ANIMALS.get(player.getUUID());
        if (existing != null && existing.level() == player.level()
                && existing.getType() == form.entityType()) {
            return existing;
        }

        Entity created = form.entityType().create(player.level());
        if (created == null) {
            return null;
        }
        if (created instanceof Mob mob) {
            // 假实体不参与 AI；关掉声音，避免它自己叫
            mob.setNoAi(true);
            mob.setSilent(true);
        }
        created.setInvulnerable(true);
        ANIMALS.put(player.getUUID(), created);
        return created;
    }
}
