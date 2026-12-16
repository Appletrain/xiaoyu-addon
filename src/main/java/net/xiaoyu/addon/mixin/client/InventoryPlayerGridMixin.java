package net.xiaoyu.addon.mixin.client;

import io.wifi.starrailexpress.client.gui.screen.ingame.LimitedHandledScreen;
import io.wifi.starrailexpress.client.gui.screen.ingame.LimitedInventoryScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.InventoryMenu;
import net.xiaoyu.addon.client.TaiyuanClientSupport;
import net.xiaoyu.addon.client.TaiyuanHeadWidget;
import net.xiaoyu.addon.client.YaqiClientSupport;
import net.xiaoyu.addon.client.YaqiPlayerHeadWidget;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import org.agmas.noellesroles.client.PlayerPaginationHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import net.xiaoyu.addon.role.behavior.JiuhuMechanics;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
/**
 * 妖姬「点开背包、在商店下方点击玩家头像」的界面注入。
 *
 * <p>需求（用户 2026-10-16 定案）：
 * 「按 E 开背包时，上面是商店，下面显示玩家头像，点头像把对方变成动物」，
 * 且 **UI 要与源 Mod 变形者一模一样**（用户第二次明确要求）。
 *
 * <h2>做法：复用源 Mod 官方的分页助手</h2>
 * 变形者的界面是 {@code MorphlingScreenMixin} + {@code RoleScreenHelper} +
 * {@code PlayerPaginationHelper} 三者组合。这里**直接复用官方
 * {@link PlayerPaginationHelper}**，只换头像控件与点击包，于是：
 * <ul>
 * <li>每页 8 人、间距 36、锚点 {@code (height-32)/2 + 80} —— 与变形者同一份代码，不可能不一致；</li>
 * <li>多于一页时自动出现「上一页 / 下一页」按钮（官方的分页控件）；</li>
 * <li>分页文案用官方语言键 {@code hud.pagination.page / prev / next}。</li>
 * </ul>
 *
 * <p>⚠️ 本 mixin 必须实现 {@link PlayerPaginationHelper.ScreenWithChildren}：
 * 官方助手只会通过这个接口去 {@code addDrawableChild / removeDrawableChild / clearChildren}，
 * 而 vanilla 的这几个方法在 {@code Screen} 上是 {@code protected}。
 *
 * <p>⚠️ 这是本工程的第二处（也是最后一处）破例 Mixin —— 源 Mod 自己也是靠
 * {@code @Mixin(LimitedInventoryScreen.class)} 实现的，没有公开 API 可替代。
 *
 * <p>只在**本地玩家是妖姬**时添加控件：非妖姬玩家打开背包看到原样的界面。
 * 服务端在收到 {@code YaqiTransformC2SPacket} 时仍会**重新校验**身份。
 */
@Mixin(LimitedInventoryScreen.class)
public abstract class InventoryPlayerGridMixin extends LimitedHandledScreen<InventoryMenu> {

    /** 分页文案（官方语言键，与变形者一致）。 */
    @Unique
    private static final PlayerPaginationHelper.PaginationTextProvider XIAOYU_PAGINATION_TEXT =
            new PlayerPaginationHelper.PaginationTextProvider() {
                @Override
                public String getPageTranslationKey() {
                    return "hud.pagination.page";
                }

                @Override
                public String getPrevTranslationKey() {
                    return "hud.pagination.prev";
                }

                @Override
                public String getNextTranslationKey() {
                    return "hud.pagination.next";
                }
            };

    @Shadow
    public LocalPlayer player;

    /** 官方的玩家分页助手（网格布局与分页按钮都由它管）。 */
    @Unique
    private PlayerPaginationHelper<PlayerInfo> xiaoyu$pagination;

    /**
     * 每页人数 —— 必须与官方 {@code PlayerPaginationHelper} 内部的
     * {@code PLAYERS_PER_PAGE = 8} 保持一致（它是 private，拿不到，只能镜像一份）。
     */
    @Unique
    private static final int XIAOYU_PLAYERS_PER_PAGE = 8;

