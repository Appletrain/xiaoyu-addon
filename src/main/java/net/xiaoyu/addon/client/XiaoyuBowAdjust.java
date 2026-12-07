package net.xiaoyu.addon.client;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.ArgumentBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.xiaoyu.addon.XiaoyuAddon;
import org.joml.Vector3f;

/**
 * 长虹弓**手持姿势的可视化调节器**（纯客户端，实时生效，不用重启、不用重载资源）。
 *
 * <p>作者要求「弓的模型手持位置让我自己来调整」——助手看不到游戏画面，方向/位置只能由人眼判定，
 * 所以这里给作者一套命令，边看边调：
 * <pre>
 * /xiaoyu bowpos                    查看当前偏移与作用视角
 * /xiaoyu bowpos target hands|first|third|gui   选择作用视角（默认 hands = 一/三人称）
 * /xiaoyu bowpos t &lt;x&gt; &lt;y&gt; &lt;z&gt;      设置平移偏移（模型单位：1 = 1/16 格）
 * /xiaoyu bowpos r &lt;x&gt; &lt;y&gt; &lt;z&gt;      设置旋转偏移（角度）
 * /xiaoyu bowpos s &lt;x&gt; &lt;y&gt; &lt;z&gt;      设置缩放倍率（1 = 不缩放）
 * /xiaoyu bowpos add t|r|s &lt;x&gt; &lt;y&gt; &lt;z&gt;   增量微调（可视化调整的主力：反复 add 即可）
 * /xiaoyu bowpos reset              全部归零
 * /xiaoyu bowpos dump               在聊天栏打印一行数值（把它发给助手即可固化为默认值）
 * </pre>
 *
 * <p>实现：把弓的已烘焙模型包一层 {@link XiaoyuBowModel}，只改写 {@code getTransforms()}，
 * 返回"原变换 + 当前偏移"的 {@link ItemTransforms}。MC 渲染手持物品时每帧都会读这个变换，
 * 所以改数值**立即反映到画面**。
 *
 * <p>固化的方式（助手侧）：作者调好后，把 {@code config/xiaoyu-bow-offset.txt} 里的数值
 * 写进本类的 {@code DEFAULT_*} 常量即可（比反推 JSON 组合变换更可靠：偏移是在原变换**之后**施加的，
 * 不一定能等价地表达成单个 display 条目）。
 */
@Environment(EnvType.CLIENT)
public final class XiaoyuBowAdjust implements ModelLoadingPlugin {

    /** 作用视角分组 */
    public enum Target {
        /** 一/三人称（手持，默认） */
        HANDS,
        /** 仅第一人称 */
        FIRST,
        /** 仅第三人称（别人看到的） */
        THIRD,
        /** 仅物品栏 */
        GUI
    }

    /** 默认偏移（作者调好后由助手写入这里，作为出厂默认） */
    private static final double[] DEFAULT_T = {0.0D, 0.0D, 0.0D};
    private static final double[] DEFAULT_R = {0.0D, 0.0D, 0.0D};
    private static final double[] DEFAULT_S = {1.0D, 1.0D, 1.0D};
    private static final Target DEFAULT_TARGET = Target.HANDS;

    /** 当前偏移：平移(模型单位) / 旋转(度) / 缩放(倍率) */
    private static final double[] tDelta = DEFAULT_T.clone();
    private static final double[] rDelta = DEFAULT_R.clone();
    private static final double[] sMul = DEFAULT_S.clone();
    private static Target target = DEFAULT_TARGET;

    private XiaoyuBowAdjust() {
    }

    // ---------- 注册 ----------

