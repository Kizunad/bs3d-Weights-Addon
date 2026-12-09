package dev.kizuna.bs3d.weights.server;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** 0.1.0 导出的 burden.toml 没有 accessories：照常启动，按默认系数补上并写回，服主改过的系数不动。 */
class BurdenFactorsUpgradeTest {
    @Test
    void anOldTableMissingNewKeysLoadsAndIsCompletedOnDisk() throws IOException {
        String old;
        try (InputStream input = getClass().getResourceAsStream("/config-0.1.0/bs3d_weights/burden.toml")) {
            old = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertFalse(old.contains("accessories"));
        String edited = old.replace("main = 2", "main = 3");
        Path file = Files.createTempDirectory("weights-upgrade").resolve("bs3d_weights").resolve("burden.toml");
        Files.createDirectories(file.getParent());
        Files.writeString(file, edited, StandardCharsets.UTF_8);

        BurdenFactors factors = BurdenFactors.load(file);

        assertEquals(30, factors.effectiveGrams(Map.of(BurdenSource.MAIN, 10L)), "服主改过的 main 系数被改掉了");
        assertEquals(10, factors.effectiveGrams(Map.of(BurdenSource.ACCESSORIES, 10L)), "accessories 没按默认系数 1 补上");
        String written = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(written.startsWith(edited), "原有内容被改动");
        assertTrue(written.contains("\naccessories = 1\n"), "补上的键没写回文件");
        // 补齐以后再读，文件不再变。
        BurdenFactors.load(file);
        assertEquals(written, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void unknownKeysInAnOldTableAreStillRejected() throws IOException {
        Path file = Files.createTempDirectory("weights-upgrade").resolve("burden.toml");
        Files.writeString(file, "hotbar = 0\nmian = 2\n", StandardCharsets.UTF_8);

        assertThrows(IllegalArgumentException.class, () -> BurdenFactors.load(file));
        assertEquals("hotbar = 0\nmian = 2\n", Files.readString(file, StandardCharsets.UTF_8), "拒绝启动时不该改文件");
    }
}
