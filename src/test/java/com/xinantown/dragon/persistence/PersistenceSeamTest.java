package com.xinantown.dragon.persistence;

import com.xinantown.dragon.BlockLocation;
import com.xinantown.dragon.DragonEggTracker;
import com.xinantown.dragon.EggLocation;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 持久化接缝测试：证明 Tracker 的公开行为与 data.yml 格式在抽取 Store 之后完全不变。
 */
class PersistenceSeamTest {

    @TempDir
    Path tempDir;

    /** 内存实现：注入后 Tracker 不应再碰磁盘。 */
    private static final class InMemoryDragonEggStore implements DragonEggStore {
        private EggState state = EggState.absent();
        private int saveCalls;

        @Override
        public EggState load() {
            return state;
        }

        @Override
        public void save(EggState incoming) {
            saveCalls++;
            state = incoming;
        }
    }

    @Test
    void injectedStoreKeepsTrackerBehaviourAndWritesNoFile() throws Exception {
        InMemoryDragonEggStore store = new InMemoryDragonEggStore();
        DragonEggTracker tracker = new DragonEggTracker(store);
        BlockLocation loc = new BlockLocation("world", 10, 64, 20);

        tracker.set(loc);

        assertSame(loc, tracker.getCurrent());
        assertTrue(tracker.isTracked());
        assertEquals(1, store.saveCalls);
        assertTrue(store.state.tracked());

        try (var files = java.nio.file.Files.list(tempDir)) {
            assertEquals(0, files.count(), "注入 InMemory 实现后不应落盘");
        }
    }

    @Test
    void injectedStoreClearMarksUntracked() {
        InMemoryDragonEggStore store = new InMemoryDragonEggStore();
        DragonEggTracker tracker = new DragonEggTracker(store);

        tracker.set(new BlockLocation("world", 1, 2, 3));
        tracker.clear();

        assertNull(tracker.getCurrent());
        assertFalse(tracker.isTracked());
        assertFalse(store.state.tracked());
    }

    @Test
    void yamlStoreKeepsDocumentedKeyNamesAndValues() {
        File file = tempDir.resolve("data.yml").toFile();
        YamlDragonEggStore store = new YamlDragonEggStore(file, Logger.getLogger("test"));
        BlockLocation loc = new BlockLocation("world", 100, 64, 200);

        store.save(EggState.of(loc));

        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        assertEquals("BLOCK", cfg.getString("type"));
        assertEquals("world", cfg.getString("world"));
        assertEquals(100, cfg.getInt("x"));
        assertEquals(64, cfg.getInt("y"));
        assertEquals(200, cfg.getInt("z"));
    }

    @Test
    void yamlStoreRoundTripsTrackedAndUntrackedState() {
        File file = tempDir.resolve("data.yml").toFile();
        YamlDragonEggStore store = new YamlDragonEggStore(file, Logger.getLogger("test"));
        BlockLocation loc = new BlockLocation("world_nether", -3, 70, 9);

        store.save(EggState.of(loc));
        EggState loaded = store.load();
        assertNotNull(loaded);
        assertEquals(loc, loaded.location());

        // 未追踪时删除落盘文件（与抽取前一致）
        store.save(EggState.absent());
        assertFalse(file.exists(), "未追踪状态应删除 data.yml");
        assertNull(store.load(), "无落盘记录时 load() 返回 null");
    }

    @Test
    void yamlStoreStillReadsLegacyEggSection() {
        File file = tempDir.resolve("data.yml").toFile();
        YamlConfiguration legacy = new YamlConfiguration();
        legacy.set("egg.type", "block");
        legacy.set("egg.world", "legacy_world");
        legacy.set("egg.x", 7);
        legacy.set("egg.y", 30);
        legacy.set("egg.z", 11);
        try {
            legacy.save(file);
        } catch (java.io.IOException e) {
            fail(e);
        }

        EggState state = new YamlDragonEggStore(file, Logger.getLogger("test")).load();

        assertNotNull(state);
        BlockLocation loc = assertInstanceOf(BlockLocation.class, state.location());
        assertEquals("legacy_world", loc.worldName());
        assertEquals(7, loc.x());
        assertEquals(30, loc.y());
        assertEquals(11, loc.z());
    }

    @Test
    void yamlStoreReadsPlayerInventoryFormat() {
        File file = tempDir.resolve("data.yml").toFile();
        YamlDragonEggStore store = new YamlDragonEggStore(file, Logger.getLogger("test"));
        UUID id = UUID.fromString("12345678-1234-1234-1234-123456789012");

        store.save(EggState.of(new com.xinantown.dragon.PlayerInventoryLocation(id)));
        EggState loaded = store.load();

        assertNotNull(loaded);
        assertEquals("PLAYER_INVENTORY", loaded.location().typeName());
        assertEquals("12345678-1234-1234-1234-123456789012",
                YamlConfiguration.loadConfiguration(file).getString("player-uuid"));
    }

    @Test
    void storeInterfaceExposesNoYamlFileOrPathTypes() {
        assertTrue(DragonEggStore.class.isInterface());
        for (Method m : DragonEggStore.class.getDeclaredMethods()) {
            assertClean(m.getReturnType(), m.getName() + " 返回值");
            for (Class<?> p : m.getParameterTypes()) assertClean(p, m.getName() + " 参数");
            for (Type g : m.getGenericParameterTypes()) assertCleanGeneric(g, m.getName() + " 泛型参数");
            assertCleanGeneric(m.getGenericReturnType(), m.getName() + " 泛型返回值");
        }
        assertTrue(EggLocation.class.isAssignableFrom(BlockLocation.class));
    }

    private static void assertCleanGeneric(Type type, String where) {
        if (type instanceof ParameterizedType pt) {
            for (Type arg : pt.getActualTypeArguments()) assertCleanGeneric(arg, where);
        }
    }

    private static void assertClean(Class<?> type, String where) {
        assertFalse(type.getName().startsWith("org.bukkit.configuration"),
                where + " 不得暴露 YAML 类型: " + type.getName());
        assertNotEquals(File.class, type, where + " 不得暴露 File");
        assertNotEquals(Path.class, type, where + " 不得暴露 Path");
    }
}
