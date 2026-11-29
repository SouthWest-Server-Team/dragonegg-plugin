package com.xinantown.dragon;

import com.xinantown.dragon.persistence.DragonEggStore;
import com.xinantown.dragon.persistence.EggState;
import com.xinantown.dragon.persistence.YamlDragonEggStore;

import java.io.File;

/**
 * Tracks the unique dragon egg's location across the server.
 * Holds a single polymorphic EggLocation and handles YAML persistence.
 * <p>落盘细节由 {@link DragonEggStore} 承担；位置校验与展示等领域逻辑仍在本类。</p>
 */
public class DragonEggTracker {

    private final DragonEggStore store;
    private EggLocation current;

    public DragonEggTracker(DragonEggGuard plugin) {
        this(new YamlDragonEggStore(new File(plugin.getDataFolder(), "data.yml"), plugin.getLogger()));
    }

    /**
     * 注入口：直接指定持久化实现。
     * <p>包内可见 —— 生产装配走上面的插件构造器，测试与本类同包（{@code com.xinantown.dragon}）
     * 直接构造即可，不必把「替换存储介质」开成生产公共 API。</p>
     */
    DragonEggTracker(DragonEggStore store) {
        this.store = store;
    }

    // ===== State access =====

    public void set(EggLocation location) {
        this.current = location;
        store.save(EggState.of(location));
    }

    public EggLocation getCurrent() {
        return current;
    }

    public void clear() {
        this.current = null;
        store.save(EggState.absent());
    }

    public boolean isTracked() {
        return current != null;
    }

    public boolean verify() {
        if (current == null) return false;
        try {
            return current.verify();
        } catch (Exception e) {
            return false;
        }
    }

    public void removeEgg() {
        if (current != null) {
            try { current.remove(); } catch (Exception ignored) {}
            clear();
        }
    }

    public String getLocationDescription() {
        if (current == null) {
            return "龙蛋不存在，使用 /dragon give <player> 创建";
        }
        if (!verify()) {
            return "龙蛋可能已丢失（记录位置无效），使用 /dragon scan 重新扫描";
        }
        return current.describe();
    }

    public String getDetailedInfo() {
        if (current == null) return "§e当前没有追踪的龙蛋";
        StringBuilder sb = new StringBuilder();
        sb.append("§6=== 龙蛋详细信息 ===\n");
        sb.append("§e类型: §f").append(current.typeName()).append("\n");
        current.appendDetailsTo(sb);
        sb.append("§e已验证存在: §f").append(verify() ? "是" : "否").append("\n");
        return sb.toString();
    }

    // ===== Persistence =====

    /** 从存储读取；无落盘记录时保持当前状态（与抽取前一致）。 */
    public void load() {
        EggState state = store.load();
        if (state == null) return;
        this.current = state.location();
    }

    /** 写回存储（停服/状态变更时调用）。 */
    public void save() {
        store.save(current == null ? EggState.absent() : EggState.of(current));
    }
}
