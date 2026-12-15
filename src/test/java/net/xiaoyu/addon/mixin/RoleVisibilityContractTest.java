package net.xiaoyu.addon.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class RoleVisibilityContractTest {
    @Test
    void snapshotStillProvidesUniqueHooksAndTargetEntry() throws IOException {
        // 不初始化游戏类，直接对照本次编译实际加载的 SRE 字节码。
        var service = new ClassNode();
        try (var stream = getClass().getResourceAsStream(
                "/io/wifi/starrailexpress/api/RoleVisibilityService.class")) {
            assertNotNull(stream);
            new ClassReader(stream).accept(service, 0);
        }
        var snapshots = service.methods.stream().filter(m -> m.name.equals("snapshot")).toList();
        assertEquals(1, snapshots.size());
        var method = snapshots.getFirst();
        var calls = new ArrayList<String>();
        var expected = List.of("isKillerTeam", "isVisibleKillerTeammate", "canSeeTeammateKillerRole");
        for (var node : method.instructions) {
            if (!(node instanceof MethodInsnNode call)
                    || !call.owner.equals("io/wifi/starrailexpress/api/SRERole")
                    || !call.desc.equals("()Z") || !expected.contains(call.name)) continue;
            calls.add(call.name);
            if (call.name.equals("isVisibleKillerTeammate")) {
                int pos = method.instructions.indexOf(call);
                assertEquals(1, method.localVariables.stream()
                        .filter(v -> v.desc.equals("Ljava/util/Map$Entry;"))
                        .filter(v -> method.instructions.indexOf(v.start) <= pos
                                && pos < method.instructions.indexOf(v.end)).count(),
                        "目标队友判定处必须能唯一定位当前玩家条目");
            }
        }
        assertEquals(expected, calls);
    }
}
