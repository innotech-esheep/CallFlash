package com.esheep.callflash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 與韌體對得上的協定常數。鎖定對外契約（名稱、UUID 字串、命令位元組、重送間隔），
 * 不檢查偏好鍵或通知實作。
 */
class BleConstantsTest {

    @Test
    fun deviceNameIsCallFlash() {
        assertEquals("CallFlash", BleConstants.DEVICE_NAME)
    }

    @Test
    fun serviceAndCharacteristicUuidStrings() {
        assertEquals(
            "0000fff0-0000-1000-8000-00805f9b34fb",
            BleConstants.SERVICE_UUID.toString()
        )
        assertEquals(
            "0000fff1-0000-1000-8000-00805f9b34fb",
            BleConstants.CHAR_UUID.toString()
        )
        assertNotEquals(BleConstants.SERVICE_UUID, BleConstants.CHAR_UUID)
    }

    @Test
    fun startAndStopCommands() {
        assertEquals(0x01.toByte(), BleConstants.CMD_START)
        assertEquals(0x00.toByte(), BleConstants.CMD_STOP)
        assertNotEquals(BleConstants.CMD_START, BleConstants.CMD_STOP)
    }

    @Test
    fun resendIntervalIsTenSeconds() {
        assertEquals(10_000L, BleConstants.RESEND_INTERVAL_MS)
    }
}
