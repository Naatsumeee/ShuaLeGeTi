package com.examhelper.shua.ui.theme

internal data class VisibleSlot(
    val index: Int,
    val offset: Int,
    val size: Int
)

/**
 * 仅当 LazyColumn 已完成上一次交换的重排布局（next.index > cur.index 且 next.offset > cur.offset）
 * 且拖拽中心越过目标项中线时才允许向下交换，避免高刷触控在布局前读取过期坐标造成来回闪动。
 */
internal fun shouldSwapDown(
    desiredCenter: Float,
    cur: VisibleSlot,
    next: VisibleSlot,
    marginPx: Float = 6f
): Boolean {
    if (next.index <= cur.index || next.offset <= cur.offset) return false
    return desiredCenter > next.offset + next.size / 2f + marginPx
}

/** 同 [shouldSwapDown]，向上交换要求 prev.index < cur.index 且 prev.offset < cur.offset。 */
internal fun shouldSwapUp(
    desiredCenter: Float,
    cur: VisibleSlot,
    prev: VisibleSlot,
    marginPx: Float = 6f
): Boolean {
    if (prev.index >= cur.index || prev.offset >= cur.offset) return false
    return desiredCenter < prev.offset + prev.size / 2f - marginPx
}
