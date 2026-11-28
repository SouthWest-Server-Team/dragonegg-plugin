package com.xinantown.dragon.persistence;

/**
 * 龙蛋追踪持久化端口。
 * <p>只承载状态读写；{@code verify} / {@code removeEgg} 等 Bukkit 侧领域动作留在 Tracker。
 * 接口签名只出现领域类型，便于测试注入内存实现。</p>
 */
public interface DragonEggStore {

    /**
     * 读取持久化状态。
     *
     * @return 记录的状态；无落盘记录时返回 {@code null}
     */
    EggState load();

    /** 写入状态；{@code state} 未追踪时清除落盘记录。 */
    void save(EggState state);
}
