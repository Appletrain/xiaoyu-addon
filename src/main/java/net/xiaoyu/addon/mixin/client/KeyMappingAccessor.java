package net.xiaoyu.addon.mixin.client;

import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 访问器 Mixin：暴露原版 {@link KeyMapping#clickCount}。
 *
 * <p>为什么需要：太渊上卿在「里世界」状态挂有源 Mod 的 {@code SKILL_BANED}，
 * 源 Mod 的 {@code MobEffectKeyMixin} 会在 {@code KeyMapping#consumeClick()} 返回时将其强制改为
 * {@code false}，但原版按键点击仍会正常累加 {@code clickCount}。
 * 借助本访问器，{@link net.xiaoyu.addon.client.TaiyuanControlKeys} 可在
 * {@code START_CLIENT_TICK} 抢先读取并清零 {@code NoellesrolesClient.abilityBind} 的点击计数，
 * 既避免附身期间被 {@code NoellesrolesClient} 抢先吞键，也让里世界期间按 G 提前退出不被
 * {@code SKILL_BANED} 误挡。
 */
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {

    @Accessor("clickCount")
    int xiaoyu$getClickCount();

    @Accessor("clickCount")
    void xiaoyu$setClickCount(int count);
}
