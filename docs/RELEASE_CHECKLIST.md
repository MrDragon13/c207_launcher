# Release Checklist (C207 Drive)

Цель: безопасно собрать и проверить релиз `com.c207.drive` после редизайна (multi-module).

## 0. Инварианты (перед любым релизом)

- [ ] `versionCode = 2` и `android:sharedUserId="android.uid.system"` не изменены.
- [ ] Package остаётся `com.c207.drive`.
- [ ] Нет записи в OEM/system partition.
- [ ] Нет CAN write path (только чтение/парсинг).
- [ ] Debug HTTP/NDJSON loopback-only (`127.0.0.1`) и OFF by default.
- [ ] Никакого включения Wi-Fi ADB через импорт бэкапа.
- [ ] Эмуляторный smoke только на `emulator-5554` (никогда `192.168.1.92:5555`).

## 1. Unit/replay

```powershell
# unit/replay
$env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'
$env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'
& 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat' --offline testDebugUnitTest
```

Ожидаемо: `BUILD SUCCESSFUL`.

## 2. Quality gates

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-raw-thread.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-no-double-bang.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-utf8.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/quality/check-modules.ps1
```

Ожидаемо: все `OK`.

## 3. Сборка

```powershell
$env:JAVA_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\jdk'
$env:ANDROID_HOME='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk'
& 'C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\gradle\bin\gradle.bat' --offline clean testDebugUnitTest assembleDebug
```

Артефакт: `app/build/outputs/apk/debug/app-debug.apk`.

## 4. Emulator smoke (только emulator-5554)

```powershell
# emulator smoke (emulator-5554 only)
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
adb -s emulator-5554 logcat -d -b crash
```

Расширенный вариант (с явным adb и проверкой pid):

```powershell
$adb='C:\Users\Maksim\.gemini\antigravity\brain\77acfffe-293c-4abc-acd8-58a60e9ec533\scratch\tools\android-sdk\platform-tools\adb.exe'
& $adb devices
& $adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
& $adb -s emulator-5554 shell am start -n com.c207.drive/.MainActivity
Start-Sleep -Seconds 5
& $adb -s emulator-5554 shell pidof com.c207.drive
& $adb -s emulator-5554 logcat -d -b crash
```

Ожидаемо: в `adb devices` используется только `emulator-5554`; APK установлен; Activity запущена; `pidof` возвращает pid; в crash-логах нет нового краша.

## 5. Финальная фиксация

- [ ] Обновить `docs/REDESIGN_FINAL_RESULTS.md` (тесты, APK путь/hash, smoke evidence, commit).
- [ ] Убедиться, что `docs/ARCHITECTURE.md` отражает актуальный граф модулей и правила владения.
- [ ] Зафиксировать commit с документацией/гейтами.
