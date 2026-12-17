package com.novatv.app.player

/** Pure seek target calculation; a non-positive duration means the duration is not yet known. */
internal fun calculateSeekTarget(currentPositionMs: Long, deltaMs: Long, durationMs: Long): Long {
    val current = currentPositionMs.coerceAtLeast(0L)
    val target = if (durationMs > 0L) {
        (current + deltaMs).coerceIn(0L, durationMs)
    } else {
        (current + deltaMs).coerceAtLeast(0L)
    }
    return target
}
