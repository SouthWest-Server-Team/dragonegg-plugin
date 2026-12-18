package com.xinantown.dragon.persistence;

import com.xinantown.dragon.EggLocation;

/**
 * 龙蛋追踪的持久化状态。
 *
 * @param location 当前记录位置；{@code null} = 未追踪（落盘侧对应删除 data.yml）
 */
public record EggState(EggLocation location) {

    /** 未追踪状态（无记录）。 */
    public static EggState absent() {
        return new EggState(null);
    }

    /** 追踪指定位置。 */
    public static EggState of(EggLocation location) {
        return new EggState(location);
    }

    /** 是否有追踪中的龙蛋。 */
    public boolean tracked() {
        return location != null;
    }
}
