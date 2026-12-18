package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.event.client.OnRenderRoleName;
import net.xiaoyu.addon.client.JiuhuFoxRenderSupport;
import net.xiaoyu.addon.client.AnimalDisguiseRenderer;
import com.habitrain.core.api.client.input.ClientInputLockApi;
import io.wifi.starrailexpress.contract.client.RoleViewEvents;
import io.wifi.starrailexpress.contract.match.PlayerRuleEvents;
import io.wifi.starrailexpress.rules.ChatHudRules;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.entity.AddonEntities;
import net.xiaoyu.addon.item.AddonItems;

import net.xiaoyu.addon.role.catalog.AddonRoles;
/**
 * xiaoyu 附属模组客户端入口。
 *
 * 目前负责：给**长虹弓与加强版长虹弓**（两把弓各自）注册「拉弓换档」模型判定。
 *
 * ⚠️ 1.21.1 里 pulling / pull 这两个模型判定是**逐个物品**注册的（不是全局生效），
 * 自定义弓不注册就永远停在静止模型、拉弓不会换档。
 * 数值语义照抄原版弓：pulling=1 表示正在拉弓；pull=已拉秒数（0 → 1.0 满弓，20 tick）。
 * 模型 JSON 里的三档阈值 0.65 / 0.9 与原版 bow.json 完全相同。
 *
 * 移植说明：来源 mod 用 Yarn 映射，本工程用官方 Mojang 映射，对应关系：
 *   ModelPredicateProviderRegistry.register → ItemProperties.register
 *   Identifier.ofVanilla("pulling")         → ResourceLocation.withDefaultNamespace("pulling")
 *   entity.getActiveItem() == stack         → entity.getUseItem() == stack
 *   stack.getMaxUseTime(entity)             → stack.getUseDuration(entity)
 *   entity.getItemUseTimeLeft()             → entity.getUseItemRemainingTicks()
 */
public class XiaoyuAddonClient implements ClientModInitializer {

    private static final ResourceLocation PULLING = ResourceLocation.withDefaultNamespace("pulling");
    private static final ResourceLocation PULL = ResourceLocation.withDefaultNamespace("pull");
    private static net.minecraft.client.multiplayer.ClientLevel lastClientLevel;

