package net.xiaoyu.addon;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.event.AddonEvents;
import net.xiaoyu.addon.event.TaiyuanEvents;
import net.xiaoyu.addon.event.YaqiEvents;
import net.xiaoyu.addon.network.AddonNetworking;
import net.xiaoyu.addon.entity.AddonEntities;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.role.catalog.AddonRoles;
import net.xiaoyu.addon.role.config.AddonSpawnInfoConfig;
import net.xiaoyu.addon.role.action.AddonSkills;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.xiaoyu.addon.sound.AddonSounds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.xiaoyu.addon.role.action.JiuhuVoice;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.behavior.FalseRealmManager;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.behavior.Traitors;
import net.xiaoyu.addon.role.catalog.HabitrainRoleProvider;
/**
 * xiaoyu 附属模组主入口（服务端 + 客户端共用）。
 *
 * 设计原则（遵守源 Mod 的 ai_doc.md / 角色开发指南.md）：
 * 1. 不修改源 Mod 任何代码，只通过公开 API 扩展；
 * 2. 不用 Mixin（除非确实无 API 可用，且需先与用户确认）；
 * 3. 优先使用事件（event）与 RoleSkill / RoleData 等官方入口；
 * 4. 面向玩家的文本一律走翻译键（Component.translatable），禁止硬编码。
 */
public class XiaoyuAddon implements ModInitializer {

    public static final String MOD_ID = "xiaoyu";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** 统一构造本模组的 ResourceLocation，例如 id("my_skill")。 */
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        XiaoyuGameRules.register();
        LOGGER.info("[xiaoyu] ===== 附属模组初始化开始 =====");

        // 1) 注册网络包类型（必须最早：后续事件注册会引用这些 payload）
        AddonNetworking.registerPayloads();

        // 2) 注册实体类型（仙弓灵矢投掷物）—— 物品要引用它，所以先注册
        AddonEntities.register();

        // 2.5) 注册方块与方块实体（酒狐的五子棋棋盘）
        net.xiaoyu.addon.block.AddonBlocks.register();

        // 2) 注册自定义音效事件（日月转轮结束钟声 / 转动计时音 / 长虹弓射出）
        AddonSounds.register();
        // 2.1) 酒狐语音（25 条，台词表驱动）
        net.xiaoyu.addon.sound.JiuhuSounds.register();

        // 3) 注册新物品（长虹弓 / 仙弓灵矢）与自建的创造模式物品栏
        AddonItems.register();
        XiaoyuEffects.register();   // 状态标记效果（附身/游魂/里世界的"绝对隐匿"）

        // 3.5) 允许丢弃酒狐蛋糕（2026-12-01 小鱼报告 Q 键丢不出去）
        //     官方 KeyBindingMixin#shouldSuppressKey 在客户端把 Q 键全局压掉，只放行
        //     ① 角色 onDropItem 返回成功 ② DropRules.canDropItem 里的 id
        //     ③ DropRules.canDrop 谓词命中 ④ 创造模式/大厅。
        //     蛋糕的用法就是「丢给别人吃」，必须进白名单；服务端不拦丢弃，所以只在这一处加。
        //     注意：这条列表是官方在它自己的初始化里 addAll 进来的，我们必须用 add 追加，
        //     不能新建列表，否则会被它覆盖掉。
        io.wifi.starrailexpress.rules.DropRules.canDropItem.add("xiaoyu:jiuhu_cake");

        // 4) 构建新角色（职业）的技能定义。
        //    接入 habitrain_core 角色扩展 API v2 后，角色**不再**在这里直接注册：
        //    改由 HabitrainRoleProvider（fabric 入口点 habitrain:role_extensions）在 Core 初始化时
        //    通过 registrar.add(RoleDefinition) 托管注册。而 RoleDefinition 的 skills(...) 声明
        //    需要已经构建好的 RoleSkill.Definition，所以技能定义必须在这一步先备好。
        AddonSkills.register();

        // 4.5) 托管注册入口点在 Core 初始化时回调（实际可能早于或晚于本方法，取决于 Fabric 入口序）；
        //      provider 阶段只做纯声明，全局引用绑定与 spawninfo 写入延后到提交验证通过后再执行。

