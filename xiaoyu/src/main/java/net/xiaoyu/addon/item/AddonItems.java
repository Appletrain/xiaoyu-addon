package net.xiaoyu.addon.item;

import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantments;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 附属模组物品注册中心。
 *
 * 说明（对齐源 Mod 的 CreateExtention.md / 角色开发指南.md）：
 * - 物品注册：Registry.register(BuiltInRegistries.ITEM, id, item)（源 Mod 的 SREItems.registerItem 同构）；
 * - 创造模式物品栏：附属 Mod 自建分类，不复用源 Mod 的分类（FabricItemGroup.builder）；
 * - 新物品必须补描述键 item.xiaoyu.<id>.desc（第 4 批统一补语言文件）。
 *
 * ⚠️ 长虹弓当前是「占位实现」：原版 BowItem（蓄力、消耗箭矢）。第 3 批换成 ChanghongBowItem。
 */
public final class AddonItems {

    /** 附属 Mod 的创造模式物品栏分类：xiaoyu:changhong_tab */
    public static final ResourceKey<CreativeModeTab> CHANGHONG_TAB_KEY =
            ResourceKey.create(Registries.CREATIVE_MODE_TAB, XiaoyuAddon.id("changhong_tab"));

    /** 毒箭的物品名翻译键（源 Mod 用的是 item.poison_arrow.name，我们用自己的键避免耦合） */
    public static final String POISON_ARROW_NAME_KEY = "item.xiaoyu.poison_arrow";

    /** 注册表：path -> Item，供创造栏批量塞入与后续查询 */
    private static final Map<String, Item> ITEMS = new LinkedHashMap<>();

    /**
     * 当前运行中的服务端实例（专用服或单人内置服务端），在 SERVER_STARTING/SERVER_STARTED 登记、
     * SERVER_STOPPED 清理。与客户端注册表来源严格分离，避免单人模式下内置服务端覆盖客户端来源。
     */
    private static volatile MinecraftServer ACTIVE_SERVER;

    /**
     * 客户端注册表来源（仅在客户端 CLIENT_STARTED 登记一次）。
     * 1.21 的附魔是**动态注册表**（{@link Enchantments#POWER} 只是个 ResourceKey），
     * 创造栏直接使用上下文的 {@code entries.getContext().holders()}；
     * 商店展示等无显式上下文场景则按当前逻辑端严格区分服务端与客户端来源，
     * 避免单人世界同 JVM 下拿错注册表的 Holder 导致发包编码失败。
     */
    private static volatile Supplier<HolderLookup.Provider> CLIENT_REGISTRY_SUPPLIER;

    /**
     * 长虹弓 —— 长虹仙的初始物品。耐久 382 = 原版弓（与移植来源 mod 一致）。
     * 用自定义 {@link ChanghongBowItem}：弹药为仙弓灵矢时生成自定义灵矢实体（爆炸/拖尾），
     * 其余弹药（毒箭/普通箭）走原版弓行为。
     */
    public static final Item CHANGHONG_BOW = register("changhong_bow",
            new ChanghongBowItem(new Item.Properties().stacksTo(1).durability(382)));

    /** 仙弓灵矢 —— 长虹弓射出的箭（自定义实体在第 3b 批注册） */
    public static final Item XIAN_ARROW = register("xian_arrow",
            new Item(new Item.Properties().stacksTo(16)));

    /** 加强版长虹弓「力量」等级（用户 2026-09-15 定案） */
    public static final int PLUS_BOW_POWER_LEVEL = ChanghongBowEnchantments.POWER_LEVEL;

    /** 加强版长虹弓「多重射击」等级 */
    public static final int PLUS_BOW_MULTISHOT_LEVEL = ChanghongBowEnchantments.MULTISHOT_LEVEL;

    /** 加强版长虹弓「冲击」等级（II） */
    public static final int PLUS_BOW_PUNCH_LEVEL = ChanghongBowEnchantments.PUNCH_LEVEL;

    /**
     * 加强版长虹弓 —— 长虹仙商店 600 金币的升级武器（用户 2026-09-15 定案，名字就叫「加强版」）。
     *
     * 与长虹弓**完全同一个类、同一套数值**（耐久 382、单堆叠、同样只由本类把灵矢当弹药）。
     * 差别只有附魔与商店条目；模型复用 {@code assets/xiaoyu/models/item/changhong_bow_plus.json}
     * （base 模型的完整拷贝 → 同一张贴图、同一套拉弓/朝向 overrides）。
     */
    public static final Item CHANGHONG_BOW_PLUS = register("changhong_bow_plus",
            new ChanghongBowItem(new Item.Properties().stacksTo(1).durability(382)));

