package com.xinantown.dragon.persistence;

/**
 * 龙蛋追踪持久化端口。
 * <p>只承载状态读写；{@code verify} / {@code removeEgg} 等 Bukkit 侧领域动作留在 Tracker。
 * 接口签名只出现领域类型，便于测试注入内存实现。</p>
 *
 * <h2>「未追踪」只有一种语义（三种写法等价）</h2>
 * <p>调用方只认一件事：当前没有龙蛋在被追踪。下列三种写法都表示这一件事，
 * 实现方必须一视同仁，不要各自解释成不同状态：</p>
 * <ul>
 *   <li>{@link #load()} 返回 {@code null} —— 无落盘记录；</li>
 *   <li>{@link #load()} 返回 {@link EggState#absent()} —— 有记录但内容为空；</li>
 *   <li>{@link #save(EggState)} 收到 {@code null} 或 {@link EggState#absent()} —— 清除落盘记录。</li>
 * </ul>
 * <p>当前 YAML 实现把「清除」落成删除 {@code data.yml}。换 SQLite 时本端口是<b>单行状态</b>，
 * 用单行表即可直接表达，不需要像整表端口那样改接口粒度；唯一要守住的是删除语义映射为
 * {@code DELETE}（而不是写一行全 null 的记录 —— 否则「有行但未追踪」与「无行」会成为两种真相，
 * 查询结果取决于实现细节）。</p>
 */
public interface DragonEggStore {

    /**
     * 读取持久化状态。
     *
     * @return 记录的状态；无落盘记录时返回 {@code null}（与 {@link EggState#absent()} 同义）
     */
    EggState load();

    /**
     * 写入状态；{@code state} 为 {@code null} 或未追踪时清除落盘记录，
     * 与收到 {@link EggState#absent()} 完全等价。
     */
    void save(EggState state);
}
