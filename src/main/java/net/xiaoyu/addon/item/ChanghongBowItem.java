package net.xiaoyu.addon.item;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import io.wifi.starrailexpress.content.item.api.SREItemProperties.DropRevolverWhenDead;
import net.minecraft.sounds.SoundSource;
import net.xiaoyu.addon.entity.XianArrowEntity;
import net.xiaoyu.addon.sound.AddonSounds;

import java.util.function.Predicate;

/**
 * 长虹弓 —— 长虹仙的专属弓（行为沿用原版弓：拉弓蓄力 / 消耗弹药 / 耐久 / 音效，
 * 但多了一条"弹药决定弹射物实体"的规则）。
 *
 * 弹药与弹射物：
 * <ul>
 * <li><b>仙弓灵矢</b>（{@code xiaoyu:xian_arrow}）→ 生成自定义实体 {@link XianArrowEntity}
 * （双色旋转拖尾 + 命中/落地 3×3×3 阵亡爆炸 + 5×5×5 范围内一律向外击飞，含中心）；</li>
 * <li>毒箭（原版药水箭 + 中毒）与普通箭 → 走 {@code super.createProjectile} 的原版行为
 * （长虹仙毒箭命中时由 {@code WeaponCombatEvents.ARROW_HIT} 接入官方阵亡流程）。</li>
 * </ul>
 *
 * "仙弓灵矢只能由长虹弓射出"是怎么保证的：本模组的灵矢物品是**普通 Item**（不是 {@code ArrowItem}），
 * 所以原版弓/弩的弹药校验不会接受它；只有本类把 {@code getAllSupportedProjectiles()} 覆写成包含灵矢，
 * 它才会被拉弓消耗并生成 {@link XianArrowEntity}。
 *
 * ⚠️ 1.21.1 的弹药勾子是 {@code getAllSupportedProjectiles()} / {@code getSupportedHeldProjectiles()}
 * （没有 {@code getSupportedProjectiles()}，那是别的版本的名字）；弹射物勾子是
 * {@code protected Projectile createProjectile(Level, LivingEntity, ItemStack weapon, ItemStack ammo, boolean isCrit)}。
 */
public class ChanghongBowItem extends BowItem implements DropRevolverWhenDead {

    /** 长虹弓射出音效音量（音效文件已归一化到 -20 LUFS / 峰值 -6 dB） */
    private static final float BOW_SHOT_VOLUME = 0.85F;

    /** 长虹弓可用弹药：仙弓灵矢 / 毒箭 / 原版三种箭 */
    private static final Predicate<ItemStack> AMMO = stack -> !stack.isEmpty()
            && (stack.is(AddonItems.XIAN_ARROW)
            || AddonItems.isPoisonArrow(stack)
            || stack.is(Items.ARROW)
            || stack.is(Items.TIPPED_ARROW)
            || stack.is(Items.SPECTRAL_ARROW));

    public ChanghongBowItem(Properties properties) {
        super(properties);
    }

    @Override
    public Predicate<ItemStack> getAllSupportedProjectiles() {
        return AMMO;
    }

    @Override
    public Predicate<ItemStack> getSupportedHeldProjectiles() {
        return AMMO;
    }

    @Override
    public int getDefaultProjectileRange() {
        return 15;
    }

    /**
     * 安全时间内不许拉弓（2026-11-02 用户要求「一起修」）。
     *
     * <p>原版弓能挡住，是因为官方 {@code addItemCooldowns} 里有 {@code Items.BOW} 这一条；
     * 我们是自己的物品，不在那条名单里，所以得自己判。放在 {@link #use} 是为了客户端也不进入拉弓动作
     * （蓄力条不出现），否则会出现「拉满弓却射不出去」的怪异手感。
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (SafeTimeGuard.isBanned(player)) {
            // fail(...) 而不是 pass：客户端据此不进入「正在使用」状态，蓄力条不会出现
            return InteractionResultHolder.fail(player.getItemInHand(hand));
        }
        return super.use(level, player, hand);
    }

    /** 兜底：拉弓开始时不在安全时间、松手时正好进了安全时间，也不许射出。 */
    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entityLiving, int timeLeft) {
        if (SafeTimeGuard.isBanned(entityLiving)) {
            return;
        }
        super.releaseUsing(stack, level, entityLiving, timeLeft);
    }

    @Override
    protected Projectile createProjectile(Level level, LivingEntity shooter, ItemStack weapon, ItemStack ammo,
            boolean isCrit) {
        if (ammo.is(AddonItems.XIAN_ARROW)) {
            // 射出音效（用户给的 video3；服务端广播：附近玩家都听得见，音量 0.85 不刺耳）
            if (!level.isClientSide) {
                level.playSound(null, shooter.getX(), shooter.getY(), shooter.getZ(),
                        AddonSounds.CHANGHONG_BOW_SHOT, SoundSource.PLAYERS, BOW_SHOT_VOLUME, 1.0F);
            }
            XianArrowEntity arrow = new XianArrowEntity(level, shooter,
                    new ItemStack(AddonItems.XIAN_ARROW), weapon);
            if (isCrit) {
                arrow.setCritArrow(true);
            }
            return arrow;
        }
        return super.createProjectile(level, shooter, weapon, ammo, isCrit);
    }
}
