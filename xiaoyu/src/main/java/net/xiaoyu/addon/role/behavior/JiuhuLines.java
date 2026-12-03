package net.xiaoyu.addon.role.behavior;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
/**
 * 酒狐的台词表（27 条，已按语音内容转写并人工核对，见 {@code docs/jiuhu-design.md} §9.2）。
 *
 * <h2>为什么台词走聊天栏而不是自己画气泡</h2>
 * 两个整合包都自带 {@code talkbubbles-1.0.8}（纯客户端 mod）：它挂在聊天 HUD 上，从**每条聊天
 * 消息的文字**里解析出一个玩家名 → 查 UUID → 把剩下的文字画到该玩家头顶。
 * 所以服务端只要广播一条 {@code 玩家名 + 空格 + 台词} 的系统消息，气泡就自动出现了，
 * 不需要我们写渲染器（用户 m00849 确认走这条路）。
 *
 * <p>三条硬约束（写错就不出气泡）：
 * 人名必须是**真实 MC 名**、必须放在**最前面**、用空格分隔；台词里不能再出现别的玩家名。
 *
 * <h2>语音</h2>
 * 语音（LittleMaid_PEKO，27 个 ogg）在第四阶段接：这里已经按场景把文件名记下来，
 * 接的时候只需要把 {@code sounds.json} 与文件加进资源包，再在 {@link #speak} 里发
 * {@code ClientboundSoundPacket}（16 格内）。
 */
public final class JiuhuLines {

    /** 一句台词：语言键后缀 + 对应语音文件（相对 {@code assets/xiaoyu/sounds/}，不含扩展名）。 */
    public record Line(String id, String sound) {
    }

    /** 场景 → 候选台词。 */
    private static final Map<String, List<Line>> SCENES = new LinkedHashMap<>();

    static {
        // 开局登场（环境/夜）
        put("join", line("night1", "jiuhu/environment/night1"));
        // 被投喂
        put("feed",
                line("feed10", "jiuhu/mode/feed10"),
                line("feed11", "jiuhu/mode/feed11"),
                line("feed1", "jiuhu/mode/feed1"));
        // 缔结契约（认主）
        put("bind",
                line("tamed5", "jiuhu/ai/tamed5"),
                line("tamed10", "jiuhu/ai/tamed10"),
                line("tamed2", "jiuhu/ai/tamed2"));
        // 索要食物（刷到吃喝任务时的头顶喊话）
        put("beg",
                line("idle62", "jiuhu/mode/idle62"),
                line("idle66", "jiuhu/mode/idle66"),
                line("idle68", "jiuhu/mode/idle68"),
                line("idle77", "jiuhu/mode/idle77"));
        // 好感 +1
        put("favor_up",
                line("idle15", "jiuhu/mode/idle15"),
                line("idle23", "jiuhu/mode/idle23"));
        // 好感 −1（主人喂错）
        put("favor_down", line("death4", "jiuhu/ai/death4"));
        // 满级 Lv5
        put("max_level", line("idle19", "jiuhu/mode/idle19"));
        // 棋局
        put("gomoku_start", line("idle29", "jiuhu/mode/idle29"));
        put("gomoku_win", line("find_target8", "jiuhu/ai/find_target8"));
        put("gomoku_lose", line("idle17", "jiuhu/mode/idle17"));
        // 阵亡
        put("death",
                line("death12", "jiuhu/ai/death12"),
                line("death13", "jiuhu/ai/death13"));
        // 墓碑等待
        put("tomb_wait",
                line("death21", "jiuhu/ai/death21"),
                line("death7", "jiuhu/ai/death7"));
        // 被复活
        put("revive", line("morning7", "jiuhu/environment/morning7"));
        // 蛋糕变身
        put("cake", line("tamed1", "jiuhu/ai/tamed1"));
        // 回合结束
        put("round_end", line("night10", "jiuhu/environment/night10"));
    }

    private JiuhuLines() {
    }

    private static Line line(String id, String sound) {
        return new Line(id, sound);
    }

    private static void put(String scene, Line... lines) {
        SCENES.put(scene, List.of(lines));
    }

    /**
     * 让某个玩家「说一句」该场景的台词。
     *
     * <p>同一个场景有多条时随机挑，并且**尽量不连续重复**（用 {@link JiuhuRoleData#getLastLineKey()}）。
     * 注意：台词是**所有人都能在聊天栏看到**的（这是设计，不是泄露 —— 气泡本来就全场可见）。
     */
    public static void speak(ServerPlayer speaker, String scene) {
        if (speaker == null || scene == null) {
            return;
        }
        List<Line> candidates = SCENES.get(scene);
        if (candidates == null || candidates.isEmpty()) {
            return;
        }
        JiuhuRoleData data = JiuhuRoles.data(speaker);
        String last = data == null ? "" : data.getLastLineKey();

        Line picked;
        if (candidates.size() == 1) {
            picked = candidates.get(0);
        } else {
            // 候选里排除上一条，避免「同一句连着放两遍」；全被排除时退回全集。
            List<Line> pool = candidates.stream()
                    .filter(l -> !l.id().equals(last))
                    .toList();
            if (pool.isEmpty()) {
                pool = candidates;
            }
            picked = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        }

        if (data != null) {
            data.setLastLineKey(picked.id());
            data.sync();
        }

        Component message = Component.literal(speaker.getName().getString() + " ")
                .append(Component.translatable("chat.xiaoyu.jiuhu." + picked.id()));
        if (speaker.getServer() != null) {
            speaker.getServer().getPlayerList().broadcastSystemMessage(message, false);
        }
        // 语音：第四阶段（sounds.json + ClientboundSoundPacket，16 格内）
        playVoice(speaker, picked);
    }

    /** 全部语音资源路径（供 {@link net.xiaoyu.addon.sound.JiuhuSounds} 批量注册音效事件）。 */
    public static java.util.Set<String> soundPaths() {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (List<Line> lines : SCENES.values()) {
            for (Line line : lines) {
                out.add(line.sound());
            }
        }
        return out;
    }

    /** 语音占位：第四阶段实现。 */
    private static void playVoice(ServerPlayer speaker, Line line) {
        // 16 格半径：playSound 的传播距离 = volume * 16，所以 volume=1.0 正好 16 格。
        if (speaker.level() instanceof net.minecraft.server.level.ServerLevel level) {
            net.minecraft.sounds.SoundEvent event = net.xiaoyu.addon.sound.JiuhuSounds.get(line.sound());
            if (event != null) {
                level.playSound(null, speaker.getX(), speaker.getY(), speaker.getZ(), event,
                        net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, 1.0F);
            }
        }
    }
}
