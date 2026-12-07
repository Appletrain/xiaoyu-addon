package net.xiaoyu.addon.role.catalog;

import com.habitrain.core.api.role.v2.RoleExtensionEntrypoint;
import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import net.xiaoyu.addon.XiaoyuAddon;

import net.xiaoyu.addon.role.action.AddonSkills;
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
 * <h2>初始化与事务时序</h2>
 * <p>Fabric 通常按依赖序在 {@code XiaoyuAddon.onInitialize()} 之前或之后初始化
 * {@code habitrain_core}，而在集成服/专用服上 Core 往往先于 {@code XiaoyuAddon.onInitialize()}
 * 回调本 {@link #register}（此时物品/音效已注册或 {@code AddonSkills} 通过懒初始化补齐定义）。</p>
 *
 * <h2>硬性约束</h2>
 * <ol>
 * <li>本方法在 Core 的 {@code ProviderRegistrationTransaction} 事务中执行，<b>只做纯声明</b>（调用
 *     {@code registrar.add(RoleDefinition)}），严禁写入全局职业引用、绑定伴生关系或写配置文件，
 *     避免事务回滚后留下半初始化状态；</li>
 * <li>全局引用绑定、伴生关系挂载、{@code spawninfo} 补写与技能完整性冒烟校验统一在 Core 事务
 *     提交后通过 {@link AddonRoles#bindCommittedRolesIfReady(String)} 幂等完成；</li>
 * <li>只使用回调参数提供的 registrar，绝不调用全局 {@code RoleExtensionApi.instance().registrar()}；</li>
 * <li>provider 类必须有 public 无参构造器，{@link #requiresClient()} 返回 false。</li>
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
        XiaoyuAddon.LOGGER.info("[xiaoyu] habitrain v2 provider 回调开始：纯声明 8 个角色扩展（等待 Core 事务提交）");
        AddonRoles.registerViaHabitrain(registrar);
    }
}
