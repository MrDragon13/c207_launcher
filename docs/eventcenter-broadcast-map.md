# EventCenter Broadcast Map (извлечено из `d:\GT7\backup\apks\zxw_product\EventCenter\EventCenter.apk`)

**Пакет-источник:** `com.szchoiceway.eventcenter`  
**Важно:** в `EventCenter.apk` **нет** `android.permission.INTERNAL_SYSTEM_WINDOW`, поэтому `EventCenterBridge.registerReceiver` должен вызываться **без** `broadcastPermission`.

## 1. Телеметрия и CAN
- `com.choiceway.eventcenter.EventUtils.ZXW_CAN_SPEED_EVT` (`ZXW_CAN_SPEED_EVT_EXTRA`) — скорость (`km/h`).
- `com.choiceway.eventcenter.EventUtils.ZXW_CAN_ROTATING_SPEED_EVT` (`ZXW_CAN_ROTATING_SPEED_EVT_EXTRA`) — обороты (`RPM`).
- `com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT` (`ZXW_CAN_SEATBELT_EVT_EXTRA`) — ремень (полярность требует проверки на C207).
- `com.szchoiceway.eventcenter.EventUtils.MCU_CAR_CAN_INFO` (`CAR_CAN_DATA` / `EventUtils.CAR_CAN_DATA`) — сырые CAN-байты.
- `com.choiceway.eventcenter.EventUtils.MCU_MSG_CAN_ALL_INFO` — расширенный CAN-пакет.
- `com.szchoiceway.eventcenter.ACTION_WYD_WIDGETS_CAR_INFOR_EVT` — сводка авто для штатных виджетов.
- `com.choiceway.eventcenter.EventUtils.KSW_ZXW_VIDEO_BAN_PARK` (`EXTRA_PARK`) — паркинг/ручник.
- `com.szchoiceway.eventcenter.MCU_CAR_CAN_RADAR_INFO` / `ZXW_ACTION_MCU_CAR_CAN_RADAR_INFO` — парктроники.

## 2. Климат-контроль
- `ZXW_ACTION_REQUEST_AIR_DATA` — запрос актуальных данных климата.
- `ZXW_ACTION_SEND_AIR_DATA` (`ZXW_ACTION_SEND_AIR_DATA_KEY`) — ответ/обновление байтов климата.
- `ZXW_ACTION_SHOW_AIR_DIALOG` / `ZXW_ACTION_HIDE_AIR_DIALOG` — показ/скрытие штатной плашки климата.
- `com.choiceway.eventcenter.CanUtils.CAN_SHOW_AIR_INFO_EVT` / `CMD_CAR_AIR` (`EventUtils.CAR_AIR_DATA`).

## 3. Аппаратные кнопки и громкость
- `com.choiceway.eventcenter.EventUtils.ZXW_CAN_KEY_EVT` (`ZXW_CAN_KEY_EVT_EXTRA`), `ZXW_CAN_KEY_EVT_NEXT`, `ZXW_CAN_KEY_EVT_PREV`, `ZXW_CAN_KEY_EVT_PLAY_PAUSE`.
- `com.choiceway.eventcenter.EventUtils.ZXW_KEY_EVT` (`ZXW_KEY_EVT_EXTRA`).
- `com.choiceway.eventcenter.EventUtils.ZXW_CAN_WHEEL_TRACK_EVT` (`EXTRA`).
- `com.choiceway.eventcenter.EventUtils.ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_EVT` (`DATA`) — шайба COMAND.
- `ZXW_ACTION_SYS_DSP_VOL_VALUE_EVT` (`EXTRA`) — значение громкости DSP.

## 4. Системные свойства из `d:\GT7\backup\getprop.txt`
- `zxw.sys.state.mipi.original.signal` (`0`/`1`) — активен ли штатный экран COMAND/NTG.
- `zxw.sys.data.acc_state` (`0`/`1`) — состояние ACC.
- `service.adb.tcp.port` (`5555`).

## 5. Ключи `SysVar.db` (`d:\GT7\backup\sysvar_dump.txt`)
- `COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS`
- `KESAIWEI_AMBIENT_LIGHT_R_VALUE` / `G_VALUE` / `B_VALUE`
- `COM.KESAIWEI_EQ_MODE_SELECT` / `LOW` / `MID` / `HIGHT`
- `KESAIWEI_RECORD_CAR_TYPE` (`200`), `KESAIWEI_RECORD_BELT`, `KESAIWEI_RECORD_PARK`.
