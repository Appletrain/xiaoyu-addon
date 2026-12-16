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
 * <li>鸡形态额外获得缓降效果。其他动物形态目前只改变外观。</li>
 * </ul>
 *
 * <p>玩家仍使用玩家移动逻辑。动物动画来自客户端假实体的原版模型，只有鸡形态额外应用缓降。
 *
 * <p>⚠️ 本枚举的 {@code ordinal()} 会被写进同步 NBT / 网络包，**只能在末尾追加**，
 * 不能插入或重排，否则旧存档的动物种类会错位。
 */
public enum AnimalForm {

    /** 鸡：缓降。 */
    CHICKEN(EntityType.CHICKEN, "chicken"),

    /** 猪：只改变外观。 */
    PIG(EntityType.PIG, "pig"),

    /** 猫：只改变外观。 */
    CAT(EntityType.CAT, "cat"),

    /** 狗：只改变外观。 */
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
