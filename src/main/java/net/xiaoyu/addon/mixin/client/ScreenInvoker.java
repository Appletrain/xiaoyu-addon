package net.xiaoyu.addon.mixin.client;

import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 访问器 Mixin：把 vanilla {@code Screen#addRenderableWidget} 的
 * {@code protected} 可见性暴露出来。
 *
 * <p>为什么需要：{@code InventoryPlayerGridMixin} 要往
 * {@code LimitedInventoryScreen}（继承链 {@code AbstractContainerScreen} → {@code Screen}）
 * 里追加玩家头像控件，但该方法在 {@code Screen} 里是 {@code protected}，
 * 无法通过 {@code (Object) this} 强转访问（编译报错就是
 * 「addRenderableWidget(T) 在 Screen 中是 protected 访问控制」）。
 *
 * <p>源 Mod 的 {@code MorphlingScreenMixin} 是用「让 mixin 类继承
 * {@code LimitedHandledScreen}」绕开的；但那样要一并转发
 * {@code addDrawableChild} / {@code removeDrawableChild} / {@code clearWidgets} /
 * {@code clearChildren} 四个方法。这里改用标准的 {@code @Invoker} 访问器，
 * 只暴露这一个方法，改动面小得多，也不影响任何现有行为。
 *
 * <p>⚠️ vanilla 的原始签名泛型约束是 {@code T extends GuiEventListener & Renderable &
 * GuiEventListener}（重复的 {@code GuiEventListener} 是它的笔误）。访问器声明成
 * {@code T extends GuiEventListener & Renderable} 与擦除后的描述符一致，可以正常匹配。
 */
@Mixin(Screen.class)
public interface ScreenInvoker {

    /** 暴露 {@code Screen#addRenderableWidget}。 */
    @Invoker("addRenderableWidget")
    <T extends GuiEventListener & Renderable> T xiaoyu$addRenderableWidget(T widget);
}