        // 5) 注册事件与回合清理生命周期（服务器停机时重置跨局状态，绝不在大厅空跑清理）
        net.xiaoyu.addon.role.behavior.AddonRoundCleanup.registerLifecycle();
        AddonEvents.register();

        // 5.1) 倒戈者名单：中途进服/重连的玩家补发一次（名单只在对局内非空）
        net.xiaoyu.addon.role.behavior.Traitors.registerJoinSync();

        // 5.5) 妖姬专属事件（动物形态免死、黑雾 3 格免死、客户端点头像变形请求）
        YaqiEvents.register();

        // 5.6) 太渊上卿专属事件（游魂免真死、宿主替抗、里世界免伤/禁攻、右键附身）
        TaiyuanEvents.register();

        // 5.65) 酒狐专属事件（喂食 / 墓碑复活 / 禁自吃喝 / 认主 / 主人消失）
        net.xiaoyu.addon.event.JiuhuEvents.register();

        // 5.7) 调度终端（2026-10-26）：保存回写 + /xiaoyu terminal 发放命令
        registerDispatchTerminal();

        // 6) 服务器启动阶段复核 Core 事务提交与 8 职业技能完整性，通过后再同步 spawninfo，
        //    同时登记当前服务端实例供服务端侧查动态附魔注册表（与客户端来源分离，停服时清理）。
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            AddonRoles.verifyCommittedOrLogError("server_starting");
            AddonItems.setActiveServer(server);
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            AddonRoles.verifyCommittedOrLogError("server_started");
            AddonItems.setActiveServer(server);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            net.xiaoyu.addon.admin.DispatchTerminalAdmin.clearAll();
            net.xiaoyu.addon.role.behavior.FalseRealmManager.clearAll();
            net.xiaoyu.addon.role.catalog.AddonRoles.clearAll();
            net.xiaoyu.addon.role.behavior.TaiyuanMechanics.clearAll(server);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(AddonItems::clearActiveServer);

