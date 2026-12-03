package net.xiaoyu.addon.role.catalog;

import com.habitrain.core.api.role.v2.RoleExtensionEntrypoint;
import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 哈比列车核心（habitrain_core）角色扩展 API v2 的 **common provider**。
 *
 * <h2>为什么要有这个类</h2>
 * 本模组原来是「原生 SRE 附属」写法 —— 在 {@code XiaoyuAddon.onInitialize()} 里直接
 * {@code TMMRoles.registerRole(new EggRole(...))}。接入 habitrain v2 后改为**托管注册**：
 * Core 在它自己的 {@code onInitialize()} 里通过 Fabric 入口点
 * {@code habitrain:role_extensions} 发现本类，建立 provider 事务，然后回调
 * {@link #register(RoleExtensionRegistrar)}；我们必须**在回调参数 registrar 上**声明角色，
 * 不能自己去碰 {@code TMMRoles}（Core 内部会替我们调用 {@code TMMRoles.registerRole}）。
 *
 * <h2>时序（一手核对 habitrain_core-2.0.25 字节码）</h2>
 * <pre>
 * Fabric 主入口点按序调用 → com.habitrain.core.HabiTrainCore.onInitialize():
 *   ...
 *   invokedynamic → CoreLifecycleScope.run(() -&gt; RoleExtensionApi.loadProviders())   // ★ 发现并回调本类
 *   ...
 *   RoleExtensionRegistry.init()        // 建 registry
 * </pre>
 * 结论：**本类的 register() 一定晚于 {@code XiaoyuAddon.onInitialize()}**，
 * 所以 {@link AddonRoles#definition()} 里可以安全读取 onInitialize 阶段准备好的
 * 物品/音效/技能定义（它们已经在前面几步注册完毕）。
 *
 * <h2>硬性约束（照 SKILL.md 第 4 节，逐条核对过）</h2>
 * <ol>
 * <li>只使用回调参数提供的 registrar，绝不调用全局 {@code RoleExtensionApi.instance().registrar()}；</li>
 * <li>本回调批次是**事务**：抛出异常会让整批回滚，且诊断里不一定留下 INVALID 行 ——
 * 所以这里不 catch 任何异常，让问题暴露；</li>
 * <li>注册期**只做声明**，不执行实际玩法副作用（本类只是构造 RoleDefinition 对象）；</li>
 * <li>provider 类必须有 public 无参构造器，且**不能**在构造器/静态初始化里调运行时客户端 API。
 * 本类的构造器为空，{@link #requiresClient()} 返回 false（长虹仙没有受管客户端界面/皮肤声明）。</li>
 * </ol>
 *
 * <h2>关于 requiresClient()</h2>
 * 返回 false 表示本 provider 不需要客户端配套扩展。长虹仙的客户端表现
 * （转轮时钟 HUD、绿色透视框、弓朝向切换）全部由本模组**自己**的客户端入口点实现，
 * 没有使用 Core 的受管 HUD/Skin/Screen 声明，因此这里必须是 false ——
 * 声明 true 但没有对应的 {@code habitrain:role_client_extensions} provider 会导致
 * 客户端一致性校验失败。
 */
public final class HabitrainRoleProvider implements RoleExtensionEntrypoint {

    /** Fabric 会调用它；无参构造器是接口约定要求。 */
    public HabitrainRoleProvider() {
    }

    @Override
    public boolean requiresClient() {
        return false;
    }

    @Override
    public void register(RoleExtensionRegistrar registrar) {
        XiaoyuAddon.LOGGER.info("[xiaoyu] habitrain v2 provider 回调开始：声明角色 {}",
                AddonRoles.CHANGHONG_XIAN_ID);
        AddonRoles.registerViaHabitrain(registrar);
    }
}