    /** 本页是否会出现「上一页 / 下一页」按钮（决定提示文字避让到哪一行）。 */
    @Unique
    private boolean xiaoyu$hasPagination = false;

    /**
     * 太渊上卿：本界面已添加的「已标记玩家」头像（≤3）。
     *
     * <p>⚠️ 不能写成 {@code final ... = new ArrayList<>()}：Mixin 的字段初始化器不会随
     * 目标类的构造器执行（本 Mixin 自己的构造器会被丢弃），会留下 {@code null}。
     * 所以用**懒初始化**。
     */
    @Unique
    private List<TaiyuanHeadWidget> xiaoyu$taiyuanHeads;

    @Unique
    private List<TaiyuanHeadWidget> xiaoyu$taiyuanHeads() {
        if (xiaoyu$taiyuanHeads == null) {
            xiaoyu$taiyuanHeads = new ArrayList<>();
        }
        return xiaoyu$taiyuanHeads;
    }

    /** 太渊头像间距（像素）—— 与官方分页网格的 36 一致。 */
    @Unique
    private static final int XIAOYU_TAIYUAN_SPACING = 36;

    /**
     * 酒狐：背包里「喂过自己的玩家」头像（用户 m02155：E 必须还是开背包）。
     *
     * <p>和太渊一样懒初始化，理由见 {@link #xiaoyu$taiyuanHeads}。
     */
    @Unique
    private List<net.xiaoyu.addon.client.JiuhuHeadWidget> xiaoyu$jiuhuHeads;

    @Unique
    private List<net.xiaoyu.addon.client.JiuhuHeadWidget> xiaoyu$jiuhuHeads() {
        if (xiaoyu$jiuhuHeads == null) {
            xiaoyu$jiuhuHeads = new ArrayList<>();
        }
        return xiaoyu$jiuhuHeads;
    }

    /**
     * 头像网格的垂直锚点。
     *
     * <p>⚠️ 2026-10-20：habitrain_core 2.0.26 **改了背包/选人 UI**。
     * 新增 {@code com.habitrain.core.client.gui.InventoryShopLayoutAccess}：
     * <ul>
     * <li>{@code centerY(screen)} —— 选人区域的基准 Y。屏幕实现了该接口时返回
     *     {@code habitrain$inventoryCenterY()}（**展开式商店 UI 会返回面板的 y**），
     *     否则回退到原版 {@code (height - 32) / 2}；</li>
     * <li>{@code offset(screen)} = {@code centerY - (height-32)/2}，即整体位移量。</li>
     * </ul>
     * 官方 {@code PlayerPaginationHelper} 的选人格子会被 Core 用这个 offset 自动搬走，
     * 所以**我们自己画的提示文字 / 太渊头像也必须加上同一个基准**，
     * 否则在新 UI（展开商店）下会错位。
     *
     * <p>因此这里不再硬编码 {@code (height-32)/2 + 80}，而是走 Core 的
     * {@code InventoryShopLayoutAccess.centerY(this) + 80} —— 与官方格子同源。
     */
    @Unique
    private int xiaoyu$centerY() {
        try {
            return com.habitrain.core.client.gui.InventoryShopLayoutAccess.centerY(
                    (net.minecraft.client.gui.screens.Screen) (Object) this);
        } catch (Throwable t) {
            // Core 版本过旧（没有这个类）时回退到原版算法，绝不因为算位置而崩
            return (this.height - 32) / 2;
        }
    }

    @Unique
    private int xiaoyu$gridY() {
        return xiaoyu$centerY() + 80;
    }

    public InventoryPlayerGridMixin(InventoryMenu handler, Inventory inventory, Component title) {
        super(handler, inventory, title);
    }

