package net.xiaoyu.addon.role.behavior;

import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.XiaoyuEffects;
import org.agmas.noellesroles.init.ModEffects;

import net.xiaoyu.addon.role.action.JiuhuGomoku;
import net.xiaoyu.addon.role.catalog.AddonRoles;
/**
 * 对局结束时的**统一清扫入口**。
 *
 * <h2>为什么需要这个类</h2>
 * 本模组的三套机制（长虹仙 / 妖姬 / 太渊+游魂）各自维护了服务端静态表、MobEffect、身体标志
 * 和客户端渲染状态。对局结束时如果只清「当前还是这个职业的人」，那么：
 * <ul>
 *   <li>刚被换掉职业 / 刚阵亡转旁观 / 刚好在那一 tick 脱离的人 —— 状态漏清；</li>
 *   <li>受害者身上的效果（妖姬变形的禁麦/禁技能/禁背包）根本不归角色 tick 管 —— 从来没清过；</li>
 *   <li>静态表（{@code POSSESSED_BY} / {@code HOLDING_BY} / {@code ACTIVE}）是进程级的 ——
 *       下一局还在。</li>
 * </ul>
 * 2026-10-24 用户实测「很多效果结束对局还会残留，刚刚的语音连接就是一个」就是这个原因。
 *
 * <h2>调度方式</h2>
 * {@link #tick(MinecraftServer, boolean)} 每 tick 被调用：
 * <ul>
 *   <li>对局进行中：不做任何事，只把 {@link #armed} 复位，等待下一次结束；</li>
 *   <li>结束那一 tick 起：先跑一次**全量**清扫（{@link #fullSweep}），之后每 tick 只跑
 *       太渊那边「按脏标记」的轻量兜底（幂等，且不会给全场刷数据包）。</li>
 * </ul>
 * 全量清扫只跑一次是关键：里面会给所有人发相机复位包，每 tick 发一次会刷包。
 */
public final class AddonRoundCleanup {

    /** 下一次「对局结束」是否需要跑全量清扫。 */
    private static boolean armed = true;

    /** 上一 tick 是否在对局中（用来识别「新一局开始」，见 {@link #tick}）。 */
    private static boolean wasRunning = false;

    private AddonRoundCleanup() {
    }

    /**
     * 每 tick 调用一次。
     *
     * @param server  服务端
     * @param running 当前是否有对局在跑
     */
    public static void tick(MinecraftServer server, boolean running) {
        if (server == null) {
            return;
        }
        if (running) {
            if (!wasRunning) {
                // 新一局开始：把上一局的倒戈者名单连客户端一起清掉。
                // 放在这里而不是结束时，是因为结束画面还要按名单把倒戈者排进杀手栏（见 Traitors#reset）。
                Traitors.reset(server);
            }
            wasRunning = true;
            armed = true;
            return;
        }
        wasRunning = false;
        if (armed) {
            armed = false;
            fullSweep(server);
        }
        // 轻量兜底：只动「身上还留着本模组状态」的人（cleanupForRoundEnd 内部自己判脏）
        TaiyuanMechanics.cleanupForRoundEnd(server);
    }

