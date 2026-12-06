package net.xiaoyu.addon.role.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import net.xiaoyu.addon.role.config.AddonSpawnInfoConfig;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AddonSpawnInfoConfigTest {

    @Test
    void prefersHigherRevisionSnapshotWhenPrelaunchIsNotNewerManualEdit(@TempDir Path dir) throws IOException {
        long baseTime = 1_700_000_000_000L;
        Path full = dir.resolve("xiaoyu-spawninfo-full.json");
        Path own = dir.resolve("xiaoyu-spawn-values.json");
        Path prelaunch = dir.resolve("xiaoyu-spawninfo-prelaunch.json");

        Files.writeString(full, "{\"schemaVersion\":2,\"revision\":5,\"savedAtMillis\":" + (baseTime + 500) + "}",
                StandardCharsets.UTF_8);
        Files.setLastModifiedTime(full, FileTime.fromMillis(baseTime + 500));
        Files.writeString(own, "{\"schemaVersion\":2,\"revision\":2,\"savedAtMillis\":" + baseTime + "}",
                StandardCharsets.UTF_8);
        Files.setLastModifiedTime(own, FileTime.fromMillis(baseTime));
        Files.writeString(prelaunch, "{\"roleDetails\":{\"entries\":[]}}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(prelaunch, FileTime.fromMillis(baseTime + 600));

        List<AddonSpawnInfoConfig.BackupSource> ordered = AddonSpawnInfoConfig.orderedBackupSources(dir);
        assertEquals(3, ordered.size());
        assertEquals("xiaoyu-spawninfo-full.json", ordered.get(0).fileName());
        assertEquals("xiaoyu-spawn-values.json", ordered.get(1).fileName());
        assertEquals("xiaoyu-spawninfo-prelaunch.json", ordered.get(2).fileName());
    }

    @Test
    void prefersPrelaunchWhenOfflineManualEditIsSignificantlyNewer(@TempDir Path dir) throws IOException {
        long baseTime = 1_700_000_000_000L;
        Path full = dir.resolve("xiaoyu-spawninfo-full.json");
        Path own = dir.resolve("xiaoyu-spawn-values.json");
        Path prelaunch = dir.resolve("xiaoyu-spawninfo-prelaunch.json");

        Files.writeString(full, "{\"schemaVersion\":2,\"revision\":9,\"savedAtMillis\":" + baseTime + "}",
                StandardCharsets.UTF_8);
        Files.setLastModifiedTime(full, FileTime.fromMillis(baseTime));
        Files.writeString(own, "{\"schemaVersion\":2,\"revision\":9,\"savedAtMillis\":" + baseTime + "}",
                StandardCharsets.UTF_8);
        Files.setLastModifiedTime(own, FileTime.fromMillis(baseTime));
        Files.writeString(prelaunch, "{\"roleDetails\":{\"entries\":[]}}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(prelaunch, FileTime.fromMillis(baseTime + 5000L));

        List<AddonSpawnInfoConfig.BackupSource> ordered = AddonSpawnInfoConfig.orderedBackupSources(dir);
        assertEquals("xiaoyu-spawninfo-prelaunch.json", ordered.get(0).fileName());
    }

    @Test
    void toleratesMissingOrCorruptSnapshotFiles(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("xiaoyu-spawninfo-full.json"), "{corrupt-json", StandardCharsets.UTF_8);
        List<AddonSpawnInfoConfig.BackupSource> ordered = AddonSpawnInfoConfig.orderedBackupSources(dir);
        assertEquals(3, ordered.size());
    }
}