    /**
     * 角色概率生成修改终端 —— 右键打开「角色刷新概率」配置界面（2026-10-26 用户需求）。
     *
     * 做成物品而不是命令/快捷键，是为了让别人不会误触：物品只能由管理员拿在手上右键，
     * 而且服务端会再验一次 habitrain_core 的 menu gate（见 {@link DispatchTerminalItem}）。
     * 注册名沿用首次发布的 `dispatch_terminal`（改 registry id 会让已经发出去的物品变空气）。
     */
    public static final Item DISPATCH_TERMINAL = register("dispatch_terminal",
            new DispatchTerminalItem(new Item.Properties().stacksTo(1)));

    /**
     * 三真剑 —— 高小弟（`xiaoyu:gao_xiaodi`）的开局武器，机制同官方「绯想之剑」
     * （左键命中即判死 + 枪械同款冷却），见 {@link SanzhenSwordItem}。
     *
     * <p>模型/贴图来自用户 2026-10-31 提供的 Blockbench 工程（`三真剑1.png`，64×64）。
     */
    public static final Item SANZHEN_SWORD = register("sanzhen_sword",
            new SanzhenSwordItem(new Item.Properties().stacksTo(1)));

    /**
     * 万法符（空白符）—— 高小弟商店 150 金币，最多同持 3 张（第 4 张起才会“堆叠”，
     * 所以 stacksTo 直接给 3 就等于硬上限）。右键活着的平民/警长复制其技能。
     */
    public static final Item WANFA_TALISMAN = register("wanfa_talisman",
            new WanfaTalismanItem(new Item.Properties().stacksTo(WanfaTalismanItem.MAX_STACK)));

    /**
     * 万法符（已复制）—— 每张符各自带一条技能与复制对象，**不可堆叠**（用户定案），
     * 用一次就消失。tooltip 里写明复制了谁、什么职业。
     */
    public static final Item WANFA_TALISMAN_COPIED = register("wanfa_talisman_copied",
            new WanfaTalismanCopiedItem(new Item.Properties().stacksTo(1)));

    /**
     * 酒狐蛋糕（设计 §8）：Lv5 发给酒狐，谁右键使用谁变成一只新酒狐。
     * 物品模型直接用原版蛋糕贴图（用户定案），不新增贴图资源。
     */
    public static final Item JIUHU_CAKE = register("jiuhu_cake",
            new JiuhuCakeItem(new Item.Properties().stacksTo(16)));

    private AddonItems() {
    }

    /** 在主入口 onInitialize() 里调用。 */
    public static void register() {
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, CHANGHONG_TAB_KEY,
                FabricItemGroup.builder()
                        .title(Component.translatable("item_group.xiaoyu.changhong_tab"))
                        .icon(() -> new ItemStack(CHANGHONG_BOW)) // 长虹弓模型已移植（assets/xiaoyu/models/item/changhong_bow*.json）
                        .build());

        ItemGroupEvents.modifyEntriesEvent(CHANGHONG_TAB_KEY).register(entries -> {
            HolderLookup.Provider holders = entries.getContext() == null ? null : entries.getContext().holders();
            for (Item item : ITEMS.values()) {
                if (item == CHANGHONG_BOW_PLUS) {
                    // 加强版在创造栏里也带附魔，否则「加强版」看起来和普通长虹弓一模一样。
                    // 直接使用创造栏上下文的 HolderLookup.Provider，保证与客户端发包编码器同一份注册表。
                    entries.accept(holders != null ? changhongBowPlus(holders) : changhongBowPlus());
                } else {
                    entries.accept(item);
                }
            }
        });

