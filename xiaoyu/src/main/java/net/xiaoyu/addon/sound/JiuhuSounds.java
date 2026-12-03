package net.xiaoyu.addon.sound;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.behavior.JiuhuLines;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 酒狐语音（LittleMaid_PEKO，25 个 ogg）。
 *
 * <p>为什么批量注册而不是一条一条写常量：台词表 {@link JiuhuLines} 已经按场景列好了
 * 每条台词对应的语音路径，这里直接跟着它走，台词表加一句就自动多一个音效事件，不会两边漏。
 *
 * <p>资源侧：{@code assets/xiaoyu/sounds/jiuhu/**.ogg} + {@code assets/xiaoyu/sounds.json}
 * （键是去掉 {@code xiaoyu:} 的路径，例如 {@code jiuhu/ai/tamed5}）。
 *
 * <p>授权：语音包 BOOTH 1903163（tamemaru / CV 秋野かえで，LittleMaid_PEKO），
 * 作者允许嵌入自制 Minecraft MOD 发布、允许剪辑与加效果；禁止整包转载与自称原创。
 * 署名见 `README.md` §12 与 `docs/jiuhu-design.md` §9.3。
 */
public final class JiuhuSounds {

    private static final Map<String, SoundEvent> BY_PATH = new LinkedHashMap<>();

    private JiuhuSounds() {
    }

    /** 在主入口 onInitialize() 里、{@link AddonSounds#register()} 之后调用。 */
    public static void register() {
        for (String path : JiuhuLines.soundPaths()) {
            if (BY_PATH.containsKey(path)) {
                continue;
            }
            ResourceLocation id = XiaoyuAddon.id(path);
            SoundEvent event = Registry.register(BuiltInRegistries.SOUND_EVENT, id,
                    SoundEvent.createVariableRangeEvent(id));
            BY_PATH.put(path, event);
        }
        XiaoyuAddon.LOGGER.info("[xiaoyu] 酒狐语音注册完成: {} 条", BY_PATH.size());
    }

    /** 取某条语音的音效事件；没注册就返回 null（台词照常显示，只是没声音）。 */
    public static SoundEvent get(String path) {
        return BY_PATH.get(path);
    }
}
