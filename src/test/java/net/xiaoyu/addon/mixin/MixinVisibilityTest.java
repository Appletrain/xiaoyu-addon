package net.xiaoyu.addon.mixin;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MixinVisibilityTest {
    @Test
    void productionEntrypointsDoNotLoadRemovedMixins() throws Exception {
        try (var input = getClass().getResourceAsStream("/fabric.mod.json")) {
            assertNotNull(input);
            var json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            assertFalse(json.has("mixins"));
            assertTrue(json.getAsJsonObject("entrypoints").has("habitrain:role_extensions"));
        }
    }
}