    public static void register() {
        loadFromDisk();
        ModelLoadingPlugin.register(new XiaoyuBowAdjust());
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(buildCommand()));
        XiaoyuAddon.LOGGER.info("[xiaoyu] 弓姿势调节器就绪：/xiaoyu bowpos …（当前 {}）", describe());
    }

    @Override
    public void onInitializeModelLoader(ModelLoadingPlugin.Context context) {
        context.modifyModelAfterBake().register((model, bakeContext) -> {
            if (model == null) {
                return null;
            }
            ResourceLocation id = bakeContext.resourceId();
            if (id == null || !XiaoyuAddon.MOD_ID.equals(id.getNamespace())) {
                return model;
            }
            // 只包长虹弓本体与它的拉弓/姿态变体（item/changhong_bow*）
            if (!id.getPath().startsWith("item/changhong_bow")) {
                return model;
            }
            return new XiaoyuBowModel(model);
        });
    }

    // ---------- 变换计算（模型包装类每帧调用） ----------

    /** 把当前偏移叠加到原变换上；没有偏移时原样返回（零开销路径）。 */
    public static ItemTransforms adjustTransforms(ItemTransforms base) {
        if (isNoop()) {
            return base;
        }
        return new ItemTransforms(
                adjusted(base.thirdPersonLeftHand, ItemDisplayContext.THIRD_PERSON_LEFT_HAND),
                adjusted(base.thirdPersonRightHand, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND),
                adjusted(base.firstPersonLeftHand, ItemDisplayContext.FIRST_PERSON_LEFT_HAND),
                adjusted(base.firstPersonRightHand, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND),
                adjusted(base.head, ItemDisplayContext.HEAD),
                adjusted(base.gui, ItemDisplayContext.GUI),
                adjusted(base.ground, ItemDisplayContext.GROUND),
                adjusted(base.fixed, ItemDisplayContext.FIXED));
    }

    private static ItemTransform adjusted(ItemTransform base, ItemDisplayContext context) {
        if (!appliesTo(context)) {
            return base;
        }
        return new ItemTransform(
                new Vector3f(base.rotation.x + (float) rDelta[0], base.rotation.y + (float) rDelta[1],
                        base.rotation.z + (float) rDelta[2]),
                new Vector3f(base.translation.x + (float) tDelta[0], base.translation.y + (float) tDelta[1],
                        base.translation.z + (float) tDelta[2]),
                new Vector3f(base.scale.x * (float) sMul[0], base.scale.y * (float) sMul[1],
                        base.scale.z * (float) sMul[2]));
    }

    private static boolean appliesTo(ItemDisplayContext context) {
        return switch (target) {
            case HANDS -> context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    || context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                    || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
            case FIRST -> context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    || context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
            case THIRD -> context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                    || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
            case GUI -> context == ItemDisplayContext.GUI;
        };
    }

    private static boolean isNoop() {
        for (int i = 0; i < 3; i++) {
            if (tDelta[i] != 0.0D || rDelta[i] != 0.0D || sMul[i] != 1.0D) {
                return false;
            }
        }
        return true;
    }

    // ---------- 命令 ----------

    private static LiteralArgumentBuilder<FabricClientCommandSource> buildCommand() {
        var root = ClientCommandManager.literal("xiaoyu").then(addAxisBranches(
                ClientCommandManager.literal("bowpos")
                        .executes(ctx -> {
                            show();
                            return 1;
                        })
                        .then(ClientCommandManager.literal("reset").executes(ctx -> {
                            reset();
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("dump").executes(ctx -> {
                            dump();
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("target")
                                .then(ClientCommandManager.argument("which", StringArgumentType.word())
                                        .executes(ctx -> {
                                            setTarget(StringArgumentType.getString(ctx, "which"));
                                            return 1;
                                        }))),
                false)
                .then(addAxisBranches(ClientCommandManager.literal("add"), true)));
        return root;
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> addAxisBranches(
            LiteralArgumentBuilder<FabricClientCommandSource> builder, boolean relative) {
        for (String axis : new String[]{"t", "r", "s"}) {
            builder.then(ClientCommandManager.literal(axis)
                    .then(ClientCommandManager.argument("x", DoubleArgumentType.doubleArg())
                            .then(ClientCommandManager.argument("y", DoubleArgumentType.doubleArg())
                                    .then(ClientCommandManager.argument("z", DoubleArgumentType.doubleArg())
                                            .executes(ctx -> {
                                                apply(axis,
                                                        DoubleArgumentType.getDouble(ctx, "x"),
                                                        DoubleArgumentType.getDouble(ctx, "y"),
                                                        DoubleArgumentType.getDouble(ctx, "z"), relative);
                                                return 1;
                                            })))));
        }
        return builder;
    }

    /** axis: t/trans/平移、r/rot/旋转、s/scale/缩放；relative=true 表示增量。 */
    private static void apply(String axis, double x, double y, double z, boolean relative) {
        String a = axis.toLowerCase(Locale.ROOT);
        double[] dst;
        if (a.startsWith("t")) {
            dst = tDelta;
        } else if (a.startsWith("r")) {
            dst = rDelta;
        } else if (a.startsWith("s")) {
            dst = sMul;
        } else {
            feedback("message.xiaoyu.bowpos.badaxis", false, axis);
            return;
        }
        if (relative) {
            if (dst == sMul) {
                dst[0] *= x;
                dst[1] *= y;
                dst[2] *= z;
            } else {
                dst[0] += x;
                dst[1] += y;
                dst[2] += z;
            }
        } else {
            dst[0] = x;
            dst[1] = y;
            dst[2] = z;
        }
        save();
        feedback("message.xiaoyu.bowpos.changed", true, describe());
    }

    private static void setTarget(String which) {
        String w = which.toLowerCase(Locale.ROOT);
        Target next = switch (w) {
            case "hands", "hand", "both" -> Target.HANDS;
            case "first", "1st" -> Target.FIRST;
            case "third", "3rd" -> Target.THIRD;
            case "gui", "inventory" -> Target.GUI;
            default -> null;
        };
        if (next == null) {
            feedback("message.xiaoyu.bowpos.badtarget", false, which);
            return;
        }
        target = next;
        save();
        feedback("message.xiaoyu.bowpos.target", true, target.name().toLowerCase(Locale.ROOT));
    }

    private static void reset() {
        System.arraycopy(DEFAULT_T, 0, tDelta, 0, 3);
        System.arraycopy(DEFAULT_R, 0, rDelta, 0, 3);
        System.arraycopy(DEFAULT_S, 0, sMul, 0, 3);
        target = DEFAULT_TARGET;
        save();
        feedback("message.xiaoyu.bowpos.reset", true);
    }

    private static void show() {
        feedback("message.xiaoyu.bowpos.show", true, describe());
    }

    private static void dump() {
        feedback("message.xiaoyu.bowpos.dump", false, describe());
    }

    private static String describe() {
        return String.format(Locale.ROOT, "target=%s t=%s,%s,%s r=%s,%s,%s s=%s,%s,%s",
                target.name().toLowerCase(Locale.ROOT),
                num(tDelta[0]), num(tDelta[1]), num(tDelta[2]),
                num(rDelta[0]), num(rDelta[1]), num(rDelta[2]),
                num(sMul[0]), num(sMul[1]), num(sMul[2]));
    }

    private static String num(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private static void feedback(String key, boolean actionBar, Object... args) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(Component.translatable(key, args), actionBar);
        }
    }

    // ---------- 持久化（很小的文本文件，读写失败都不影响游戏） ----------

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("xiaoyu-bow-offset.txt");
    }

    private static void loadFromDisk() {
        try {
            Path path = configPath();
            if (!Files.exists(path)) {
                return;
            }
            for (String line : Files.readAllLines(path)) {
                String s = line.trim();
                int eq = s.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = s.substring(0, eq).trim();
                String value = s.substring(eq + 1).trim();
                double[] dst = switch (key) {
                    case "t" -> tDelta;
                    case "r" -> rDelta;
                    case "s" -> sMul;
                    default -> null;
                };
                if (dst != null) {
                    String[] parts = value.split(",");
                    if (parts.length == 3) {
                        for (int i = 0; i < 3; i++) {
                            dst[i] = Double.parseDouble(parts[i].trim());
                        }
                    }
                } else if (key.equals("target")) {
                    Target next = switch (value.toLowerCase(Locale.ROOT)) {
                        case "first" -> Target.FIRST;
                        case "third" -> Target.THIRD;
                        case "gui" -> Target.GUI;
                        case "hands" -> Target.HANDS;
                        default -> null;
                    };
                    if (next != null) {
                        target = next;
                    }
                }
            }
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 读取弓姿势偏移失败，用默认值：{}", t.toString());
        }
    }

    private static void save() {
        try {
            Files.writeString(configPath(), String.format(Locale.ROOT,
                    "target=%s%nt=%s,%s,%s%nr=%s,%s,%s%ns=%s,%s,%s%n",
                    target.name().toLowerCase(Locale.ROOT),
                    num(tDelta[0]), num(tDelta[1]), num(tDelta[2]),
                    num(rDelta[0]), num(rDelta[1]), num(rDelta[2]),
                    num(sMul[0]), num(sMul[1]), num(sMul[2])));
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 保存弓姿势偏移失败（不影响本次生效）：{}", t.toString());
        }
    }
}
