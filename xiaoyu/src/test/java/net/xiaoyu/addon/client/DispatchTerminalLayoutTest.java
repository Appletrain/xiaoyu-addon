package net.xiaoyu.addon.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DispatchTerminalLayoutTest {

    @Test
    void compactLayoutAt427x240AvoidsButtonAndHintOverlap() {
        DispatchTerminalScreen.Layout l = DispatchTerminalScreen.Layout.compute(427, 240);

        assertTrue(l.compactEgg);
        assertEquals(l.panelX, l.eggX);
        assertEquals(l.panelW, l.eggW);
        assertTrue(l.compactTextMaxW >= 145, "compactTextMaxW=" + l.compactTextMaxW);

        // 垂直层级互不重叠：参数输入区 -> 只读/禁用提示 -> 彩蛋局门 -> hint/status -> 底部按钮
        assertTrue(l.rowsBottom + 24 <= l.eggY, "eggY=" + l.eggY + ", rowsBottom=" + l.rowsBottom);
        assertTrue(l.eggY + l.eggH < l.hintY, "eggBottom=" + (l.eggY + l.eggH) + ", hintY=" + l.hintY);
        assertTrue(l.hintY + 9 < l.bottomY, "hintBottom=" + (l.hintY + 9) + ", bottomY=" + l.bottomY);

        assertEggButtonsWithinPanel(l);
        assertNoHorizontalButtonOverlap(
                l.eggBtnMinMinusX, l.eggBtnMinMinusW,
                l.eggBtnMinPlusX, l.eggBtnMinPlusW,
                l.eggBtnChanceMinusX, l.eggBtnChanceMinusW,
                l.eggBtnChancePlusX, l.eggBtnChancePlusW);
    }

    @Test
    void compactLayoutAt320x240KeepsButtonsInsideEggBox() {
        DispatchTerminalScreen.Layout l = DispatchTerminalScreen.Layout.compute(320, 240);

        assertTrue(l.compactEgg);
        assertTrue(l.eggY + l.eggH < l.hintY);
        assertTrue(l.hintY + 9 < l.bottomY);
        assertEggButtonsWithinPanel(l);
        assertNoHorizontalButtonOverlap(
                l.eggBtnMinMinusX, l.eggBtnMinMinusW,
                l.eggBtnMinPlusX, l.eggBtnMinPlusW,
                l.eggBtnChanceMinusX, l.eggBtnChanceMinusW,
                l.eggBtnChancePlusX, l.eggBtnChancePlusW);
    }

    @Test
    void fullLayoutAt640x360And960x540AvoidsVerticalOverlap() {
        for (int[] size : new int[][]{{640, 360}, {960, 540}}) {
            DispatchTerminalScreen.Layout l = DispatchTerminalScreen.Layout.compute(size[0], size[1]);

            assertFalse(l.compactEgg, "Expected non-compact for " + size[0] + "x" + size[1]);
            assertTrue(l.rowsBottom + 24 <= l.eggY);
            assertTrue(l.eggY + l.eggH < l.hintY);
            assertTrue(l.hintY + 9 < l.bottomY);

            // 非紧凑模式下：egg_hint(eggY+15..24) 与 -1/+1(eggY+26..42)、-5%/+5%(eggY+44..60) 互不重叠
            assertTrue(l.eggY + 15 + 9 <= l.eggBtnMinMinusY);
            assertTrue(l.eggBtnMinMinusY + 16 <= l.eggBtnChanceMinusY);
            assertTrue(l.eggBtnChanceMinusY + 16 <= l.eggY + l.eggH);

            assertEggButtonsWithinPanel(l);
            assertNoHorizontalButtonOverlap(l.eggBtnMinMinusX, l.eggBtnMinMinusW, l.eggBtnMinPlusX, l.eggBtnMinPlusW);
            assertNoHorizontalButtonOverlap(
                    l.eggBtnChanceMinusX, l.eggBtnChanceMinusW,
                    l.eggBtnChancePlusX, l.eggBtnChancePlusW);
        }
    }

    @Test
    void compactEggTranslationPlacesChanceBeforeMinPlayers() throws Exception {
        for (String langPath : new String[]{
                "/assets/xiaoyu/lang/zh_cn.json",
                "/assets/xiaoyu/lang/en_us.json"
        }) {
            try (InputStream in = DispatchTerminalLayoutTest.class.getResourceAsStream(langPath)) {
                assertNotNull(in, "Missing lang resource: " + langPath);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                String pattern = obj.get("xiaoyu.dispatch.egg_gate_compact").getAsString();
                int pctIdx = pattern.indexOf("%s%%");
                int secondArgIdx = pattern.indexOf("%s", pctIdx + 4);
                assertTrue(pctIdx >= 0 && secondArgIdx > pctIdx,
                        "Expected chance%% before min players in " + langPath + ": " + pattern);
            }
        }
    }

    private static void assertEggButtonsWithinPanel(DispatchTerminalScreen.Layout l) {
        int[][] btns = {
                {l.eggBtnMinMinusX, l.eggBtnMinMinusY, l.eggBtnMinMinusW},
                {l.eggBtnMinPlusX, l.eggBtnMinPlusY, l.eggBtnMinPlusW},
                {l.eggBtnChanceMinusX, l.eggBtnChanceMinusY, l.eggBtnChanceMinusW},
                {l.eggBtnChancePlusX, l.eggBtnChancePlusY, l.eggBtnChancePlusW}
        };
        for (int[] b : btns) {
            assertTrue(b[0] >= l.eggX, "button x=" + b[0] + " < eggX=" + l.eggX);
            assertTrue(b[0] + b[2] <= l.eggX + l.eggW, "button right=" + (b[0] + b[2]) + " > eggRight=" + (l.eggX + l.eggW));
            assertTrue(b[1] >= l.eggY, "button y=" + b[1] + " < eggY=" + l.eggY);
            assertTrue(b[1] + 16 <= l.eggY + l.eggH, "button bottom=" + (b[1] + 16) + " > eggBottom=" + (l.eggY + l.eggH));
        }
    }

    private static void assertNoHorizontalButtonOverlap(int... xAndW) {
        for (int i = 0; i + 2 < xAndW.length; i += 2) {
            int end = xAndW[i] + xAndW[i + 1];
            int nextStart = xAndW[i + 2];
            assertTrue(end <= nextStart, "Button overlap: " + end + " > " + nextStart);
        }
    }
}
