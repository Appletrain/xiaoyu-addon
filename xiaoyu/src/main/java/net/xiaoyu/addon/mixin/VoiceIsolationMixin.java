package net.xiaoyu.addon.mixin;

import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import net.minecraft.server.level.ServerPlayer;
import io.wifi.starrailexpress.game.GameUtils;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import org.agmas.noellesroles.voice.NoellesrolesVoiceChatPlugin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * 附身 / 游魂附身期间的**语音接线**。
 *
 * <p>用户 2026-10-24 定稿（v2，覆盖同日 v1 的「双向完全隔离」）：
 * <ul>
 * <li>附身者（太渊 / 游魂）与宿主之间**互通**；</li>
 * <li>附身者与宿主**都能听到其他玩家的语音**（附身是"钻进对方身体"，不是关小黑屋）；</li>
 * <li>但两人说话仍然只给对方听 —— 宿主被附身时不能向别人求救、太渊也不能顺着宿主
 *     的嗓子暴露自己。也就是「耳朵放开、嗓子只连一条线」。</li>
 * </ul>
 *
 * <p>两个入口都要管：
 * <ol>
 * <li>{@code shouldBanVoice} —— 静态/实体语音包，决定"这条语音能不能给你"；</li>
 * <li>{@code paranoidEvent} —— 麦克风包。默认距离广播对旁观者/群组不可靠，
 *     照鹈鹕的做法：取消默认广播，再给配对方发一份**声源在对方自己身上**的定位语音。</li>
 * </ol>
 */
@Mixin(NoellesrolesVoiceChatPlugin.class)
public class VoiceIsolationMixin {

    @Inject(method = "shouldBanVoice", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$possessVoiceIsolation(VoicechatConnection senderConnection,
            VoicechatConnection receiverConnection, CallbackInfoReturnable<Boolean> cir) {
        if (senderConnection == null || receiverConnection == null) {
            return;
        }
        if (!(senderConnection.getPlayer().getPlayer() instanceof ServerPlayer sender)) {
            return;
        }
        if (!(receiverConnection.getPlayer().getPlayer() instanceof ServerPlayer receiver)) {
            return;
        }

        UUID senderPartner = TaiyuanMechanics.voicePartnerOf(sender);
        UUID receiverPartner = TaiyuanMechanics.voicePartnerOf(receiver);
        if (senderPartner == null && receiverPartner == null) {
            return;   // 两边都不在附身关系里：维持源 Mod 的全部规则
        }

        // 1) 配对的两个人之间：永远放行（源 Mod 会把附身者当旁观者/死人拦掉，这里必须覆盖）
        boolean partners = (senderPartner != null && senderPartner.equals(receiver.getUUID()))
                || (receiverPartner != null && receiverPartner.equals(sender.getUUID()));
        if (partners) {
            cir.setReturnValue(false);
            log(sender, receiver, "allow(partner)");
            return;
        }

        // 2) 附身者与「真死人」之间一律不通话。
        //    附身者在服务端是 SPECTATOR、但我们用 PossessingAliveCheckMixin 让官方把他算活人，
        //    于是源 Mod 里「死人 ↔ 旁观者」那条规则恰好被绕过 —— 用户 2026-11-07 实测：
        //    附身中能听到已阵亡玩家的麦。这里直接把两个方向都掐掉（配对的宿主在上面已放行，
        //    所以「附身尸体」（宿主本身是死人）不会把自己那条线也掐断）。
        if (TaiyuanMechanics.isPossessing(receiver) && !GameUtils.isPlayerAliveAndSurvival(sender)) {
            cir.setReturnValue(true);
            log(sender, receiver, "ban(dead->possessor)");
            return;
        }
        if (TaiyuanMechanics.isPossessing(sender) && !GameUtils.isPlayerAliveAndSurvival(receiver)) {
            cir.setReturnValue(true);
            log(sender, receiver, "ban(possessor->dead)");
            return;
        }

        // 3) 说话的人在附身关系里、听众又不是他的配对者：嗓子不外泄（宿主不能求救、太渊不暴露）
        if (senderPartner != null) {
            cir.setReturnValue(true);
            log(sender, receiver, "ban(private)");
            return;
        }

        // 4) 听众在附身关系里（太渊 / 宿主）：耳朵放开，交回源 Mod 判断
        //    （沉默、死亡惩罚、亡命徒这些规则仍然生效；附身者本身是旁观者时源 Mod 也只会拦
        //    「同样旁观/死人」那类语音，正常活人的话照收）
        log(sender, receiver, "listen(open)");
    }

    private static void log(ServerPlayer sender, ServerPlayer receiver, String verdict) {
        if (XiaoyuAddon.LOGGER.isDebugEnabled()) {
            XiaoyuAddon.LOGGER.debug("[太渊上卿] 语音: {} {} {}",
                    sender.getName().getString(), verdict, receiver.getName().getString());
        }
    }

    /**
     * 鹈鹕同款改道：附身关系里说话时，取消默认广播，只把定位语音发给配对的那一方
     * （声源写成接收者自己的坐标 —— 不吃距离衰减，也不受旁观/群组影响）。
     */
    @Inject(method = "paranoidEvent", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$routePossessedVoice(MicrophonePacketEvent event, CallbackInfo ci) {
        VoicechatConnection senderConnection = event.getSenderConnection();
        if (senderConnection == null || senderConnection.getPlayer() == null) {
            return;
        }
        if (!(senderConnection.getPlayer().getPlayer() instanceof ServerPlayer sender)) {
            return;
        }
        UUID partnerId = TaiyuanMechanics.voicePartnerOf(sender);
        if (partnerId == null) {
            return;   // 不在附身关系里：源 Mod 的广播逻辑照旧
        }
        event.cancel();
        ci.cancel();

        VoicechatServerApi api = event.getVoicechat();
        ServerPlayer partner = sender.getServer() == null ? null
                : sender.getServer().getPlayerList().getPlayer(partnerId);
        if (partner == null || sender.level() != partner.level()
                || !GameUtils.isGameRunning(sender.level())) {
            return;   // 对方不在线、跨维度或不在运行中对局：取消广播且不转发
        }
        VoicechatConnection partnerConnection = api.getConnectionOf(partnerId);
        if (partnerConnection != null && partnerConnection.isInstalled()
                && partnerConnection.isConnected()) {
            api.sendLocationalSoundPacketTo(partnerConnection, event.getPacket()
                    .locationalSoundPacketBuilder()
                    .position(api.createPosition(partner.getX(), partner.getY(), partner.getZ()))
                    .distance((float) api.getVoiceChatDistance())
                    .build());
        }
        if (XiaoyuAddon.LOGGER.isDebugEnabled()) {
            XiaoyuAddon.LOGGER.debug("[太渊上卿] 语音改道: {} -> {}",
                    sender.getName().getString(), partner.getName().getString());
        }
    }
}