    @Unique
    private PlayerPaginationHelper<PlayerInfo> xiaoyu$pagination() {
        if (xiaoyu$pagination == null) {
            xiaoyu$pagination = new PlayerPaginationHelper<>(
                    this::xiaoyu$createHeadWidget, XIAOYU_PAGINATION_TEXT);
        }
        return xiaoyu$pagination;
    }

    @Unique
    private Button xiaoyu$createHeadWidget(int x, int y, PlayerInfo info, int index) {
        YaqiPlayerHeadWidget widget = new YaqiPlayerHeadWidget(x, y, info);
        super.addRenderableWidget(widget);
        return widget;
    }

    /**
     * 背包界面初始化时追加头像网格。
     *
     * <p>注入 {@code init} 尾部：源 Mod 已摆好商店槽位，我们再往下排头像。
     *
     * <p>⚠️ 这里同时承载**两个角色**的网格：
     * <ul>
     * <li><b>妖姬</b>：所有其他玩家的头像（点头像 → 变成动物）；</li>
     * <li><b>太渊上卿</b>：**仅已标记**玩家的头像（点头像 → 附身 / 切换宿主）。</li>
     * </ul>
     * 为什么合成一个 Mixin：2026-10-20 新增独立 Mixin 时，Mixin 预处理阶段报
     * {@code ClassNotFoundException: The specified mixin ... was not found}（jar 里类与
     * {@code @Mixin} 注解都在，属于 Mixin 加载时机的坑）。并入这个**已实机验证可用**的
     * Mixin 后不再需要额外的配置项，风险最小。
     */
    @Inject(method = "init", at = @At("TAIL"))
    private void xiaoyu$addPlayerHeads(CallbackInfo ci) {
        // 重开界面时先清掉上一批（官方助手自己记着它创建过的控件）
        if (xiaoyu$pagination != null) {
            xiaoyu$pagination.clearManagedWidgets((PlayerPaginationHelper.ScreenWithChildren) (Object) this);
        }
        xiaoyu$taiyuanHeads().clear();
        xiaoyu$jiuhuHeads().clear();
        xiaoyu$hasPagination = false;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.getConnection() == null) {
            return;
        }
        if (YaqiClientSupport.isLocalPlayerResting()) {
            return;
        }
        // ② 太渊上卿：只显示「已标记」的玩家（最多 3 个，无需分页）
        if (TaiyuanClientSupport.isLocalPlayerTaiyuan()) {
            xiaoyu$addTaiyuanHeads(minecraft);
            return;
        }
        // ③ 酒狐：只显示「喂过自己」的玩家（已认主则只显示主人）
        if (net.xiaoyu.addon.client.JiuhuClientSupport.isLocalPlayerJiuhu()) {
            xiaoyu$addJiuhuHeads(minecraft);
            return;
        }
        // ① 妖姬：仅限对局中存活且非休息区时显示（服务端还会再校验一次）
        if (!YaqiClientSupport.canUseYaqiInventoryGrid(minecraft.player)) {
            return;
        }

        List<PlayerInfo> candidates = minecraft.getConnection().getListedOnlinePlayers().stream()
                .filter(a -> !a.getProfile().getId().equals(minecraft.player.getUUID()))
                .filter(a -> !io.wifi.starrailexpress.api.TargetSelectionFilter.isClientUuidBlocked(a.getProfile().getId()))
                .filter(a -> !YaqiClientSupport.isPlayerResting(a.getProfile().getId()))
                .collect(Collectors.toList());
        if (candidates.isEmpty()) {
            return;
        }

        PlayerPaginationHelper<PlayerInfo> helper = xiaoyu$pagination();
        helper.setPlayerEntries(candidates);
        helper.addPageWidgets((LimitedInventoryScreen) (Object) this);