    @Override
    public void onInitializeClient() {
        OnRenderRoleName.RENDER_MODEL.register((player, yaw, delta, poses, buffers, light) ->
                JiuhuFoxRenderSupport.isJiuhu(player) && JiuhuFoxRenderSupport.render(player, yaw, delta, poses, buffers, light));
        OnRenderRoleName.RENDER_MODEL.register((player, yaw, delta, poses, buffers, light) ->
                AnimalDisguiseRenderer.isAnimal(player) && AnimalDisguiseRenderer.render(player, yaw, delta, poses, buffers, light));
        ClientInputLockApi.registerItemBlocker(XiaoyuActionGate::isItemBlocked);
        PlayerRuleEvents.COUNTS_AS_ALIVE.register(player -> player.level().isClientSide()
                && Minecraft.getInstance().player == player && TaiyuanClientSupport.isPossessingLocal());
        RoleViewEvents.INSTINCT.register((target, current) -> {
            var self = Minecraft.getInstance().player;
            Integer marked = self == null ? null : TaiyuanInstincts.markColorOrNull(self, target);
            return marked == null ? current : java.util.OptionalInt.of(marked);
        });
        RoleViewEvents.BLOCK_SCREEN.register(screen -> {
            if (screen == null || screen instanceof TaiyuanPossessScreen || !TaiyuanClientSupport.isPossessingLocal()) return false;
            String name = screen.getClass().getName().toLowerCase(java.util.Locale.ROOT);
            if (!(screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen)
                    && !name.contains("inventory") && !name.contains("shop")) return false;
            Minecraft.getInstance().setScreen(new TaiyuanPossessScreen());
            return true;
        });
        net.xiaoyu.addon.XiaoyuGameRules.installDisplay(TraitorDisplayRole::copyOf);
        net.xiaoyu.addon.role.catalog.JiuhuRoles.setClientChecker(JiuhuClientSupport::isJiuhu);
        // ⚠️ 两把弓都要注册：1.21.1 的 pulling / pull 是**逐个物品**的，
        //    漏了加强版 → 它拉弓时永远停在静止模型。
        registerBowDrawProperties(AddonItems.CHANGHONG_BOW);
        registerBowDrawProperties(AddonItems.CHANGHONG_BOW_PLUS);

        // 觉醒技【长虹贯日】生效期间的「20 格内全员绿色透视框」（源 Mod instinct 系统，纯客户端）
        XiaoyuInstincts.register();

        // 物品描述（语言文件里的 item.xiaoyu.*.desc 需要有人把它加进 tooltip 才会显示）
        XiaoyuItemTooltips.register();

        // 仙弓灵矢实体渲染器（原版 ArrowRenderer + 我们的贴图）
        EntityRendererRegistry.register(AddonEntities.XIAN_ARROW, XianArrowRenderer::new);

        // 酒狐：墓碑渲染（先画方块占位，GeckoLib 第四阶段）+ E 选主人面板
        EntityRendererRegistry.register(AddonEntities.JIUHU_TOMBSTONE, JiuhuTombstoneRenderer::new);

        // 酒狐：winefox 模型（GeckoLib 4）。玩家模型由 JiuhuFoxRenderMixin 换成这只狐狸
        EntityRendererRegistry.register(AddonEntities.JIUHU_FOX, JiuhuFoxRenderer::new);

        // 切换世界/切维度及每 tick 检测：先清掉旧 ClientLevel 缓存的假实体，再更新酒狐在场标记
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                .register(client -> {
                    if (client.level != lastClientLevel) {
                        lastClientLevel = client.level;
                        AnimalDisguiseRenderer.clearAll();
                        JiuhuFoxRenderSupport.clearAll();
                    }
                    JiuhuFoxRenderSupport.tickPresence(client);
                });
        // 断线时清理酒狐与妖姬变形的客户端假实体/映射（避免换世界或重连时残留）
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register(
                (handler, client) -> {
                    lastClientLevel = null;
                    JiuhuFoxRenderSupport.clearAll();
                    AnimalDisguiseRenderer.clearAll();
                });

        // 酒狐：五子棋棋盘（单方块 + 3×3 桌面，先手画四边形，GeckoLib 第四阶段）
        net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry.register(
                net.xiaoyu.addon.block.AddonBlocks.JIUHU_GOMOKU_BE, JiuhuGomokuRenderer::new);

        // 【日月转轮】屏幕上方旋转时钟 HUD（20 秒窗口生效期间显示）
        XiaoyuHudRenderer.register();

        // 【日月转轮】转动期间的计时音效（客户端本地播放 = 只有自己听得见）
        XiaoyuClientSounds.register();

        // 妖姬：客户端网络接收器（接收"谁是动物、是哪种"的同步，供变形的模型替换渲染使用）
        YaqiClientNetworking.registerReceivers();

        // 太渊上卿：能量条（底部居中）+ 标记紫色 instinct + 对视/蹲守进度条 + 替抗闪光
        TaiyuanHud.register();
        // 2026-10-25 用户要求：技能 UI 改成四项竖排（标记 / 脱离附身 / 退出里世界 / 疯魔）。
        // 官方统一技能 HUD 只会画「一个技能一行」，且只认 G / Shift+G，表达不了 Y 键的
        // 「退出里世界」，所以关掉官方那一行（showOnHud=false），这里自绘。
        TaiyuanSkillListHud.register();
        TaiyuanInstincts.register();
        RoleInventoryPanels.register();
        TaiyuanWatchHud.register();
        TaiyuanFxHud.register();
        // 酒狐：好感度 HUD（粉色爱心 + 好感度 x/5，只画给自己）
        JiuhuHud.register();
        // 酒狐：全客户端同步狐狸模型名单，杀手和中立视角模糊酒狐玩家名
        JiuhuNameVisibilityClient.register();
        // 假世真界：倒带 5 秒的灰色窗口遮罩（服务端真人倒带，这里只负责画面）
        FalseRealmOverlay.register();
        // 假世真界的冷却不再自己画读条：450 秒锁已写进官方冷却表，直接用源 Mod 的技能 HUD
        // （2026-11-02 用户要求「读条显示不要，用源 mod 技能 cd 就可以」）
        // 荒/万业真血：倒戈者名单同步 + 结算名单分栏按阵营归位（客户端侧，用户 2026-11-01 要求）
        TraitorRosterClient.register();
        // 太渊上卿：附身中不显示聊天栏（2026-11-07 用户实测「附身时能看到已阵亡玩家的聊天」）。
        // 源 Mod 里「谁能看聊天」是纯客户端 HUD 开关：SREClient.refreshCache 判
        // isPlayerAliveAndSurvival，不存活（= 死人/旁观者）就放行聊天栏。附身者在服务端是
        // SPECTATOR，客户端这条判定还没把他算成活人 → 死人聊天对他敞开。
        // 官方规则表本来就是干这个的（cantUseChatHud 会让 canRender 与 cachedRenderVanillaHud
        // 同时为 false），比自己写一个新的 ChatComponent mixin 便宜、也不动源 Mod。
        ChatHudRules.cantUseChatHud.add(p -> TaiyuanClientSupport.isPossessingLocal());
        // 对局结束清除「借来的皮肤」：官方组件把 null 编码成空 tag，客户端不会覆盖旧值
        SkinBorrowClient.register();
        // 夺舍假名：把准星 HUD 里夺舍者的名字换成宿主（源 Mod 已关掉原版名牌，名字只在这一处显示）
        UsurpNameClient.register();
        // 调度终端：服务端推来全角色刷新参数快照 → 开配置界面
        DispatchTerminalClient.register();
        // 相机看门狗：附身时相机挂在宿主身上，宿主被移除/换维度会让画面变白
        CameraWatchdog.register();
        // 附身期间的自有按键：E 选人面板（旁观打不开背包）、G 主动脱离（旁观不走技能链）
        TaiyuanControlKeys.register();

        // 客户端在公共阶段之后执行，若 Core 延后提交则在此补绑；并在 CLIENT_STARTED 做最终冒烟校验与 spawninfo 同步。
        net.xiaoyu.addon.role.catalog.AddonRoles.bindCommittedRolesIfReady("client_init");
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED
                .register(client -> {
                    net.xiaoyu.addon.role.catalog.AddonRoles.verifyCommittedOrLogError("client_started");
                    // 客户端侧（商店展示等无显式上下文的场景）独立登记客户端注册表来源，
                    // 与单人内置服务端的 ACTIVE_SERVER 严格隔离，避免拿到服务端 Enchantment Holder 导致发包编码崩溃。
                    net.xiaoyu.addon.item.AddonItems.setClientRegistrySupplier(() -> {
                        Minecraft mc = Minecraft.getInstance();
                        net.minecraft.client.multiplayer.ClientLevel level = mc.level;
                        if (level != null) {
                            return level.registryAccess();
                        }
                        net.minecraft.client.multiplayer.ClientPacketListener connection = mc.getConnection();
                        return connection == null ? null : connection.registryAccess();
                    });
                });

        // 长虹弓手持朝向切换器：6 种姿态，/xiaoyu bow 0-5 实时切换（无需重启）
        XiaoyuBowOrientation.register();

        // 长虹弓手持姿势的可视化调节器：/xiaoyu bowpos …，实时改平移/旋转/缩放（无需重启、无需重载资源）
        XiaoyuBowAdjust.register();

        XiaoyuAddon.LOGGER.info("[xiaoyu] 客户端初始化完成（拉弓判定 x2 把弓 + 透视框 + 物品描述 + 灵矢渲染器 + 转轮时钟 HUD + 计时音）");
    }

    /**
     * 给一把弓注册「正在拉弓 / 已拉秒数」两档模型判定（数值语义照抄原版弓：0.65 / 0.9 两档阈值）。
     */
    private static void registerBowDrawProperties(Item bow) {
        // 正在拉弓 = 1
        ItemProperties.register(bow, PULLING,
                (stack, level, entity, seed) ->
                        entity != null && entity.isUsingItem() && entity.getUseItem() == stack ? 1.0F : 0.0F);

        // 已拉秒数（0.0 → 1.0）。对齐原版 bow.json 的语义：**没有在拉这把弓时必须是 0**，
        // 否则会拿着未使用的残留值去匹配 0.65/0.9 两档（原版就是这么写的）。
        ItemProperties.register(bow, PULL,
                (stack, level, entity, seed) -> {
                    if (entity == null || !entity.isUsingItem() || entity.getUseItem() != stack) {
                        return 0.0F;
                    }
                    return (float) (stack.getUseDuration(entity) - entity.getUseItemRemainingTicks()) / 20.0F;
                });
    }
}
