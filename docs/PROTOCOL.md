# CallFlash BLE Protocol

Advertise name, service UUID, characteristic UUID, and the start/stop command bytes are defined in code. This file points at those definitions. It does not repeat the values.

## Constants

Android — `BleConstants` in [`android/app/src/main/java/com/esheep/callflash/BleConstants.kt`](../android/app/src/main/java/com/esheep/callflash/BleConstants.kt):

- `DEVICE_NAME`
- `SERVICE_UUID`
- `CHAR_UUID`
- `CMD_START`
- `CMD_STOP`
- `RESEND_INTERVAL_MS`

Firmware — [`firmware/CallFlash/CallFlash.ino`](../firmware/CallFlash/CallFlash.ino):

- `DEVICE_NAME`
- `SVC_UUID`
- `CHR_UUID`

The sketch does not name the command bytes. `CmdCallbacks::onWrite` compares the first payload byte with the same start and stop values as `BleConstants.CMD_START` and `BleConstants.CMD_STOP`. Change those literals together with the Android constants.

## Behavior

- When the phone sends start or stop: `CallMonitorService.onCallState` in [`android/app/src/main/java/com/esheep/callflash/CallMonitorService.kt`](../android/app/src/main/java/com/esheep/callflash/CallMonitorService.kt). Resend spacing is `BleConstants.RESEND_INTERVAL_MS`.
- How the byte is written: `BleController.writeCommand` in [`android/app/src/main/java/com/esheep/callflash/BleController.kt`](../android/app/src/main/java/com/esheep/callflash/BleController.kt).

[`android/README.md`](../android/README.md) links here and does not keep its own UUID or command table.
