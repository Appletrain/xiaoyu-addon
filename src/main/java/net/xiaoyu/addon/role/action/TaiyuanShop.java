package net.xiaoyu.addon.role.action;

import io.wifi.starrailexpress.game.KillerKnifeShopEntry;
import io.wifi.starrailexpress.game.ShopContent;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.util.ShopEntry;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.agmas.noellesroles.init.ModItems;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * 太渊上卿的商店。
 *
 * <p>用户 2026-10-20 定案：**在默认杀手商店基础上按这个价改**
 * <pre>
 * 刀            105
 * 黑灯（关灯）   100
 * 左轮手枪       285
 * 烟雾弹          35
 * </pre>
 *
 * <h2>实现要点</h2>
 * <ul>
 * <li><b>刀</b>：默认条目是 {@link KillerKnifeShopEntry}（3 点耐久、可替换耗尽的刀、
 * 首购半价）。不能简单改成普通 {@code ShopEntry}，否则这些行为全丢 ——
 * 所以用它的 {@code (int price)} 构造器重建一个**同类的**条目，只换价格。</li>
 * <li><b>左轮</b>：默认是普通条目，复制一条只改价。</li>
 * <li><b>黑灯 / 烟雾弹</b>：⚠️ 它们**不在**默认杀手商店清单里
 * （默认只有 刀/左轮/手雷/短管霰弹枪/狂暴），所以这里**追加**这两件。</li>
 * <li>其余默认条目（手雷、短管霰弹枪、狂暴）原样保留。</li>
 * </ul>
 */
public final class TaiyuanShop {

    public static final int PRICE_KNIFE = 105;
    public static final int PRICE_BLACKOUT = 100;
    public static final int PRICE_REVOLVER = 285;
    public static final int PRICE_LOCKPICK = 50;

    public static final int PRICE_SMOKE = 35;

    private TaiyuanShop() {
    }

    /**
     * SRE 类型列表，供 habitrain 的 {@code RoleEconomyProfile.entries(...)} 使用。
     *
     * <p>⚠️ 2026-10-20 用户定案：**只保留这 4 件**，不要默认杀手商店里的
     * 手雷 / 短管霰弹枪 / 狂暴。
     */
    public static List<ShopEntry> sreEntries() {
        List<ShopEntry> result = new ArrayList<>();
        // ① 刀（保留 KillerKnifeShopEntry 的耐久/替换/首购半价逻辑，只换价格）
        result.add(new KillerKnifeShopEntry(PRICE_KNIFE));
        // ② 左轮手枪
        result.add(new ShopEntry(TMMItems.REVOLVER.getDefaultInstance(), PRICE_REVOLVER,
                ShopEntry.Type.WEAPON));
        // ③ 黑灯（停电）挪到列表最后（用户 2026-10-24：面板里放最右边顺手）
        // ④ 烟雾弹
        result.add(new ShopEntry(ModItems.SMOKE_GRENADE.getDefaultInstance(), PRICE_SMOKE,
                ShopEntry.Type.WEAPON));
        // ⑤ 开锁器（2026-10-21 用户要求加入，50 金币）
        result.add(new ShopEntry(TMMItems.LOCKPICK.getDefaultInstance(), PRICE_LOCKPICK,
                ShopEntry.Type.TOOL));
        // ⑤ 停电（黑灯）—— 放最后，面板里在最右边
        result.add(new ShopEntry(TMMItems.BLACKOUT.getDefaultInstance(), PRICE_BLACKOUT,
                ShopEntry.Type.TOOL) {
            @Override
            public boolean onBuy(@NotNull Player player) {
                return io.wifi.starrailexpress.cca.SREPlayerShopComponent.useBlackout(player);
            }
        });
        return result;
    }

    /** Wathe 基类型列表，供 {@code SRERole#getShopEntries()} 重写使用。 */
    public static List<dev.doctor4t.wathe.util.ShopEntry> entries() {
        return new ArrayList<>(sreEntries());
    }

    /** 复制一个条目、只换价格，{@code onBuy} 转发给原条目（保留原有购买逻辑）。 */
    private static ShopEntry repriced(ShopEntry original, int price) {
        return new ShopEntry(original.stack(), price, original.type()) {
            @Override
            public boolean onBuy(@NotNull Player player) {
                return original.onBuy(player);
            }
        };
    }
}