    /** 一次性全量清扫。**只在对局结束的第一次 tick 执行**。 */
    private static void fullSweep(MinecraftServer server) {
        // ⓪ 假世真界：还在观测窗里的快照全部作废（否则跨局残留的 Cast 会在下一局误触发回溯）
        FalseRealmManager.clearAll();
        // ⓪b 万法符：还在等「聊天框输入文本」的等待态作废，否则下一句聊天会被当成技能参数吃掉
        net.xiaoyu.addon.item.WanfaChatCast.clear();
        // ⓪c 倒戈者名单：静态表是进程级的，不清会把上一局的「杀手侧」带到下一局。
        // 这里只清服务端那份；客户端的副本留到下一局开始再清（结束画面要按它把倒戈者排进杀手栏，
        // 见 Traitors#reset 的说明），所以这里**不要**顺手 sync。
        Traitors.clear();
        // ⓪d 荒的「本局死过」名单：不清会把上一局的尸体当成可复活
        WanyeBloodMechanic.clearDeaths();
        // ⓪e 万法符的「下次可用时刻」：key 是玩家 UUID，跨局留着会让下一局一开局就提示冷却中
        net.xiaoyu.addon.item.WanfaTalismanCopiedItem.clearCooldowns();
        net.xiaoyu.addon.item.WanfaTalismanItem.clearCopyCooldowns();
        // ① 妖姬：受害者身上的动物形态 + 三个限制效果 + 客户端模型
        net.xiaoyu.addon.event.YaqiEvents.clearRoundAnimals(server);
        // ② 皮肤：夺舍借来的皮肤（离线玩家由 restoreIfRoundOver 内部跳过）
        SkinBorrow.restoreIfRoundOver(server, false);
        // ②b 假名：夺舍后头顶显示的是宿主的名字，结束必须变回来（用户 2026-10-24）
        DisguiseNames.restoreIfRoundOver(server, false);
        // ②c 酒狐：拆墓碑、解相机锁、清角色数据（否则旁观者还锁在墓碑上）
        JiuhuMechanics.cleanupRoundEnd(server);
        // ②d 酒狐：五子棋棋盘不留到下一局
        JiuhuGomoku.clearAll(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // ③ 长虹仙：鱼跃龙门跳跃效果 / 觉醒 / 日月光环高亮 / 黑灯窗口时间戳
            AddonRoles.clearRoundState(player);
            // ④ 通用效果清扫（三种角色各自可能挂在"别人"身上的效果也在这里兜住）
            stripRoundEffects(player);
            // ⑤ 身体标志：隐形 / 无敌 / 无碰撞（附身、游魂都会设，漏还原会跟到下一局）
            player.setInvisible(false);
            player.setInvulnerable(false);
            player.noPhysics = false;
            // ⑥ 相机：附身/游魂用 ClientboundSetCameraPacket 把视角挂到别人身上，
            //    不清的话大厅里视角还锁在别人背后。
            if (player.connection != null) {
                player.connection.send(new ClientboundSetCameraPacket(player));
            }
        }
        XiaoyuAddon.LOGGER.info("[xiaoyu] 对局结束全量清扫完成（玩家 {} 名）",
                server.getPlayerList().getPlayers().size());
    }

    /**
     * 摘掉本模组在对局内可能挂上去的**全部**效果。
     *
     * <p>清单是"穷举"写法：漏一个就会带着这个效果进大厅（用户实测过禁麦、禁背包、发光、
     * 跳跃加成各自残留）。对局已结束，这些效果没有一个是该留的。
     */
    public static void stripRoundEffects(ServerPlayer player) {
        // 本模组自定义效果
        player.removeEffect(XiaoyuEffects.HIDDEN);
        player.removeEffect(XiaoyuEffects.WRAITH);
        player.removeEffect(XiaoyuEffects.HELD);
        // 源 Mod 的禁用类效果（附身/里世界/游魂/妖姬变形都会用到）
        player.removeEffect(ModEffects.MOVE_BANED);
        player.removeEffect(ModEffects.CHAT_BAN);
        player.removeEffect(ModEffects.SKILL_BANED);
        player.removeEffect(ModEffects.USED_BANED);
        player.removeEffect(ModEffects.INVENTORY_BANED);
        player.removeEffect(ModEffects.VOICE_SILENCE);
        player.removeEffect(ModEffects.NOSTALGIST_BACKWORLD);
        // 原版效果：隐身 / 速度（里世界）/ 跳跃（鱼跃龙门）/ 发光（日月光环）/ 夜视（破暗之光）
        player.removeEffect(MobEffects.INVISIBILITY);
        player.removeEffect(MobEffects.MOVEMENT_SPEED);
        player.removeEffect(MobEffects.JUMP);
        player.removeEffect(MobEffects.GLOWING);
        player.removeEffect(MobEffects.NIGHT_VISION);
    }
}
