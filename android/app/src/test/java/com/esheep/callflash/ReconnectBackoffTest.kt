package com.esheep.callflash

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 空閒重連間隔表。attempt 從 0 起算，與呼叫端「先取延遲再加一」對得上：
 * 第 1–3 次是 attempt 0–2，第 4–10 次是 3–9，第 11–20 次是 10–19，其後從 20 起。
 */
class ReconnectBackoffTest {

    @Test
    fun attemptsZeroThroughTwoUseThreeSeconds() {
        assertEquals("attempt=0", 3_000L, ReconnectBackoff.delayMs(0))
        assertEquals("attempt=1", 3_000L, ReconnectBackoff.delayMs(1))
        assertEquals("attempt=2", 3_000L, ReconnectBackoff.delayMs(2))
    }

    @Test
    fun attemptsThreeThroughNineUseFiveSeconds() {
        assertEquals("attempt=3", 5_000L, ReconnectBackoff.delayMs(3))
        assertEquals("attempt=9", 5_000L, ReconnectBackoff.delayMs(9))
    }

    @Test
    fun attemptsTenThroughNineteenUseThirtySeconds() {
        assertEquals(30_000L, ReconnectBackoff.RECONNECT_DELAY_30_S_MS)
        assertEquals("attempt=10", ReconnectBackoff.RECONNECT_DELAY_30_S_MS, ReconnectBackoff.delayMs(10))
        assertEquals("attempt=19", 30_000L, ReconnectBackoff.delayMs(19))
    }

    @Test
    fun attemptTwentyAndAfterUseFifteenMinutes() {
        val idle = 15 * 60 * 1000L
        assertEquals(idle, ReconnectBackoff.IDLE_RECONNECT_DELAY_MS)
        assertEquals("attempt=20", idle, ReconnectBackoff.delayMs(20))
        assertEquals("attempt=21", idle, ReconnectBackoff.delayMs(21))
    }
}
