package net.xiaoyu.addon.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.util.List;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class TraitorHooksTest {
    private MethodNode method(String owner, String name) throws IOException {
        var type = new ClassNode();
        try (var input = getClass().getResourceAsStream("/io/wifi/starrailexpress/" + owner + ".class")) {
            assertNotNull(input);
            new ClassReader(input).accept(type, 0);
        }
        return type.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    @Test
    void survivalLoopKeepsOnePlayerAndOneDefaultKillerWin() throws IOException {
        var m = method("game/modes/SREMurderGameMode", "tickServerGameLoop");
        int wins = 0;
        var counts = new java.util.ArrayList<String>();
        for (var node : m.instructions) {
            if (node instanceof FieldInsnNode field && field.name.equals("KILLERS")) wins++;
            if (node instanceof MethodInsnNode call && call.name.startsWith("canIncreaseSurviving")) {
                counts.add(call.name);
                int pos = m.instructions.indexOf(node);
                assertEquals(1, m.localVariables.stream().filter(v ->
                        v.desc.equals("Lnet/minecraft/server/level/ServerPlayer;")
                        && m.instructions.indexOf(v.start) <= pos && pos < m.instructions.indexOf(v.end)).count());
            }
        }
        assertEquals(List.of("canIncreaseSurvivingInnocents", "canIncreaseSurvivingKillers"), counts);
        assertEquals(1, wins);
    }

    @Test
    void hudReadsLocalPlayerRoleAtExpectedSites() throws IOException {
        for (String site : List.of("SREClient:resolveCanUseInstinct", "SREClient:hasInstinctNightVision",
                "gui/TimeRenderer:renderHud", "gui/HudMoodRenderer:renderHud",
                "gui/TrainHudChrome:resolveStatusBarStartY", "gui/NocturnalBlackoutLighting:detectLocalHunterNightVision")) {
            String[] parts = site.split(":");
            var m = method("client/" + parts[0], parts[1]);
            int calls = 0;
            for (var node : m.instructions) {
                if (node instanceof MethodInsnNode call && call.name.equals("getRole")
                        && call.owner.endsWith("/SREGameWorldComponent")
                        && call.desc.startsWith("(Lnet/minecraft/world/entity/player/Player;)")) calls++;
            }
            assertEquals(1, calls, site);
        }
    }

    @Test
    void eachClientRoleDisplayMixinHasItsOwnConfigEntry() throws IOException {
        String config;
        try (var input = getClass().getResourceAsStream("/xiaoyu.client.mixins.json")) {
            assertNotNull(input);
            config = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (String mixin : List.of("TraitorSREClientMixin", "TraitorHudRoleMixin", "TraitorTimeRoleMixin",
                "TraitorTrainHudMixin", "TraitorNightVisionMixin")) {
            assertTrue(config.contains("\"" + mixin + "\""), mixin);
        }
        assertFalse(config.contains("TraitorDisplayRoleMixin"));
    }
}
