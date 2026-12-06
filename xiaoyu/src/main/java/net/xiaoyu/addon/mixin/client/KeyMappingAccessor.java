package net.xiaoyu.addon.mixin.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * 访问器 Mixin：读出 {@link KeyMapping} 当前绑定的按键。
 *
 * <p>为什么需要：1.21.1 的 {@code KeyMapping} 只有 {@code getDefaultKey()}，
 * 没有 {@code getKey()}——但玩家可以在「控制」里改键，我们要按**当前**绑定轮询 GLFW
 * （见 {@code TaiyuanControlKeys} 类注释：原版一个键只能挂一个 KeyMapping，
 * 我们的 mapping 永远收不到 click，只能自己读键状态）。
 *
 * <p>只为读一个字段，不改任何行为，所以用 {@code @Accessor} 而不是 {@code @Inject}。
 */
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {

    /** 当前绑定的按键（改键后随之变化，不是默认键）。 */
    @Accessor("key")
    InputConstants.Key xiaoyu$key();
}
