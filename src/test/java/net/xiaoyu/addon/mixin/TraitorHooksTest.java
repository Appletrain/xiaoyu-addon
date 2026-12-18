package net.xiaoyu.addon.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.util.List;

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
        var counts = new java.util.ArrayList<String>();
        boolean checksConverted = false;
        for (var node : m.instructions) {
            if (!(node instanceof MethodInsnNode call)) continue;
            if (call.name.startsWith("canIncreaseSurviving")) {
                assertTrue(call.owner.endsWith("/SREGameWorldComponent"));
                assertTrue(call.desc.contains("Player;"));
                counts.add(call.name);
            }
            if (call.owner.endsWith("/SREGameWorldComponent") && call.name.equals("isConverted")) checksConverted = true;
        }
        assertEquals(List.of("canIncreaseSurvivingInnocents", "canIncreaseSurvivingKillers"), counts);
        assertTrue(checksConverted);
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
                if (node instanceof MethodInsnNode call && call.name.equals("getDisplayRole")
                        && call.owner.endsWith("/SREGameWorldComponent")
                        && call.desc.startsWith("(Lnet/minecraft/world/entity/player/Player;)")) calls++;
            }
            assertEquals(1, calls, site);
        }
    }

    @Test
    void displayUsesNativeHooksWithoutDuplicateInjections() throws IOException {
        assertNull(getClass().getResource("/xiaoyu.client.mixins.json"));
        assertNull(getClass().getResource("/xiaoyu.mixins.json"));
    }
}
