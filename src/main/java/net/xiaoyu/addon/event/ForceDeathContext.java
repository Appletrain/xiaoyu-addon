package net.xiaoyu.addon.event;

import net.minecraft.world.entity.player.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

/**
 * 暴露当前同步 {@code GameMode.killPlayer} 调用是否属于 forceDeath。
 *
 * <p>SRE 的死亡事件不携带 forceDeath 参数，但强制判死会忽略事件返回的取消结果。
 * 这个线程局部栈只在官方判死调用期间有效，并支持事件内嵌套触发另一名玩家的判死。
 */
public final class ForceDeathContext {
    private static final ThreadLocal<Deque<Frame>> FRAMES =
            ThreadLocal.withInitial(ArrayDeque::new);

    private ForceDeathContext() {
    }

    public static void push(Player victim, boolean forceDeath) {
        FRAMES.get().push(new Frame(victim == null ? null : victim.getUUID(), forceDeath));
    }

    public static void pop() {
        Deque<Frame> frames = FRAMES.get();
        if (!frames.isEmpty()) {
            frames.pop();
        }
        if (frames.isEmpty()) {
            FRAMES.remove();
        }
    }

    public static boolean isForced(Player victim) {
        return victim != null && isForced(victim.getUUID());
    }

    static boolean isForced(UUID victimId) {
        if (victimId == null) {
            return false;
        }
        Deque<Frame> frames = FRAMES.get();
        if (frames.isEmpty()) {
            FRAMES.remove();
            return false;
        }
        Frame frame = frames.peek();
        return frame != null && frame.forceDeath && victimId.equals(frame.victimId);
    }

    static void push(UUID victimId, boolean forceDeath) {
        FRAMES.get().push(new Frame(victimId, forceDeath));
    }

    private record Frame(UUID victimId, boolean forceDeath) {
    }
}
