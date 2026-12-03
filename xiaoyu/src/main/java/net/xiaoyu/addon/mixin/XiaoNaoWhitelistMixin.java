package net.xiaoyu.addon.mixin;

import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.item.SanzhenSwordItem;
import org.agmas.noellesroles.init.XiaoNaoHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 小脑惩罚的死因白名单补一条：把三真剑的阵亡原因算作「可触发小脑」。
 *
 * <h2>为什么需要它（2026-11-01）</h2>
 * {@code XiaoNaoHandler.isXiaoNaoReason(...)} 是一串 {@code deathReason.getPath().equals(...)}
 * 的硬编码白名单（{@code XiaoNaoHandler.java:116-160}），不在表里的死因会在
 * {@code TeamKillViolationHandler} 之前就 return ⇒ 警长误杀好人完全不罚。
 * 三真剑原来传物品 id（path {@code sanzhen_sword}），正好落在表外 —— 这就是
 * 「高小弟没有小脑惩罚」的根因。
 *
 * <h2>为什么是 Mixin，而不是别的手段</h2>
 * <ul>
 * <li>没有对应事件/API：{@code isXiaoNaoReason} 是普通静态工具方法，官方没开钩子；</li>
 * <li>替代方案一是「借别人的死因 id」——那小脑能罚了，但尸体提示/回放会显示成别人的武器
 *     （实际踩过：显示成绯想之剑），玩家读不懂自己怎么死的；</li>
 * <li>替代方案二是「自己复刻惩罚」——要重写配置开关 {@code accidentalKillPunishment}、
 *     OP 豁免、3 次违规累计、游客/家族/复仇者等豁免，任何一处与官方漂移都会变成
 *     「该罚的不罚 / 不该罚的乱罚」。所以只补白名单这一条，其余全部交回官方管线。</li>
 * </ul>
 *
 * <p>注射点选 {@code HEAD} + {@code cancellable}：命中我们自己的死因就直接返回 {@code true}，
 * 官方原有逻辑（含其它 id 的判定）一律不动。
 */
@Mixin(XiaoNaoHandler.class)
public class XiaoNaoWhitelistMixin {

    @Inject(method = "isXiaoNaoReason", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$allowSanzhenSword(ResourceLocation deathReason, CallbackInfoReturnable<Boolean> cir) {
        if (deathReason != null && SanzhenSwordItem.DEATH_REASON.equals(deathReason)) {
            cir.setReturnValue(true);
        }
    }
}
