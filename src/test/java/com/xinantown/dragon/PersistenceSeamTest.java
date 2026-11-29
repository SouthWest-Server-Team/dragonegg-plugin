package com.xinantown.dragon;

import com.xinantown.dragon.persistence.DragonEggStore;
import com.xinantown.dragon.persistence.EggState;
import com.xinantown.dragon.persistence.YamlDragonEggStore;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 持久化接缝（seam）验收测试。
 *
 * <p>三件事各自钉住一条不可回退的约束：</p>
 * <ol>
 *   <li>Tracker 只经 {@link DragonEggStore} 读写 —— 注入内存实现后行为不变，且写入只发生在
 *       注入的 store 上；</li>
 *   <li>{@link DragonEggTracker#load()} 真的能把落盘状态恢复到内存（重启路径），
 *       data.yml 的键名与旧格式兼容性逐键不变；</li>
 *   <li>接口签名里不许出现 Bukkit 配置 / 文件系统类型 —— 否则接缝又和 YAML 焊死。</li>
 * </ol>
 *
 * <p>本类位于 {@code com.xinantown.dragon} 包：{@link DragonEggTracker} 的注入口是包内可见的，
 * 测试与 Tracker 同包即可直接构造，不需要为测试扩大生产 API 面。</p>
 */
class PersistenceSeamTest {

    @TempDir
    Path tempDir;

    private static final Logger LOG = Logger.getLogger("persistence-seam");

    /** 内存实现：只做内存存取，并记录被调用次数 —— 用来证明 Tracker 的读写确实经接缝。 */
    private static final class InMemoryDragonEggStore implements DragonEggStore {
        private EggState state = EggState.absent();
        private int loadCalls;
        private int saveCalls;

        @Override
        public EggState load() {
            loadCalls++;
            return state;
        }

        @Override
        public void save(EggState incoming) {
            saveCalls++;
            state = incoming;
        }
    }

    // ==================== 1. 注入内存实现 ====================

    /**
     * 注入 InMemory 后写入必须落在 store 上、且不产生任何磁盘文件。
     *
     * <p>基线里那条 {@code Files.list(tempDir)} 恒为 0：{@code tempDir} 从未传给任何构造器，
     * 它证明不了任何事情。这里先跑一个 YAML 实现的对照组（证明这套断言确实能观察到落盘），
     * 再对注入路径断言「文件数没变」。</p>
     */
    @Test
    void injectedStoreKeepsTrackerBehaviourAndWritesNoFile() throws Exception {
        // 对照组：同一个 tempDir 交给 YAML 实现时会真的写出 data.yml。
        File wired = tempDir.resolve("data.yml").toFile();
        new DragonEggTracker(new YamlDragonEggStore(wired, LOG)).set(new BlockLocation("world", 1, 2, 3));
        assertTrue(wired.isFile(), "对照组失败：YAML 实现本该写出 data.yml");

        long filesBefore = countFiles(tempDir);

        InMemoryDragonEggStore store = new InMemoryDragonEggStore();
        DragonEggTracker tracker = new DragonEggTracker(store);
        BlockLocation loc = new BlockLocation("world", 10, 64, 20);

        tracker.set(loc);

        assertSame(loc, tracker.getCurrent());
        assertTrue(tracker.isTracked());
        assertEquals(1, store.saveCalls, "写入必须落在注入的 store 上（Tracker 没有第二条落盘路径）");
        assertTrue(store.state.tracked());
        assertEquals(filesBefore, countFiles(tempDir), "注入 InMemory 实现后不应再产生任何磁盘文件");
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

    // ==================== 2. load()：重启后恢复位置 ====================

    /**
     * 重启路径（方块型）：生产装配（Tracker → YamlDragonEggStore → data.yml）写盘后，
     * 换一个 Tracker 实例（内存状态为空）调 {@code load()}，位置必须原样恢复。
     *
     * <p>基线里没有一处调用 {@code tracker.load()}（测试里的 {@code load()} 全是
     * {@code store.load()}），所以把 {@code load()} 改成空实现也全绿。</p>
     */
    @Test
    void trackerLoad_restoresBlockLocationFromDisk() {
        File file = tempDir.resolve("data.yml").toFile();
        BlockLocation loc = new BlockLocation("world", 128, 65, -40);

        new DragonEggTracker(new YamlDragonEggStore(file, LOG)).set(loc);
        assertTrue(file.isFile(), "set() 必须落盘");

        DragonEggTracker restarted = new DragonEggTracker(new YamlDragonEggStore(file, LOG));
        assertFalse(restarted.isTracked(), "未 load 前不该凭空有状态");

        restarted.load();

        assertTrue(restarted.isTracked(), "load() 后必须处于追踪状态");
        assertEquals(loc, restarted.getCurrent(), "load() 必须把方块位置原样恢复");
    }

    /** 重启路径（玩家背包型）：第二种位置类型也必须能恢复，且 UUID 精确相等。 */
    @Test
    void trackerLoad_restoresPlayerInventoryLocation() {
        File file = tempDir.resolve("data.yml").toFile();
        UUID player = UUID.fromString("12345678-1234-1234-1234-123456789012");
        PlayerInventoryLocation loc = new PlayerInventoryLocation(player);

        new DragonEggTracker(new YamlDragonEggStore(file, LOG)).set(loc);

        DragonEggTracker restarted = new DragonEggTracker(new YamlDragonEggStore(file, LOG));
        restarted.load();

        assertTrue(restarted.isTracked(), "load() 后必须处于追踪状态");
        assertEquals("PLAYER_INVENTORY", restarted.getCurrent().typeName());
        assertEquals(loc, restarted.getCurrent(), "load() 必须把玩家背包位置原样恢复");
    }

    /** load() 必须真的问 store 要状态；未追踪时不得凭空造出位置。 */
    @Test
    void trackerLoad_readsThroughStoreAndHandlesAbsentState() {
        InMemoryDragonEggStore store = new InMemoryDragonEggStore();
        DragonEggTracker tracker = new DragonEggTracker(store);

        tracker.load();
        assertEquals(1, store.loadCalls, "load() 必须经过 store（删掉 store.load() 后这条立刻红）");
        assertFalse(tracker.isTracked(), "store 返回未追踪时 load() 不得造出位置");

        BlockLocation loc = new BlockLocation("world", 5, 6, 7);
        store.state = EggState.of(loc);

        tracker.load();
        assertEquals(2, store.loadCalls);
        assertEquals(loc, tracker.getCurrent());
        assertTrue(tracker.isTracked());
    }

    // ==================== 3. data.yml 格式与旧格式兼容 ====================

    @Test
    void yamlStoreKeepsDocumentedKeyNamesAndValues() {
        File file = tempDir.resolve("data.yml").toFile();
        YamlDragonEggStore store = new YamlDragonEggStore(file, LOG);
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
        YamlDragonEggStore store = new YamlDragonEggStore(file, LOG);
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

        EggState state = new YamlDragonEggStore(file, LOG).load();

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
        YamlDragonEggStore store = new YamlDragonEggStore(file, LOG);
        UUID id = UUID.fromString("12345678-1234-1234-1234-123456789012");

        store.save(EggState.of(new PlayerInventoryLocation(id)));
        EggState loaded = store.load();

        assertNotNull(loaded);
        assertEquals("PLAYER_INVENTORY", loaded.location().typeName());
        assertEquals("12345678-1234-1234-1234-123456789012",
                YamlConfiguration.loadConfiguration(file).getString("player-uuid"));
    }

    // ==================== 4. 接口洁净性与契约说明 ====================

    @Test
    void storeInterfaceExposesNoYamlFileOrPathTypes() {
        assertTrue(DragonEggStore.class.isInterface());
        for (Method m : DragonEggStore.class.getDeclaredMethods()) {
            assertClean(m.getReturnType(), m.getName() + " 返回值");
            for (Class<?> p : m.getParameterTypes()) assertClean(p, m.getName() + " 参数");
            for (Type g : m.getGenericParameterTypes()) assertCleanGeneric(g, m.getName() + " 泛型参数");
            assertCleanGeneric(m.getGenericReturnType(), m.getName() + " 泛型返回值");
        }
    }

    /**
     * 「未追踪」的三种写法必须被写进接口契约（§4 语义收敛），
     * 且换 SQLite 时的删除语义（{@code DELETE}）要有明确口径。
     */
    @Test
    void storeInterfaceSources_documentUntrackedSemanticsAndDeleteMapping() throws Exception {
        Path source = Path.of("src", "main", "java", "com", "xinantown", "dragon", "persistence",
                "DragonEggStore.java");
        assertTrue(Files.exists(source), "缺少接口源文件: " + source);
        String text = Files.readString(source, StandardCharsets.UTF_8);

        assertTrue(text.contains("absent()"),
                "接口 javadoc 必须写明 load() 返回 null 与 EggState.absent() 都表示未追踪");
        assertTrue(text.contains("null"),
                "接口 javadoc 必须写明 save(null) 等价于 save(EggState.absent())");
        assertTrue(text.contains("DELETE"),
                "接口 javadoc 必须写明清除语义在 SQLite 下映射为 DELETE");
    }

    /**
     * 接口签名里允许出现的叶子类型：领域类型 + JDK 值类型。其余一律视为持久化细节泄露。
     *
     * <p>白名单是有意收窄的：泛型实参形如 {@code List<File>} 时，基线只递归
     * {@code ParameterizedType}、碰到叶子 {@code Class} 直接返回，于是加一个
     * {@code default List<File> debugFiles()} 也不会红。</p>
     */
    private static final Set<Class<?>> ALLOWED_LEAF_TYPES = Set.of(
            String.class, UUID.class,
            long.class, Long.class, int.class, Integer.class,
            boolean.class, Boolean.class, double.class, Double.class);

    private static void assertCleanGeneric(Type type, String where) {
        if (type instanceof ParameterizedType pt) {
            for (Type arg : pt.getActualTypeArguments()) assertCleanGeneric(arg, where);
            return;
        }
        if (type instanceof WildcardType wt) {
            for (Type bound : wt.getUpperBounds()) assertCleanGeneric(bound, where);
            return;
        }
        if (type instanceof Class<?> leaf) {
            if (leaf.isArray()) {
                assertCleanGeneric(leaf.getComponentType(), where);
                return;
            }
            assertClean(leaf, where);
            if (leaf.isPrimitive() || ALLOWED_LEAF_TYPES.contains(leaf)) return;
            assertTrue(leaf.getName().startsWith("com.xinantown.dragon."),
                    where + " 的泛型实参不在领域类型白名单内: " + leaf.getName());
        }
    }

    private static void assertClean(Class<?> type, String where) {
        String pkg = type.getPackageName();
        assertFalse(pkg.startsWith("org.bukkit.configuration"),
                where + " 不得暴露 YAML 类型: " + type.getName());
        assertFalse(pkg.startsWith("java.io"),
                where + " 不得暴露 java.io 类型: " + type.getName());
        assertFalse(pkg.startsWith("java.nio.file"),
                where + " 不得暴露 java.nio.file 类型: " + type.getName());
    }

    private static long countFiles(Path dir) throws Exception {
        try (var files = Files.list(dir)) {
            return files.count();
        }
    }
}
