# RELEASE_CHECKLIST

Контрольный список перед установкой и проверкой `com.c207.drive` (multi-module, ветка `redesign-techdebt`).

## 0. Обязательные ограничения
- [ ] `versionCode = 2` и `android:sharedUserId="android.uid.system"` сохранены.
- [ ] Package: `com.c207.drive`.
- [ ] Нет записи в OEM/system partition.
- [ ] Нет CAN write path (только чтение / диагностика).
- [ ] Debug HTTP/NDJSON слушает только loopback (`127.0.0.1`) и выключен по умолчанию.
- [ ] Имя БД журнала остаётся `board_journal.db` (без destructive migration).
- [ ] Smoke-тесты на эмуляторе выполняются только на `emulator-5554` (никогда не трогать `192.168.1.92:5555`).

## 1. Unit / Robolectric тесты

```powershell
$t = 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools'
$env:JAVA_HOME = "$t\jdk"
$env:ANDROID_HOME = "$t\android-sdk"
& "$t\gradle\bin\gradle.bat" --offline :app:testDebugUnitTest --no-daemon
```

Ожидаемый результат: `BUILD SUCCESSFUL` (включая `BoardJournalDbRobolectricTest` и `ArchitectureGuardTest`).

## 2. Quality gates

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-raw-thread.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-double-bang.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-utf8.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-modules.ps1
```

Ожидаемый результат: все проверки выводят `OK`.

## 3. Сборка debug APK

```powershell
& "$t\gradle\bin\gradle.bat" --offline :app:assembleDebug --no-daemon
```

Артефакт: `app/build/outputs/apk/debug/app-debug.apk`.

## 4. Emulator smoke (только `emulator-5554`, platform-signed APK)

> **Ограничение S7 (`sharedUserId`):** из-за `android:sharedUserId="android.uid.system"` обычный debug-signed APK отклоняется стоковым `emulator-5554` с ошибкой `INSTALL_FAILED_SHARED_USER_INCOMPATIBLE`. Для runtime smoke на `emulator-5554` обязательно использовать **platform-signed APK** (тот же debug-билд, выровненный `zipalign` и подписанный AOSP platform key с `--v4-signing-enabled false`).

```powershell
$adb = 'D:\TCL\platform-tools\adb.exe'
$unsigned = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug.apk'
$aligned  = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug-aligned.apk'
$signed   = 'D:\GT7\C207Drive\app\build\outputs\apk\debug\app-debug-platform.apk'
& "$t\bt\zipalign.exe" -p -f 4 $unsigned $aligned
& "$t\bt\apksigner.bat" sign --v4-signing-enabled false --key "$t\aosp_key\platform.pk8" --cert "$t\aosp_key\platform.x509.pem" --out $signed $aligned
& $adb -s emulator-5554 install -r $signed
& $adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
Start-Sleep -Seconds 5
& $adb -s emulator-5554 shell pidof com.c207.drive
& $adb -s emulator-5554 logcat -d -b crash
```

Ожидаемый результат: `Success`, непустой `pidof com.c207.drive`, пустой `logcat -b crash`.

В отчёте smoke обязательно зафиксировать:
- package и `versionCode`,
- путь подписи (`AOSP platform-signed APK`),
- `pidof com.c207.drive`,
- результат `logcat -b crash` и проверку переключения/восстановления сцен.
