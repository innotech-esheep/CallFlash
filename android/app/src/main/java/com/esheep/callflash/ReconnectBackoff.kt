package com.esheep.callflash

/**
 * 背景空閒重連間隔。attempt 從 0 起算。
 * 呼叫端先取延遲，再把 attempt 加一。
 *
 * 第 1–3 次（attempt < 3）3 秒、第 4–10 次（< 10）5 秒、
 * 第 11–20 次（< 20）30 秒，第 20 次之後每 15 分鐘。
 * 30 秒不是最終上限。
 */
internal object ReconnectBackoff {
    /** 第 11–20 次空閒重連。其後改走 [IDLE_RECONNECT_DELAY_MS]，不是最終上限。 */
    const val RECONNECT_DELAY_30_S_MS = 30_000L

    /** 第 20 次空閒重連之後的間隔（15 分鐘）。 */
    const val IDLE_RECONNECT_DELAY_MS = 15 * 60 * 1000L

    fun delayMs(attempt: Int): Long = when {
        attempt < 3 -> 3_000L
        attempt < 10 -> 5_000L
        attempt < 20 -> RECONNECT_DELAY_30_S_MS
        else -> IDLE_RECONNECT_DELAY_MS
    }
}
