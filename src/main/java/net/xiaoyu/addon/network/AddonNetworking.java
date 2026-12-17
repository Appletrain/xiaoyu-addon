package net.xiaoyu.addon.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/**
 * 本模组网络包的注册中心。
 *
 * <p>在 {@link net.xiaoyu.addon.XiaoyuAddon#onInitialize()} 里调一次。
 *
 * <p>⚠️ 方向必须对：
 * <ul>
 * <li>{@code playC2S} —— 客户端发起（妖姬点头像请求变形）；</li>
 * <li>{@code playS2C} —— 服务端下发（动物形态同步）。</li>
 * </ul>
 * 注册错方向会导致包在运行时被静默丢弃（不报错，很难查），所以这里集中注册、只此一处。
 */
public final class AddonNetworking {

    private AddonNetworking() {
    }

    /** 注册全部 payload 类型（两端都要执行：common 入口）。 */
    public static void registerPayloads() {
        PayloadTypeRegistry.playC2S().register(
                YaqiTransformC2SPacket.ID, YaqiTransformC2SPacket.CODEC);
        PayloadTypeRegistry.playS2C().register(
                YaqiAnimalSyncPayload.ID, YaqiAnimalSyncPayload.CODEC);
        // 太渊上卿：背包点头像 → 请求附身/切换宿主（C2S）
        PayloadTypeRegistry.playC2S().register(
                TaiyuanPossessC2S.ID, TaiyuanPossessC2S.CODEC);
        // 附身中按 G 主动脱离（旁观者不走技能链）
        PayloadTypeRegistry.playC2S().register(
                TaiyuanDetachC2S.ID, TaiyuanDetachC2S.CODEC);
        // 太渊/游魂：破解进度（对视 / 蹲守）→ 给观察者画 HUD 进度条（S2C）
        PayloadTypeRegistry.playS2C().register(
                TaiyuanWatchS2C.ID, TaiyuanWatchS2C.CODEC);
        // 太渊：一次性特效（替抗闪光）（S2C）
        PayloadTypeRegistry.playS2C().register(
                TaiyuanFxS2C.ID, TaiyuanFxS2C.CODEC);
        // 太渊：对局结束清除「借来的皮肤」（官方组件空 tag 清不掉的补丁）（S2C）
        PayloadTypeRegistry.playS2C().register(
                SkinClearS2C.ID, SkinClearS2C.CODEC);
        // 太渊/游魂：夺舍后的假名（空串 = 复原）（S2C）
        PayloadTypeRegistry.playS2C().register(
                DisguiseNameS2C.ID, DisguiseNameS2C.CODEC);
        // 酒狐：向每位观察者同步狐狸外观与需要模糊名称的 UUID（S2C）
        PayloadTypeRegistry.playS2C().register(
                JiuhuNameVisibilityS2C.ID, JiuhuNameVisibilityS2C.CODEC);
        // 假世真界：倒带开始的灰窗遮罩（S2C）
        PayloadTypeRegistry.playS2C().register(
                FalseRealmFxS2C.ID, FalseRealmFxS2C.CODEC);
        // 荒/万业真血：倒戈者名单（S2C）—— 客户端本能高亮与结算分栏都要按它判阵营
        PayloadTypeRegistry.playS2C().register(
                TraitorListS2C.ID, TraitorListS2C.CODEC);
        // 调度终端：全角色刷新参数快照（S2C）与保存回写（C2S）
        PayloadTypeRegistry.playS2C().register(
                DispatchSnapshotS2C.ID, DispatchSnapshotS2C.CODEC);
        PayloadTypeRegistry.playC2S().register(
                DispatchApplyC2S.ID, DispatchApplyC2S.CODEC);
        // 酒狐：E 面板点头像 → 认主（C2S）
        PayloadTypeRegistry.playC2S().register(
                JiuhuBindC2S.ID, JiuhuBindC2S.CODEC);
    }
}
