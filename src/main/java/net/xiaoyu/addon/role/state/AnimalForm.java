package net.xiaoyu.addon.role.state;

import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;

/**
 * 妖姬能力①的「动物形态」物种表。
 *
 * <p>每次变形从这 4 种里**随机**抽一个。物种决定：
 * <ul>
 * <li>客户端用来渲染哪只原版动物（{@code EntityType} 必须是**原版就有**的，
 * 这样我们不用注册自定义实体 —— 做法照搬源 Mod 的皮革噶得
 * {@code LeatherPigDisguiseRenderer}：客户端 {@code EntityType.PIG.create(level)}
 * 造一只**不入世界**的假实体，只借它的模型和动画）；</li>
 * <li>变形期间给玩家的移动类效果，制造「不同动物手感不同」的差异。</li>
 * </ul>
 *
 * <p>⚠️ 这里能做到的只是**手感差异**（速度/跳跃/缓降）。玩家是同一套移动代码，
 * 「鸡真的蹦跳、猪真的摇摆」那种**动画**层面的差异来自假实体用的原版模型动画
 * （见客户端渲染器），不是改玩家移动逻辑。
 *
 * <p>⚠️ 本枚举的 {@code ordinal()} 会被写进同步 NBT / 网络包，**只能在末尾追加**，
 * 不能插入或重排，否则旧存档的动物种类会错位。
 */
public enum AnimalForm {

    /** 鸡：飘（缓降）+ 略慢 —— 用户定案「鸡的 SLOW_FALLING 可以给」。 */
    CHICKEN(EntityType.CHICKEN, "chicken"),

    /** 猪：原速略慢，最"笨重"的一档。 */
    PIG(EntityType.PIG, "pig"),

    /** 猫：跳得高，灵活。 */
    CAT(EntityType.CAT, "cat"),

    /** 狗：跑得最快。 */
    DOG(EntityType.WOLF, "dog");

    private final EntityType<?> entityType;
    private final String key;

    AnimalForm(EntityType<?> entityType, String key) {
        this.entityType = entityType;
        this.key = key;
    }

    /** 客户端渲染用的原版实体类型。 */
    public EntityType<?> entityType() {
        return entityType;
    }

    /** 翻译键后缀（{@code message.xiaoyu.yaoji.animal.<key>}）。 */
    public String key() {
        return key;
    }

    /** 显示名（走翻译键，禁止硬编码）。 */
    public Component displayName() {
        return Component.translatable("message.xiaoyu.yaoji.animal." + key);
    }

    /** 从 ordinal 安全还原（越界时回退到 PIG，绝不抛异常）。 */
    public static AnimalForm byOrdinal(int ordinal) {
        AnimalForm[] values = values();
        if (ordinal < 0 || ordinal >= values.length) {
            return PIG;
        }
        return values[ordinal];
    }

    /** 随机抽一个物种。 */
    public static AnimalForm random(RandomSource random) {
        return values()[random.nextInt(values().length)];
    }
}