        // 若 Core 先于本方法完成 provider 提交，此刻直接完成引用绑定与自检；若尚未运行则在开服/客户端阶段自动补绑。
        boolean readyNow = AddonRoles.bindCommittedRolesIfReady("mod_init");
        LOGGER.info("[xiaoyu] ===== 初始化完成 (rolesCommitted={}, 当前职业总数={}) =====",
                readyNow, io.wifi.starrailexpress.api.TMMRoles.ROLES.size());
    }

    /**
     * 调度终端的服务端部分：接收保存回写 + 注册 {@code /xiaoyu terminal} 发放命令。
     *
     * <p>为什么还要命令：物品只能从创造栏拿，普通服主开生存/管理员模式时手上没物品，
     * 命令是他们最顺手的发放方式（和官方 {@code /manageRolesUI} 的定位一致）。
     * 命令和终端共用管理员权限及 Core 菜单门禁。
     */
    private static void registerDispatchTerminal() {
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> net.xiaoyu.addon.admin.DispatchTerminalAdmin.closeFor(handler.player));
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(
                net.xiaoyu.addon.network.DispatchApplyC2S.ID, (payload, context) -> {
                    net.minecraft.server.level.ServerPlayer sender = context.player();
                    if (sender != null) {
                        net.xiaoyu.addon.admin.DispatchTerminalAdmin.apply(sender, payload.json());
                    }
                });

        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) ->
                dispatcher.register(net.minecraft.commands.Commands.literal("xiaoyu")
                        .then(net.minecraft.commands.Commands.literal("terminal")
                                .requires(source -> source.getPlayer() != null
                                        && net.xiaoyu.addon.admin.DispatchTerminalAdmin
                                                .isUnlocked(source.getPlayer()))
                                .executes(context -> {
                                    net.minecraft.server.level.ServerPlayer player = context.getSource()
                                            .getPlayerOrException();
                                    net.xiaoyu.addon.admin.DispatchTerminalAdmin.giveTerminal(player);
                                    context.getSource().sendSuccess(
                                            () -> net.minecraft.network.chat.Component
                                                    .translatable("xiaoyu.dispatch.given"), false);
                                    return 1;
                                }))
                        // 运行时职业名册导出：整合包装了 vanilla_override / habitrain_core / habi_role_port
                        // 等扩展，源码里数不全，只能按运行时 TMMRoles.ROLES 算（2026-11-01 用户要「能复制的都加入」）
                        .then(net.minecraft.commands.Commands.literal("roles")
                                .requires(source -> source.hasPermission(2))
                                .executes(context -> {
                                    java.nio.file.Path out = net.fabricmc.loader.api.FabricLoader
                                            .getInstance().getConfigDir().resolve("xiaoyu-roles.txt");
                                    try {
                                        net.xiaoyu.addon.admin.RoleCensusDump.Stats stats =
                                                net.xiaoyu.addon.admin.RoleCensusDump.write(out);
                                        context.getSource().sendSuccess(() -> net.minecraft.network.chat.Component
                                                .literal("已导出 " + stats.total() + " 个角色 → config/xiaoyu-roles.txt"
                                                        + "（好人 " + stats.innocent() + "，可复制/继承 "
                                                        + stats.inheritable() + "）"), false);
                                    } catch (java.io.IOException e) {
                                        LOGGER.warn("[xiaoyu] 导出职业名册失败", e);
                                        context.getSource().sendFailure(net.minecraft.network.chat.Component
                                                .literal("导出失败：" + e.getMessage()));
                                    }
                                    return 1;
                                }))
                        // 酒狐变声：1~5 级（只调音高，音频处理由官方的 SVC 插件完成）
                        .then(jiuhuVoiceCommand())
                        // 刷新概率诊断：/xiaoyu spawn reload | /xiaoyu spawn <角色>
                        .then(net.xiaoyu.addon.admin.SpawnDiagCommand.build())));
    }

    /**
     * {@code /xiaoyu jiuhu voice <1-5>} 与 {@code /xiaoyu jiuhu voice off}。
     *
     * <p>单独抽出来是为了别把上面那条命令链的括号套到七八层——之前那种写法已经因为括号
     * 对不上编译失败过一次。用非酒狐的号执行也行，方便一两个人当场试听感。
     */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> jiuhuVoiceCommand() {
        return net.minecraft.commands.Commands.literal("jiuhu")
                .then(net.minecraft.commands.Commands.literal("voice")
                        .requires(source -> source.hasPermission(2))
                        .then(net.minecraft.commands.Commands
                                .argument("level",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(
                                                net.xiaoyu.addon.role.action.JiuhuVoice.MIN_LEVEL,
                                                net.xiaoyu.addon.role.action.JiuhuVoice.MAX_LEVEL))
                                .executes(context -> {
                                    int level = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context,
                                            "level");
                                    net.minecraft.server.level.ServerPlayer player = context.getSource()
                                            .getPlayerOrException();
                                    net.xiaoyu.addon.role.action.JiuhuVoice.startPreview(player, level);
                                    context.getSource().sendSuccess(
                                            () -> net.minecraft.network.chat.Component.literal(
                                                    "酒狐变声试听：等级 " + level + "（倍率 "
                                                            + String.format("%.2f",
                                                                    net.xiaoyu.addon.role.action.JiuhuVoice
                                                                            .ratioFor(level))
                                                            + "）已仅作为预览生效，未解锁或修改本局变声器进度；听的人要装语音聊天才听得出来"),
                                            false);
                                    return 1;
                                }))
                        .then(net.minecraft.commands.Commands.literal("off")
                                .executes(context -> {
                                    net.minecraft.server.level.ServerPlayer player = context.getSource()
                                            .getPlayerOrException();
                                    net.xiaoyu.addon.role.action.JiuhuVoice.stopPreview(player);
                                    context.getSource().sendSuccess(
                                            () -> net.minecraft.network.chat.Component.literal("已关闭酒狐变声预览效果"),
                                            false);
                                    return 1;
                                })));
    }
}
