package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.content.item.api.SREItemProperties.DropRevolverWhenDead;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import io.wifi.starrailexpress.index.TMMItems;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 死亡掉枪兜底：把官方漏掉的「左轮类」物品补掉一次。
 *
 * <h2>为什么需要它</h2>
 * 官方的掉枪写在 {@code org.agmas.noellesroles.init.events.NRDeathEvents} 的
 * {@code OnPlayerDeath} 回调里，用的是
 * {@code SREItemUtils.clearItem(player, 左轮类)} → {@code Inventory#clearOrCountMatchingItems}。
 * 这条路只扫主背包槽位；**副手槽（以及装备栏）不在它的扫描范围里**时，
 * 玩家死亡后手上的枪就不会掉 —— 2026-11-02 用户实测高小弟「死后不掉枪」，
 * 见 {@code README} §11.20f。
 *
 * <p>监听器按注册顺序执行，我们不假设自己一定排在官方后面：
 * <ul>
 *   <li>若官方已清过 → 这里扫不到东西，什么也不做（不会重复掉落）；</li>
 *   <li>若我们先跑 → 自己把枪掉出去并清空槽位，官方随后扫到 0 件，同样不会重复。</li>
 * </ul>
 * 语义与官方一致：{@code TMMItems.REVOLVER} 掉原枪，
 * 实现了 {@link DropRevolverWhenDead} 的武器（长虹弓 / 绯想之剑）掉一把左轮。
 */
public final class GunDropGuard {

    private GunDropGuard() {
    }

    /** 在 {@code AddonEvents.register()} 里调用一次。 */
    public static void register() {
        OnPlayerDeath.EVENT.register((player, reason) -> {
            if (!(player instanceof ServerPlayer sp) || sp.level().isClientSide()) {
                return;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
            if (game == null || !game.isRunning()) {
                return;
            }
            int dropped = sweep(sp);
            if (dropped > 0) {
                XiaoyuAddon.LOGGER.info("[xiaoyu] 掉枪兜底：{} 阵亡时有 {} 件枪械没被官方清掉，已补掉（槽位可能不在主背包）",
                        sp.getGameProfile().getName(), dropped);
            }
        });
    }

    /** 扫一遍主背包 + 副手，把残留的枪械掉出去，返回处理件数。 */
    private static int sweep(ServerPlayer sp) {
        int dropped = 0;
        var inventory = sp.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (dropIfGun(sp, inventory.getItem(i))) {
                inventory.setItem(i, ItemStack.EMPTY);
                dropped++;
            }
        }
        ItemStack offhand = sp.getItemBySlot(EquipmentSlot.OFFHAND);
        if (dropIfGun(sp, offhand)) {
            sp.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            dropped++;
        }
        return dropped;
    }

    private static boolean dropIfGun(ServerPlayer sp, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.is(TMMItems.REVOLVER)) {
            sp.drop(stack.copy(), false);
            return true;
        }
        if (stack.getItem() instanceof DropRevolverWhenDead) {
            // 与官方一致：这类武器死亡时换成一把左轮掉出去，武器本身不留
            sp.drop(TMMItems.REVOLVER.getDefaultInstance(), false);
            return true;
        }
        return false;
    }
}
