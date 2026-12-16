package net.xiaoyu.addon.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class TaiyuanDeathGuardMixinTest {

    @Test
    void externalDeathUsesOfficialKillFlowWithoutManualShieldMutation() throws IOException {
        var type = new ClassNode();
        try (var input = getClass().getResourceAsStream(
                "/net/xiaoyu/addon/mixin/TaiyuanDeathGuardMixin.class")) {
            assertNotNull(input);
            new ClassReader(input).accept(type, 0);
        }

        var handler = type.methods.stream()
                .filter(method -> method.name.contains("routeExternalTaiyuanDeath"))
                .findFirst()
                .orElseThrow();
        boolean routesThroughOfficialDeath = false;
        for (var instruction : handler.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                if (call.owner.equals("io/wifi/starrailexpress/game/GameUtils")
                        && call.name.equals("killPlayer")) {
                    routesThroughOfficialDeath = true;
                }
                assertFalse(call.name.equals("removeArmor") || call.name.equals("setArmour")
                        || call.name.equals("consumeWeakArmor"));
            }
            if (instruction instanceof FieldInsnNode field) {
                assertFalse(field.owner.endsWith("SREArmorPlayerComponent"));
                assertFalse(field.owner.endsWith("SREWeakArmorPlayerComponent"));
                assertFalse(field.owner.endsWith("SREPlayerPsychoComponent"));
            }
        }
        assertTrue(routesThroughOfficialDeath);
    }

    @Test
    void mapsKnownDamageSourcesToOfficialDeathReasons() {
        assertEquals(TaiyuanDeathGuardMixin.DamageCause.KNIFE,
                TaiyuanDeathGuardMixin.mapDamageCause("player", true));
        assertEquals(TaiyuanDeathGuardMixin.DamageCause.GENERAL_ATTACK,
                TaiyuanDeathGuardMixin.mapDamageCause("player", false));
        assertEquals(TaiyuanDeathGuardMixin.DamageCause.ARROW,
                TaiyuanDeathGuardMixin.mapDamageCause("arrow", false));
        assertEquals(TaiyuanDeathGuardMixin.DamageCause.TRIDENT,
                TaiyuanDeathGuardMixin.mapDamageCause("trident", false));
        assertEquals(TaiyuanDeathGuardMixin.DamageCause.FALL_DAMAGE,
                TaiyuanDeathGuardMixin.mapDamageCause("fall", false));
        assertEquals(TaiyuanDeathGuardMixin.DamageCause.DROWNED,
                TaiyuanDeathGuardMixin.mapDamageCause("drown", false));
        assertEquals(TaiyuanDeathGuardMixin.DamageCause.LAVA,
                TaiyuanDeathGuardMixin.mapDamageCause("lava", false));
        assertEquals(TaiyuanDeathGuardMixin.DamageCause.GENERIC,
                TaiyuanDeathGuardMixin.mapDamageCause("unknown_source", false));
    }

    @Test
    void forceDeathWrapperTargetsTheUpstreamFiveArgumentMethod() throws IOException {
        var gameMode = new ClassNode();
        try (var input = getClass().getResourceAsStream(
                "/io/wifi/starrailexpress/api/GameMode.class")) {
            assertNotNull(input);
            new ClassReader(input).accept(gameMode, 0);
        }
        String killPlayerDescriptor = "(Lnet/minecraft/world/entity/player/Player;Z"
                + "Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/resources/ResourceLocation;Z)V";
        assertTrue(gameMode.methods.stream().anyMatch(method ->
                method.name.equals("killPlayer") && method.desc.equals(killPlayerDescriptor)));

        String mixinConfig;
        try (var input = getClass().getResourceAsStream("/xiaoyu.mixins.json")) {
            assertNotNull(input);
            mixinConfig = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(mixinConfig.contains("\"ForceDeathContextMixin\""));
    }

    @Test
    void deathCancellationDependsOnSuccessfulGhostTransition() throws IOException {
        var taiyuan = readClass("/net/xiaoyu/addon/role/behavior/TaiyuanMechanics.class");
        var enterGhost = taiyuan.methods.stream()
                .filter(method -> method.name.equals("enterGhost")
                        && method.desc.endsWith("Lnet/minecraft/server/level/ServerPlayer;)Z"))
                .findFirst()
                .orElseThrow();
        boolean returnsConversionResult = false;
        for (var instruction : enterGhost.instructions) {
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals("net/xiaoyu/addon/role/behavior/YouhunMechanics")
                    && call.name.equals("becomeWraith") && call.desc.endsWith(")Z")) {
                returnsConversionResult = true;
            }
        }
        assertTrue(returnsConversionResult);

        var events = readClass("/net/xiaoyu/addon/event/TaiyuanEvents.class");
        long forcedDeathChecks = events.methods.stream()
                .flatMap(method -> java.util.stream.StreamSupport.stream(
                        method.instructions.spliterator(), false))
                .filter(instruction -> instruction instanceof MethodInsnNode call
                        && call.owner.equals("net/xiaoyu/addon/event/ForceDeathContext")
                        && call.name.equals("isForced"))
                .count();
        assertEquals(3, forcedDeathChecks);
        boolean checksShieldTransition = events.methods.stream().anyMatch(method -> {
            boolean transitionResult = false;
            boolean branchesOnResult = false;
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call
                        && call.owner.equals("net/xiaoyu/addon/role/behavior/TaiyuanMechanics")
                        && call.name.equals("enterGhost") && call.desc.endsWith(")Z")) {
                    transitionResult = true;
                }
                if (instruction instanceof JumpInsnNode) {
                    branchesOnResult = true;
                }
            }
            return transitionResult && branchesOnResult;
        });
        boolean checksHostTransition = events.methods.stream().anyMatch(method -> {
            boolean transitionResult = false;
            boolean branchesOnResult = false;
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call
                        && call.owner.equals("net/xiaoyu/addon/role/behavior/TaiyuanMechanics")
                        && call.name.equals("absorbForHost") && call.desc.endsWith(")Z")) {
                    transitionResult = true;
                }
                if (instruction instanceof JumpInsnNode) {
                    branchesOnResult = true;
                }
            }
            return transitionResult && branchesOnResult;
        });
        assertTrue(checksShieldTransition);
        assertTrue(checksHostTransition);
    }

    private ClassNode readClass(String resource) throws IOException {
        var type = new ClassNode();
        try (var input = getClass().getResourceAsStream(resource)) {
            assertNotNull(input);
            new ClassReader(input).accept(type, 0);
        }
        return type;
    }
}
