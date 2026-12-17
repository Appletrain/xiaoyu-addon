package net.xiaoyu.addon.mixin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

class MixinVisibilityTest {
    @Test
    void ordinaryStaticHelpersMustBePrivate() throws IOException {
        // JUnit 不运行 MixinTransformer，直接检查配置中每个 Mixin 的编译结果。
        var violations = new ArrayList<String>();
        for (String config : List.of("/xiaoyu.mixins.json", "/xiaoyu.client.mixins.json")) {
            var json = readConfig(config);
            String prefix = "/" + json.get("package").getAsString().replace('.', '/') + "/";
            for (String section : List.of("mixins", "client", "server")) {
                if (!json.has(section)) continue;
                for (var entry : json.getAsJsonArray(section)) {
                    var type = readMixin(prefix + entry.getAsString().replace('.', '/') + ".class");
                    type.methods.stream().filter(MixinVisibilityTest::isExposedHelper)
                            .forEach(method -> violations.add(type.name + "." + method.name));
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "非 private 的 Mixin 静态辅助方法: " + violations);
    }

    private JsonObject readConfig(String path) throws IOException {
        try (var input = getClass().getResourceAsStream(path)) {
            assertNotNull(input, path);
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private ClassNode readMixin(String path) throws IOException {
        var type = new ClassNode();
        try (var bytes = getClass().getResourceAsStream(path)) {
            assertNotNull(bytes, path);
            new ClassReader(bytes).accept(type, ClassReader.SKIP_CODE);
        }
        return type;
    }

    private static boolean isExposedHelper(MethodNode method) {
        if ((method.access & (ACC_STATIC | ACC_PRIVATE | ACC_SYNTHETIC)) != ACC_STATIC
                || method.name.equals("<clinit>")) return false;
        return method.visibleAnnotations == null || method.visibleAnnotations.stream().noneMatch(a ->
                a.desc.equals("Lorg/spongepowered/asm/mixin/Overwrite;")
                        || a.desc.equals("Lorg/spongepowered/asm/mixin/Shadow;")
                        || a.desc.equals("Lorg/spongepowered/asm/mixin/gen/Accessor;")
                        || a.desc.equals("Lorg/spongepowered/asm/mixin/gen/Invoker;"));
    }
}
