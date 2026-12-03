package net.xiaoyu.addon.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.AddonItems;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 长虹弓**手持朝向**的实时切换器（客户端）。
 *
 * 背景：移植过来的 3D 弓模型对作者来说"拿反了"，而模型空间里只有有限的几种 180° 翻转姿态，
 * 哪一种才对**只有眼睛能判定** —— 我（助手）看不了游戏画面，前几次靠推算都判错了方向。
 * 所以不再猜：把候选姿态都做进资源里，让作者在游戏里实时切、当场挑。
 *
 * 姿态表（见 {@code tools/gen_bow_orientation_variants.ps1}，两组可分别设置）：
 * 0 全原版值 / 1 全部 Y+180（默认）/ 2 全部 X+180 / 3 全部 Z+180 /
 * 4 只翻物品栏（手持保持原版值）/ 5 只翻手持（物品栏保持原版值）。
 * 4、5 是为了应对「物品栏与手持（别人看到）需要不同翻转」的情形。
 *
 * 实现要点：
 * <ul>
 * <li>模型侧：{@code changhong_bow.json} 有 24 条 overrides（6 姿态 × 4 拉弓档），
 * 谓词键 {@code xiaoyu:bow_orient} 的值就是姿态下标；</li>
 * <li>客户端谓词：{@link ItemProperties#register} 注册同名谓词，返回当前下标。
 * MC 每帧都会重新求值 overrides 谓词（原版弓拉弓状态的切换就是这个机制），
 * 所以切换**立即生效、无需重启、无需重载资源**；</li>
 * <li>命令：{@code /xiaoyu bow}（查询）/ {@code /xiaoyu bow 0..5}（切换），客户端命令；
 * 复用源 Mod 已有的命令风格，不新增按键绑定；</li>
 * <li>记忆：选择写入 {@code config/xiaoyu-client.txt}，重启后保持。</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public final class XiaoyuBowOrientation {

    /** 谓词 id —— 必须与 changhong_bow.json 里 overrides 的谓词键完全一致（含命名空间） */
    public static final ResourceLocation PROPERTY_ID = ResourceLocation.fromNamespaceAndPath("xiaoyu", "bow_orient");

    /** 姿态数量（与生成器 tools/gen_bow_orientation_variants.ps1 保持一致） */
    public static final int VARIANTS = 6;

    /**
     * 默认姿态：4 = 「物品栏/地面」镜像 + **手持（一/三人称）保持原版值**。
     * 作者 2026-09-14 指令：「拿着弓的姿势翻转 y 轴 180」——即把上一版对四个手持档的 +180 撤掉
     * （手持回归原版弓的手持值），物品栏那侧的镜像保留。可用 {@code /xiaoyu bow 0..5} 随时改。
     */
    private static final int DEFAULT = 4;

    private static int orientation = DEFAULT;

    private XiaoyuBowOrientation() {
    }

    /** 当前姿态下标（供客户端谓词读取） */
    public static float value() {
        return orientation;
    }

    public static int current() {
        return orientation;
    }

    public static void register() {
        load();
        // 长虹弓与加强版长虹弓**共用同一条谓词**：两把弓的模型都带同一套 overrides
        // （changhong_bow_plus.json 是 base 模型的完整拷贝），所以 /xiaoyu bow 对两者同时生效。
        for (Item bow : new Item[] { AddonItems.CHANGHONG_BOW, AddonItems.CHANGHONG_BOW_PLUS }) {
            ItemProperties.register(bow, PROPERTY_ID,
                    (stack, level, entity, seed) -> (float) orientation);
        }
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommandManager.literal("xiaoyu")
                        .then(ClientCommandManager.literal("bow")
                                .executes(ctx -> {
                                    feedback();
                                    return 1;
                                })
                                .then(ClientCommandManager.argument("variant", IntegerArgumentType.integer(0, VARIANTS - 1))
                                        .executes(ctx -> {
                                            set(IntegerArgumentType.getInteger(ctx, "variant"));
                                            return 1;
                                        })))));
        XiaoyuAddon.LOGGER.info("[xiaoyu] 客户端弓朝向切换器就绪：当前={}（/xiaoyu bow 0~{} 切换）",
                orientation, VARIANTS - 1);
    }

    private static void set(int variant) {
        orientation = variant;
        save();
        feedback();
        XiaoyuAddon.LOGGER.info("[xiaoyu] 弓朝向已切换为 {}（立即生效）", variant);
    }

    private static void feedback() {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(Component.translatable(
                    "message.xiaoyu.bow_orientation", orientation, VARIANTS - 1), false);
        }
    }

    // ---- 持久化：一个很小的文本文件，失败不影响游戏 ----

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("xiaoyu-client.txt");
    }

    private static void load() {
        try {
            Path p = configPath();
            if (!Files.exists(p)) {
                return;
            }
            String s = Files.readString(p).trim();
            int v = Integer.parseInt(s);
            if (v >= 0 && v < VARIANTS) {
                orientation = v;
            }
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 读取弓朝向配置失败，用默认值 {}：{}", DEFAULT, t.toString());
        }
    }

    private static void save() {
        try {
            Files.writeString(configPath(), Integer.toString(orientation));
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 保存弓朝向配置失败（不影响本次生效）：{}", t.toString());
        }
    }
}
