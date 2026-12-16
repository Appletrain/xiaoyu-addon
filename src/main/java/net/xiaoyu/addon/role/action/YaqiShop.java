package net.xiaoyu.addon.role.action;

import dev.doctor4t.wathe.util.ShopEntry;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.index.TMMItems;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

import net.xiaoyu.addon.role.behavior.Traitors;
import net.xiaoyu.addon.role.catalog.YaqiRoles;
import net.xiaoyu.addon.role.state.YaqiRoleData;
/**
 * 妖姬的专属商店。
 *
 * <h2>需求（用户 2026-10-16 定案）</h2>
 * 「商店与普通杀手一样，但**无法购买狂暴和手雷**，可以额外购买**妖姬领域**」。
 *
 * <h2>做法</h2>
 * 以源 Mod 的**默认杀手商店**（{@code ShopContent.getDefaultKnifeEntries()}）为基底，
 * 过滤掉：
 * <ul>
 * <li>{@code TMMItems.GRENADE}（手雷）；</li>
 * <li>{@code TMMItems.PSYCHO_MODE}（狂暴模式）。</li>
 * </ul>
 * 然后追加「妖姬领域」（150）。
 *
 * <p>⚠️ 为什么要过滤而不是自己从头列一遍：默认清单里的杀手刀是
 * {@code KillerKnifeShopEntry}（带动态耐久 / 首购半价 / 动态商店逻辑），
 * 自己重建会丢掉那些行为。过滤法能保证「和普通杀手一样」这一半需求是**精确**的。
 *
 * <p>⚠️ 每次调用都返回**新列表**：源 Mod 的 {@code getDefaultKnifeEntries()} 本身返回
 * {@code new ArrayList<>(...)}，但条目对象是共享的；我们只读取、不修改条目本身，
 * 所以不会污染别的角色的商店。
 */
public final class YaqiShop {

    /** 妖姬领域的售价（用户 2026-10-17 定案 150，原 400）。 */
    public static final int DOMAIN_PRICE = 150;

    private YaqiShop() {
    }

    /**
     * 构造妖姬的商店条目列表 —— **SRE 类型**，供 habitrain 的
     * {@code RoleEconomyProfile.entries(...)} 声明使用。
     */
    public static List<io.wifi.starrailexpress.util.ShopEntry> sreEntries() {
        List<io.wifi.starrailexpress.util.ShopEntry> result = new ArrayList<>();

        // ① 默认杀手商店 − 手雷 − 狂暴
        for (io.wifi.starrailexpress.util.ShopEntry entry
                : io.wifi.starrailexpress.game.ShopContent.getDefaultKnifeEntries()) {
            ItemStack stack = entry.stack();
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            if (stack.is(TMMItems.GRENADE) || stack.is(TMMItems.PSYCHO_MODE)) {
                continue;   // 用户要求：不能买手雷与狂暴
            }
            result.add(entry);
        }

        // ② 妖姬领域（150）
        result.add(domainEntry());

        return result;
    }

    /**
     * 构造妖姬的商店条目列表 —— **Wathe 基类型**，供
     * {@code SRERole#getShopEntries()} 重写使用（那个方法签名的返回类型是基类）。
     *
     * <p>直接把 {@link #sreEntries()} 的结果当基类列表返回：{@code List} 是不变的，
     * 所以必须换一个声明类型，不能强转列表本身。列表里每个元素都确实是
     * {@code io.wifi...ShopEntry}（它是基类的子类），所以这样是安全的。
     */
    public static List<ShopEntry> entries() {
        return new ArrayList<>(sreEntries());
    }