        // 记下是否会出现分页按钮 —— 提示文字要据此避让（按钮固定在 gridY+40..+60）
        xiaoyu$hasPagination = candidates.size() > XIAOYU_PLAYERS_PER_PAGE;
    }

    /**
     * 太渊上卿的头像网格：**只显示已标记的玩家**（≤3 个，不需要分页）。
     *
     * <p>用户 2026-10-20 定案：点头像 → 远距离附身；附身中再点 → 切换宿主（15 秒冷却）。
     */
    @Unique
    private void xiaoyu$addTaiyuanHeads(Minecraft minecraft) {
        TaiyuanRoleData data = TaiyuanClientSupport.localData();
        if (data == null || data.getMarks().isEmpty()) {
            return;
        }
        // 只有「正常 / 附身中」两种状态可以点头像（游魂、里世界都不行）
        if (data.getState() != TaiyuanRoleData.State.NORMAL
                && data.getState() != TaiyuanRoleData.State.POSSESSING) {
            return;
        }
        List<PlayerInfo> marked = new ArrayList<>();
        for (PlayerInfo info : minecraft.getConnection().getListedOnlinePlayers()) {
            if (data.isMarked(info.getProfile().getId())) {
                marked.add(info);
            }
        }
        if (marked.isEmpty()) {
            return;
        }
        int gridY = xiaoyu$gridY();
        int totalWidth = marked.size() * XIAOYU_TAIYUAN_SPACING
                - (XIAOYU_TAIYUAN_SPACING - TaiyuanHeadWidget.SIZE);
        int startX = (this.width - totalWidth) / 2;
        for (int i = 0; i < marked.size(); i++) {
            TaiyuanHeadWidget widget = new TaiyuanHeadWidget(
                    startX + i * XIAOYU_TAIYUAN_SPACING, gridY, marked.get(i));
            ((ScreenInvoker) this).xiaoyu$addRenderableWidget(widget);
            xiaoyu$taiyuanHeads().add(widget);
        }
    }

    /**
     * 酒狐的头像网格：**只显示喂过自己的玩家**（已认主则只显示主人那一张）。
     *
     * <p>为什么只显示喂过的人：主仆关系的门槛就是「喂食者」——没喂过的人不该出现在候选里，
     * 否则玩家会以为随便点谁都能认主。服务端 {@code JiuhuMechanics#bindMaster} 也会再校验。
     */
    @Unique
    private void xiaoyu$addJiuhuHeads(Minecraft minecraft) {
        net.xiaoyu.addon.role.state.JiuhuRoleData data = net.xiaoyu.addon.client.JiuhuClientSupport.localData();
        if (data == null || minecraft.getConnection() == null) {
            return;
        }
        List<PlayerInfo> shown = new ArrayList<>();
        if (data.hasMaster()) {
            for (PlayerInfo info : minecraft.getConnection().getListedOnlinePlayers()) {
                if (info.getProfile().getId().equals(data.getMaster())) {
                    shown.add(info);
                    break;
                }
            }
        } else if (!data.getFedBy().isEmpty()) {
            for (PlayerInfo info : minecraft.getConnection().getListedOnlinePlayers()) {
                if (data.isFedBy(info.getProfile().getId())) {
                    shown.add(info);
                }
            }
        }
        if (shown.isEmpty()) {
            return;
        }
        int gridY = xiaoyu$gridY();
        int totalWidth = shown.size() * XIAOYU_TAIYUAN_SPACING
                - (XIAOYU_TAIYUAN_SPACING - net.xiaoyu.addon.client.JiuhuHeadWidget.SIZE);
        int startX = (this.width - totalWidth) / 2;
        for (int i = 0; i < shown.size(); i++) {
            net.xiaoyu.addon.client.JiuhuHeadWidget widget = new net.xiaoyu.addon.client.JiuhuHeadWidget(
                    startX + i * XIAOYU_TAIYUAN_SPACING, gridY, shown.get(i));
            ((ScreenInvoker) this).xiaoyu$addRenderableWidget(widget);
            xiaoyu$jiuhuHeads().add(widget);
        }
    }

    /**
     * 画提示文字（告诉玩家点头像能变形）。
     *
     * <p>⚠️ 位置：**头像框的下方**，且不压住框。
     * 头像框（{@code POISON} 精灵）比头像本身向四周外扩 {@code FRAME_PAD=7} 像素，
     * 所以框的下边缘是 {@code y + SIZE + FRAME_PAD}；之前用 {@code centerY + 108}
     * （= 框下边缘 + 5）会紧贴甚至压住框的下边框与「已死亡/杀手同伙」那行字
     * （用户 2026-10-19 反馈「挡住头像」）。现在改成从框下边缘量：
     *
     * <ul>
     * <li>**单页**（≤8 人，没有分页按钮）：框下边缘 + 13 —— 让开那行状态文字（到 +12 结束）；</li>
     * <li>**多页**：官方 {@code PlayerPaginationHelper} 把「上一页/下一页」按钮放在
     *     {@code y+40..y+60}，所以提示文字挪到 {@code y+64} 之下，避免压住按钮。</li>
     * </ul>
     */
    @Inject(method = "render", at = @At("TAIL"))
    private void xiaoyu$drawHint(GuiGraphics graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (YaqiClientSupport.isLocalPlayerResting()) {
            return;
        }
        // ② 太渊上卿：头像框下方的附身提示
        if (TaiyuanClientSupport.isLocalPlayerTaiyuan()) {
            if (xiaoyu$taiyuanHeads().isEmpty()) {
                return;
            }
            Component tyHint = Component.translatable("hud.xiaoyu.taiyuan.pick_host");
            int tyWidth = this.font.width(tyHint);
            int tyY = Math.min(
                    TaiyuanHeadWidget.frameBottom(xiaoyu$gridY()) + 8, this.height - 12);
            graphics.drawString(this.font, tyHint, (this.width - tyWidth) / 2, tyY,
                    Color.getHSBColor(0.78f, 0.55f, 0.90f).getRGB(), true);
            return;
        }
        // ③ 酒狐：头像框下方的认主提示
        if (net.xiaoyu.addon.client.JiuhuClientSupport.isLocalPlayerJiuhu()) {
            if (xiaoyu$jiuhuHeads().isEmpty()) {
                return;
            }
            net.xiaoyu.addon.role.state.JiuhuRoleData jhData =
                    net.xiaoyu.addon.client.JiuhuClientSupport.localData();
            Component jhHint = Component.translatable(jhData != null && jhData.hasMaster()
                    ? "hud.xiaoyu.jiuhu.master_bound"
                    : "hud.xiaoyu.jiuhu.pick_master");
            int jhWidth = this.font.width(jhHint);
            int jhY = Math.min(
                    net.xiaoyu.addon.client.JiuhuHeadWidget.frameBottom(xiaoyu$gridY()) + 8,
                    this.height - 12);
            graphics.drawString(this.font, jhHint, (this.width - jhWidth) / 2, jhY,
                    Color.getHSBColor(0.09f, 0.55f, 0.95f).getRGB(), true);
            return;
        }
        // ① 妖姬
        if (!YaqiClientSupport.canUseYaqiInventoryGrid(Minecraft.getInstance().player)) {
            return;
        }
        Component hint = Component.translatable("hud.xiaoyu.yaoji.pick_target");
        int textWidth = this.font.width(hint);
        int gridY = xiaoyu$gridY();

        // 状态文字（已死亡 / 杀手同伙）占「框下边缘 + 2」起的一行，约 11px 高
        int belowStatusLine = YaqiPlayerHeadWidget.frameBottom(gridY) + 13;
        int y = xiaoyu$hasPagination ? gridY + 64 : belowStatusLine;
        // 屏幕太矮时兜底，别画到可视区外
        y = Math.min(y, this.height - 12);

        graphics.drawString(this.font, hint, (this.width - textWidth) / 2,
                y, Color.getHSBColor(0.75f, 0.45f, 0.85f).getRGB(), true);
    }
}
