package net.xiaoyu.addon.item;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * 「加强版长虹弓」的动态附魔写入与端侧注册表选择辅助类。
 *
 * <p>独立出无静态物品注册副作用的纯工具类，既保证单人模式（内置服务端 + 客户端同 JVM）下
 * 严格隔离双端 {@link HolderLookup.Provider}，也方便单元测试直接验证编码一致性。</p>
 */
public final class ChanghongBowEnchantments {

    /** 加强版长虹弓「力量」等级（用户 2026-09-15 定案） */
    public static final int POWER_LEVEL = 3;

    /** 加强版长虹弓「多重射击」等级 */
    public static final int MULTISHOT_LEVEL = 1;

    /** 加强版长虹弓「冲击」等级（II） */
    public static final int PUNCH_LEVEL = 2;

    private ChanghongBowEnchantments() {
    }

    /**
     * 使用指定的 {@link HolderLookup.Provider} 给目标弓写入「力量 III / 多重射击 I / 冲击 II」。
     *
     * <p>若 {@code registries} 为 null 或不包含附魔注册表，保持物品原样不抛异常。</p>
     */
    public static ItemStack applyPlusBowEnchantments(ItemStack stack, HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty() || registries == null) {
            return stack;
        }
        registries.lookup(Registries.ENCHANTMENT).ifPresent(enchantments -> {
            applyEnchantment(stack, enchantments, Enchantments.POWER, POWER_LEVEL);
            applyEnchantment(stack, enchantments, Enchantments.MULTISHOT, MULTISHOT_LEVEL);
            applyEnchantment(stack, enchantments, Enchantments.PUNCH, PUNCH_LEVEL);
        });
        return stack;
    }

    /**
     * 按当前逻辑端解析附魔注册表来源：
     * <ol>
     * <li>若当前线程正是运行中的服务端主线程（专用服或单人内置服务端），使用服务端注册表；</li>
     * <li>若已注册客户端注册表来源（客户端环境，含单人/多人），非服务端线程一律走客户端来源，
     * 绝不回退到单人内置服务端注册表（否则客户端持有服务端 Holder 会导致发包编码崩溃）；</li>
     * <li>纯服务端环境（无客户端来源，例如专用服非主线程）回退到服务端注册表。</li>
     * </ol>
     */
    static HolderLookup.Provider selectRegistries(
            BooleanSupplier isServerThread,
            Supplier<? extends HolderLookup.Provider> serverSupplier,
            Supplier<? extends HolderLookup.Provider> clientSupplier) {
        if (serverSupplier != null && isServerThread != null && isServerThread.getAsBoolean()) {
            return serverSupplier.get();
        }
        if (clientSupplier != null) {
            return clientSupplier.get();
        }
        if (serverSupplier != null) {
            return serverSupplier.get();
        }
        return null;
    }

    private static void applyEnchantment(ItemStack stack, HolderLookup<Enchantment> enchantments,
            ResourceKey<Enchantment> key, int level) {
        enchantments.get(key).ifPresent(holder -> stack.enchant(holder, level));
    }
}