    /**
     * 「妖姬领域」商店条目。
     *
     * <p>效果（用户定案）：以妖姬自身为中心 {@link YaqiRoleData#DOMAIN_RADIUS}（18）格内的
     * **好人阵营**玩家获得**缓慢 II**，妖姬自身获得**速度 I**，整体持续
     * {@link YaqiRoleData#DOMAIN_DURATION_TICKS}（20 秒）。
     *
     * <p>用 {@code Items.BARRIER} 当图标（源 Mod 的布袋鬼商店也是用非武器物品当"技能图标"，
     * 例如 {@code Items.BELL} / {@code Items.FERMENTED_SPIDER_EYE}），
     * 避免新增物品注册、也避免和真实道具混淆。
     */
    private static io.wifi.starrailexpress.util.ShopEntry domainEntry() {
        ItemStack icon = new ItemStack(Items.BARRIER);
        icon.set(net.minecraft.core.component.DataComponents.ITEM_NAME,
                Component.translatable("item.xiaoyu.yaoji.domain"));

        return new io.wifi.starrailexpress.util.ShopEntry(icon, DOMAIN_PRICE, ShopEntry.Type.TOOL) {
            @Override
            public boolean onBuy(@NotNull Player player) {
                if (!(player instanceof ServerPlayer caster)) {
                    return false;
                }
                SREGameWorldComponent game = SREGameWorldComponent.KEY.get(caster.level());
                if (game == null || !game.isRunning()) {
                    return false;
                }
                // 只有存活且非休息区的妖姬本人能触发（防止死亡/休息区或共享商店条目触发）
                if (!game.isRole(caster, YaqiRoles.YAQI)
                        || !io.wifi.starrailexpress.game.GameUtils.isPlayerAliveAndSurvival(caster)
                        || com.habitrain.core.api.MatchRestStateApi.isResting(caster)) {
                    return false;
                }
                return applyDomain(caster, game);
            }
        };
    }

    /**
     * 释放妖姬领域：18 格内好人 → 缓慢 II；自身 → 速度 I；均 20 秒。
     *
     * @return 是否成功（只要对局进行中就算成功，即使范围内没有人）
     */
    public static boolean applyDomain(ServerPlayer caster, SREGameWorldComponent game) {
        double radiusSqr = YaqiRoleData.DOMAIN_RADIUS * YaqiRoleData.DOMAIN_RADIUS;
        int affected = 0;

        for (ServerPlayer target : caster.serverLevel().players()) {
            if (target == caster
                    || !io.wifi.starrailexpress.game.GameUtils.isPlayerAliveAndSurvival(target)
                    || com.habitrain.core.api.MatchRestStateApi.isResting(target)) {
                continue;
            }
            if (target.distanceToSqr(caster) > radiusSqr) {
                continue;
            }
            // 「好人阵营玩家」——用源 Mod 自己的阵营判定，不自己造一套
            if (!isInnocent(game, target)) {
                continue;
            }
            target.addEffect(new MobEffectInstance(
                    MobEffects.MOVEMENT_SLOWDOWN,
                    YaqiRoleData.DOMAIN_DURATION_TICKS,
                    1,        // 缓慢 II（amplifier 1）
                    false, false, true));
            affected++;
        }

        // 妖姬自身获得速度 I
        caster.addEffect(new MobEffectInstance(
                MobEffects.MOVEMENT_SPEED,
                YaqiRoleData.DOMAIN_DURATION_TICKS,
                0,            // 速度 I
                false, false, true));

        caster.displayClientMessage(
                Component.translatable("message.xiaoyu.yaoji.domain_cast", affected), true);
        net.xiaoyu.addon.XiaoyuAddon.LOGGER.info("[妖姬领域] 施放: caster={} 影响好人数={}",
                caster.getName().getString(), affected);
        return true;
    }

    /**
     * 目标是否属于「好人阵营」。
     *
     * <p>用源 Mod 的 {@code SRERole#isInnocent()} —— 与胜负判定同一份定义，
     * 不去猜 killer / neutral 的组合。
     */
    private static boolean isInnocent(SREGameWorldComponent game, ServerPlayer target) {
        return game.isInnocent(target) && !Traitors.isTraitor(target);
    }

    /** 便于调试：当前玩家金币是否够买领域。 */
    public static boolean canAffordDomain(ServerPlayer player) {
        return SREPlayerShopComponent.KEY.get(player).balance >= DOMAIN_PRICE;
    }
}
