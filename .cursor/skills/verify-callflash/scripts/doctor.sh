#!/usr/bin/env bash
# Read-only. Does not start Gradle, install an APK, or talk to BLE.
set -u

ROOT=$(cd "$(dirname "$0")/../../../.." && pwd)
cd "$ROOT"

require_device=no
if [[ $# -gt 0 ]]; then
  if [[ $# -eq 1 && $1 == "--require-device" ]]; then
    require_device=yes
  else
    echo "usage: .cursor/skills/verify-callflash/scripts/doctor.sh [--require-device]" >&2
    exit 1
  fi
fi

root_ok=no
if [[ -f android/settings.gradle.kts && -f android/app/build.gradle.kts ]]; then
  root_ok=yes
fi

java_major=0
java_ok=no
if command -v java >/dev/null 2>&1; then
  java_line=$(java -version 2>&1 | head -n 1 || true)
  if [[ $java_line =~ \"([0-9]+) ]]; then
    java_major=${BASH_REMATCH[1]}
  fi
  if [[ $java_major -ge 17 ]]; then
    java_ok=yes
  fi
fi

gradlew_executable=no
if [[ -x android/gradlew ]]; then
  gradlew_executable=yes
fi

wrapper_jar=no
if [[ -f android/gradle/wrapper/gradle-wrapper.jar ]]; then
  wrapper_jar=yes
fi

compile_sdk=$(grep -E '^[[:space:]]*compileSdk[[:space:]]*=' android/app/build.gradle.kts 2>/dev/null | head -n 1 | grep -oE '[0-9]+' | head -n 1 || true)

sdk_dir=""
if [[ -f android/local.properties ]]; then
  sdk_raw=$(grep -E '^sdk\.dir=' android/local.properties | head -n 1 || true)
  sdk_raw=${sdk_raw#sdk.dir=}
  sdk_raw=${sdk_raw%$'\r'}
  sdk_dir=${sdk_raw//\\:/:}
fi
if [[ -z $sdk_dir && -n ${ANDROID_HOME:-} ]]; then
  sdk_dir=$ANDROID_HOME
fi
if [[ -z $sdk_dir && -n ${ANDROID_SDK_ROOT:-} ]]; then
  sdk_dir=$ANDROID_SDK_ROOT
fi

sdk_platform_present=no
if [[ -n $sdk_dir && -n $compile_sdk && -d $sdk_dir/platforms/android-$compile_sdk ]]; then
  sdk_platform_present=yes
fi

build_blockers=()
if [[ $root_ok != yes ]]; then
  build_blockers+=("bad_root")
fi
if [[ $java_ok != yes ]]; then
  build_blockers+=("jdk")
fi
if [[ $wrapper_jar != yes ]]; then
  build_blockers+=("wrapper_jar")
fi
if [[ $gradlew_executable != yes ]]; then
  build_blockers+=("gradlew_not_executable")
fi
if [[ -z $compile_sdk ]]; then
  build_blockers+=("compile_sdk")
fi
if [[ $sdk_platform_present != yes ]]; then
  build_blockers+=("android_sdk_platform")
fi

adb_present=no
if command -v adb >/dev/null 2>&1; then
  adb_present=yes
fi

serial_set=no
if [[ -n ${CALLFLASH_SERIAL:-} ]]; then
  serial_set=yes
fi

disposable=no
if [[ ${CALLFLASH_DISPOSABLE:-} == 1 ]]; then
  disposable=yes
fi

adb_state=no-adb
if [[ $adb_present == yes ]]; then
  if [[ $serial_set == yes ]]; then
    adb_state=$(adb -s "$CALLFLASH_SERIAL" get-state 2>/dev/null || true)
    if [[ -z $adb_state ]]; then
      adb_state=missing
    fi
  else
    adb_state=unset
  fi
fi

device_blockers=()
if [[ $adb_present != yes ]]; then
  device_blockers+=("adb")
fi
if [[ $serial_set != yes ]]; then
  device_blockers+=("serial")
fi
if [[ $disposable != yes ]]; then
  device_blockers+=("not_disposable")
fi
if [[ $adb_state != device ]]; then
  device_blockers+=("adb_state")
fi

if [[ ${#device_blockers[@]} -eq 0 ]]; then
  device_verdict=ready
else
  device_verdict=blocked
fi

head_commit=$(git rev-parse HEAD 2>/dev/null || echo unknown)
version_lines=$(grep -E 'version(Code|Name)[[:space:]]*=' android/app/build.gradle.kts 2>/dev/null | tr '\n' ';' || true)

echo "root: $ROOT"
echo "root_ok: $root_ok"
echo "head_commit: $head_commit"
echo "java_major: $java_major"
echo "java_ok: $java_ok"
echo "readme_jdk: 17+"
echo "gradlew_executable: $gradlew_executable"
echo "wrapper_jar: $wrapper_jar"
echo "compile_sdk: $compile_sdk"
echo "sdk_dir: $sdk_dir"
echo "sdk_platform_present: $sdk_platform_present"
echo "gradle_version_lines: $version_lines"

if [[ ${#build_blockers[@]} -eq 0 ]]; then
  echo "build_verdict: ready"
  echo "build_blockers: none"
  build_ready=yes
else
  echo "build_verdict: blocked"
  joined=$(IFS=,; echo "${build_blockers[*]}")
  echo "build_blockers: $joined"
  build_ready=no
fi

echo "adb: $adb_present"
echo "serial_set: $serial_set"
echo "disposable: $disposable"
echo "adb_state: $adb_state"
echo "device_verdict: $device_verdict"
if [[ ${#device_blockers[@]} -eq 0 ]]; then
  echo "device_blockers: none"
else
  joined=$(IFS=,; echo "${device_blockers[*]}")
  echo "device_blockers: $joined"
fi

echo "adb_devices_begin"
if [[ $adb_present == yes ]]; then
  adb devices -l | sed 's/^/adb_devices: /'
else
  echo "adb_devices: none"
fi
echo "adb_devices_end"
echo "ble_call_vendor_proof: not-covered-by-doctor"
echo "require_device: $require_device"

if [[ $build_ready != yes ]]; then
  exit 2
fi
if [[ $require_device == yes && $device_verdict != ready ]]; then
  exit 3
fi
exit 0