        // 角色概率生成修改终端单独进原版「管理员用品」栏（CreativeModeTabs.OP_BLOCKS）：
        // 官方 SREItems/ModItems 的管理类物品都是这么放的（extraGroups 里塞 OP_BLOCKS），
        // 这样管理员不用先切到本模组自己的栏位去找。普通玩家看不到这一栏，天然防误触。
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.OP_BLOCKS).register(entries ->
                entries.accept(DISPATCH_TERMINAL));

        XiaoyuAddon.LOGGER.info("[xiaoyu] 物品注册完成: {}", ITEMS.keySet());
    }

    /**
     * 「普通毒箭」——与源 Mod 游侠/猎人商店卖的完全同一种：
     * 原版药水箭 + 中毒效果 + 名称替换 + 单根堆叠。
     * 源 Mod 就是这么构造的（RoleShopHandler.java:2404-2407 游侠商店 / :917-920 猎人商店），
     * 本模组沿用同一构造方式，保证命中后的中毒行为与原版/源 Mod 一致。
     */
    public static ItemStack poisonArrow() {
        ItemStack stack = Items.TIPPED_ARROW.getDefaultInstance();
        stack.set(DataComponents.ITEM_NAME, Component.translatable(POISON_ARROW_NAME_KEY));
        stack.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.POISON));
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        return stack;
    }

    /** 判断一根箭是不是「毒箭」（用来触发长虹仙的毒箭击杀）。 */
    public static boolean isPoisonArrow(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Items.TIPPED_ARROW)) {
            return false;
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) {
            return false;
        }
        return contents.potion().map(potion -> potion.is(Potions.POISON)).orElse(false);
    }

    /**
     * 造一把「加强版长虹弓」：力量 III + 多重射击 I + 冲击 II。
     *
     * 附魔写法照**源 Mod 自己的猎人弓**（{@code HunterBowMixin.java:67-68}）：1.21 的附魔是动态注册表，
     * 必须先从 RegistryAccess 取到 {@code Holder<Enchantment>} 才能用 {@code ItemStack#enchant} 写进去。
     *
     * ⚠️ 原版事实（决定了这三条附魔各自真实生效的位置，别误判为"没生效"）：
     * <ul>
     * <li><b>力量 III</b>（Power）：只加**原版箭矢伤害**（普通箭 / 毒箭）；灵矢的阵亡走源 Mod 击杀链路，不看伤害；</li>
     * <li><b>冲击 II</b>（Punch）：只管**原版箭矢命中后的击退**；灵矢的 5×5×5 击飞是本模组自己的逻辑
     * （被直接命中者的方向已按用户要求改为「背离长虹仙」）；</li>
     * <li><b>多重射击</b>（Multishot）：原版**只有弩**会读（{@code CrossbowItem}），弓（{@code BowItem}）
     * 不读 → 挂在弓上不会真的三连发。要真三连发得自己按弩的行为补射 2 支，
     * 属于玩法改动，用户没要求就**先不做**（代码里留了这条说明，需要时再加）。</li>
     * </ul>
     *
     * @param registries 能查附魔注册表的 HolderLookup.Provider（含 RegistryAccess）；传 null 时退回「无附魔的同名弓」
     */
    public static ItemStack changhongBowPlus(HolderLookup.Provider registries) {
        ItemStack stack = new ItemStack(CHANGHONG_BOW_PLUS);
        return ChanghongBowEnchantments.applyPlusBowEnchantments(stack, registries);
    }

    /** 用「当前逻辑端对应的注册表来源」造加强版（商店条目展示用；拿不到注册表就退回无附魔）。 */
    public static ItemStack changhongBowPlus() {
        return changhongBowPlus(resolveRegistriesForCurrentSide());
    }

    /** 解析当前逻辑端（服务端线程 vs 客户端）对应的注册表来源。 */
    private static HolderLookup.Provider resolveRegistriesForCurrentSide() {
        MinecraftServer server = ACTIVE_SERVER;
        return ChanghongBowEnchantments.selectRegistries(
                server == null ? null : server::isSameThread,
                server == null ? null : server::registryAccess,
                CLIENT_REGISTRY_SUPPLIER);
    }

    /** 登记当前运行中的服务端实例（SERVER_STARTING / SERVER_STARTED 调用）。 */
    public static void setActiveServer(MinecraftServer server) {
        ACTIVE_SERVER = server;
    }

    /** 清理已停止的服务端实例（SERVER_STOPPED 调用），避免单人退回主菜单后残留旧引用。 */
    public static void clearActiveServer(MinecraftServer server) {
        if (server == null || ACTIVE_SERVER == server) {
            ACTIVE_SERVER = null;
        }
    }

    /** 登记客户端注册表来源（仅在客户端 CLIENT_STARTED 调用）。 */
    public static void setClientRegistrySupplier(Supplier<HolderLookup.Provider> supplier) {
        CLIENT_REGISTRY_SUPPLIER = supplier;
    }

    /** 按 path 取物品（找不到返回 null）。 */
    public static Item get(String path) {
        return ITEMS.get(path);
    }

    private static Item register(String path, Item item) {
        ResourceLocation id = XiaoyuAddon.id(path);
        Registry.register(BuiltInRegistries.ITEM, id, item);
        ITEMS.put(path, item);
        return item;
    }
}
