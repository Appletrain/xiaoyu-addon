package net.xiaoyu.addon.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * 服务端/公共 Mixin 配置插件。
 *
 * <p>主配置文件 {@code xiaoyu.mixins.json} 已改为 {@code required=true}，
 * 仅对可选的 SimpleVoiceChat 语音隔离 {@link VoiceIsolationMixin} 按类路径探测条件启用，
 * 避免无语音模组测试服启动崩溃或核心 Mixin 静默失效。</p>
 */
public final class XiaoyuMixinPlugin implements IMixinConfigPlugin {

    private boolean voicechatAvailable;

    @Override
    public void onLoad(String mixinPackage) {
        ClassLoader cl = XiaoyuMixinPlugin.class.getClassLoader();
        this.voicechatAvailable = cl != null
                && cl.getResource("de/maxhenkel/voicechat/api/VoicechatConnection.class") != null
                && cl.getResource("org/agmas/noellesroles/voice/NoellesrolesVoiceChatPlugin.class") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName != null && mixinClassName.endsWith(".VoiceIsolationMixin")) {
            return voicechatAvailable;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
