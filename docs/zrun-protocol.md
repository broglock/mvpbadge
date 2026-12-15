# ZRun / E87 badge protocol (from the ZRun app)

Date: 2026-11-30
Source: `com.zijun.zrun` "ZRun" **v2.9.9** (versionCode 2026112114), pulled from the
Pixel on 2026-11-30 to `apk/com.zijun.zrun/` (git-ignored). Decompiled with jadx 1.5.7 to
`apk/com.zijun.zrun/jadx/`. Every class path below is relative to
`apk/com.zijun.zrun/jadx/sources/`.

Method: static reading of the decompiled code only. Nothing was sent to the badge.
"(inferred)" marks a conclusion not read directly from code. Obfuscated classes are named
by path (e.g. `fo/r.java`); where Kotlin metadata gives the real name it is in brackets
(`fo/r.java` = `com.zijun.zrun.core.manager.AppBleManager`, `fo/b.java` = `AIManager`).

Anti-goal reminder (design.md): this document is for interoperability. We do not copy
ZRun code, art or branding, and we never change the badge firmware.

---

## 1. Chip / SDK family and how the app recognises the E87

**Chip: JieLi (杰理).** USB shows "BR35 UDISK" (VID 0x3654 / PID 0x4B55). The app bundles
the JieLi watch SDK stack: `com/jieli/jl_rcsp`, `bluetooth_connect`, `watchtool`,
`jl_fatfs`, `jl_bt_ota`, and the native libs `libjl_auth`, `libjl_crc`, `libjl_enc`,
`libjl_fatfs`, `libjl_pack_format`, `libjl_opus`, `libjl_speex`.
`RcspConstant.JL_VID = 1494` (0x05D6). The SDK's chip enum
(`com/jieli/bluetooth_connect/constant/JLChipFlag`) has no BR35 entry. The badge reports
its own `sdkType` at runtime in the RCSP TargetInfo response. **The capture confirms
sdkType 13 = `JL707N_WATCH` and project code `jl_sdk_ac697_publish` (§8.2).** The badge
therefore runs JieLi's watch SDK firmware.

**Two protocols on the same BLE device:**

| Protocol | Owner | Carries |
|---|---|---|
| **QX / "legacy"** | vendor SDK `com/qix/library/**` | bind, every setting, badge info, battery, **all badge→phone events**, AI text, watch-face push |
| **JieLi RCSP** | `com/jieli/**` | **media file transfer** (images/videos), **badge mic audio** (OPUS), OTA, auth |

Classic A2DP/HFP is also reconnected by the app (§2).

**Recognition. There is no "E87" name check anywhere** (grep finds "E87" only in
bouncycastle).
- Scan filter: service UUID `0000FD00`, 30 s scan. See `com/zijun/zrun/ui/device/connect/a.java` `N()`.
- Classification comes from the **0xFF manufacturer AD structure**. The bytes are taken
  straight after the AD type, so no company ID comes first. Parsers: `en/b.java` (`b()`, `d()`)
  and `com/qix/library/legacysdk/internal/connection/adv/BleAdvertisementParser.parseCustomData`.

| Byte | Meaning |
|---|---|
| 0 | device type tag (`dn/d.java`): 0xB9 WATCH, 0xB0 PHONE_CASE, 0xB1 ALARM_CLOCK, 0xB2 SPEAKER, **0xB3 = 179 = `BAJI` "吧唧" (badge)** |
| 1 | shape (`dn/c.java`): 0x6C square, 0x6D circle |
| 2..7 | MAC address (saved as pref `device_adv_mac`) |
| 8..9 | project number, LE16. Used for the product icon URL `admin.zgntec.com/...preview?adaptNum=<n>` (`a.J()`) |

- `LegacyConnection.AnonymousClass2.onScanResult` keeps only BAJI devices.
- If the advertisement also lists `0x1812` (HID), the app sets `device_is_hid=true` and
  bonds over classic BT (`com/qix/library/sdk/HIDBondUtils`). The USB descriptor shows HID, so
  this probably applies to the E87 (inferred).
- Routing: `fo/r.java` `j1(mac)` calls `yl.w.g().e(mac, yl.z.FORCE_LEGACY)`, so the QX
  legacy engine (`com/qix/library/orchestration/LegacyProtocolEngine`) is always used.
  After bind succeeds, `LegacyConnection.startJlConnection()` connects
  `JLBluetoothHelper.connectDevice` (`com/jieli/watchtool/JLBluetoothHelper`) to the
  **same MAC** over BLE for RCSP.

## 2. UUIDs and classic profiles

**QX service** (`com/qix/library/bluetooth/ConstantsUUID`, used by `BLEBluetooth`):

| UUID | Name | Use |
|---|---|---|
| `0000FD00-0000-1000-8000-00805f9b34fb` | FILTER | advertised; scan filter |
| `C2E6FD00-E966-1000-8000-BEF9C223DF6A` | RX_SERVICE | main service |
| `C2E6FD01-…` | NOTIFY | badge → phone (indication) |
| `C2E6FD02-…` | WRITE | phone → badge commands (`writeRXCharacteristic`) |
| `C2E6FD03-…` | CONTROL_POINT | "get" requests and OTA (`writeRXCharacteristicRequest`); also indicates |
| `C2E6FD04-…` / `FD05` | CAMERA_FAST_WRITE / NOTIFY | fast JPEG preview session (`wn/p.java`) |
| `00003802` / `00004a02` | — | Alipay payment-certification only |

- The CCCD is set to INDICATION on FD01, FD03 and 4A02, and to NOTIFICATION on FD05 (`enableTXNotification`).
- Then `requestMtu(512)` is called; `onMtuChanged` sets the chunk size to `mtu - 6` (20 before the MTU change).

**JieLi RCSP** (`com/jieli/bluetooth_connect/constant/BluetoothConstant`):
- Service `0000ae00-…`, write `ae01` (phone → badge), notify `ae02` (badge → phone).
- SPP `00001101` or the JieLi SPP UUID `0000ae00-0000-1000-8000-00805f9b34fc`. The SDK
  supports RCSP over SPP, but this app's connect path uses BLE (`BluetoothHelper`, way 0).

**Classic:** A2DP `110B`, HFP `111E`. `fo/r.java`
`$scheduleClassicProfileReconnect$1` calls `BluetoothProfile.connect` by reflection for
profile 2 (A2DP) and 1 (HFP). Phone audio (TTS, music) therefore plays on the badge
speaker over A2DP (inferred, consistent with design.md: "badge speaks").

## 3. Packet formats

### 3.1 QX frame (primary control channel)

Built by `com/qix/library/sdk/BTCommandManager` (`sendCommandData`,
`sendRequestConfigCommandData`, `getHeadCommand`, `getFlagStatus`, `getCheck`):

```
9E | sum8 | flags | cmd | lenLo lenHi | payload…
```
- `sum8` = `(sum of all bytes from offset 2 to end) & 0xFF`. `getCheck` is an additive
  checksum, not a CRC.
- `flags` bit 7 = read/"request config" frame (sent on FD03); bits 6..3 = serial 0–15;
  bit 2 = multi-packet (`len+6 > 20`); bit 1 = ack wanted; bit 0 = this frame is a response.
  Meanings of bits 1 and 0 come from the receive-side handling (inferred from
  `ReceiveCommandParse.flagStatuParse`).
- Ack: cmd **`0xFF`** with payload `{echoedCmd, status}`, where 0 = OK
  (`ReceiveCommandParse.responseStateParse`). When a badge frame has bit 1 set, the phone
  replies `0xFF {cmd, 0}`.
- Send: write the first `mtuValue` bytes, then the rest in `onCharacteristicWrite` with
  5 ms sleeps. On a write error the whole frame is re-sent. `SendCommandManager` sends the
  next queued frame only after the ack.
- Receive: `ReceiveCommandCheck.commandCheck` reassembles frames in a 4096-byte buffer
  (1000 ms timeout); total length = len + 6. Dispatch goes through
  `ReceiveCommandParse.commandParse` to `IReceiveListener.onReceiveData`, implemented in
  `fo/r.java` (AppBleManager) and `LegacyOrchestration`.
- Protocol version ("pact") comes from the bind reply; default 23. Some payload layouts
  depend on it.

**Bind (must come first):** `command_a2d_bindRequest` sends cmd `0x60` with 13 bytes:
`[0] = (12h<<2)|(lang≠zh<<1)`, `[1..6]` = 6-byte id (LE), `[7..12]` = the id again. The
reply is `0x61`, state 0 = OK (`LegacyConnection.handleBind`, `bindResponseParse`). It
carries the pact version, firmware version (10 ASCII), function bitmap, UI version,
platform and serial number. The init order is in
`com/qix/library/orchestration/InitCommand.Kind`, run by `LegacyOrchestration`.

### 3.2 JieLi RCSP frame (file transfer and audio)

Built by `com/jieli/jl_rcsp/tool/datahandles/ParseHelper.packSendBasePacket`; parsed by
`BasePacketParse.findPacketData`:

```
FE DC BA | flags | opcode | lenHi lenLo | body | EF
flags: bit7 = command (0 = response), bit6 = needs response
command body:  sn [xmOpcode if opcode==0x01] params
response body: status sn [xmOpcode] params
```
- **No checksum or CRC on the frame.** `CryptoUtil.CRC16` (native) is used only for
  file and OTA data integrity.
- Big-endian length. The parser rejects a length greater than maxRecvMtu-8 and requires
  `EF` at the end. Partial data is buffered.
- `sn`: 8-bit, one counter per device, random start (`SnGenerator`). Responses are matched
  on (opcode, sn) in `RcspDataHandler`.
- Timeout 2000 ms (`Option.cmdTimeout`), up to 3 re-sends, then `BaseError(12290)`.
- BLE MTU: request 509+3 = 512 (`ConfigHelper.getBleMtu`), chunks of mtu-3
  (`SendBleDataThread`). The protocol MTU comes from TargetInfo or `0xD1`
  (`DEFAULT_PROTOCOL_MTU` 530).
- Example: GetTargetInfo, built by hand from the code:
  `FE DC BA C0 03 00 06 <sn> FF FF FF FF 00 EF`.

**Device auth (before any RCSP traffic):** `com/jieli/jl_rcsp/impl/RcspAuth`, native
`libjl_auth` (`getRandomAuthData`, `getEncryptedAuthData`). These are raw unframed
bytes on AE01/AE02:
1. Phone → badge: `FE DC BA C0 06 00 02 00 01 EF` (reset auth flag).
2. Phone → badge: 17-byte random challenge R.
3. Badge → phone: `01` + 16 bytes. This must equal `getEncryptedAuthData(R)`, otherwise error 40980.
4. Phone → badge: `02 70 61 73 73` ("\x02pass").
5. Badge → phone: a 17-byte challenge D starting `00`. Phone → badge: `getEncryptedAuthData(D)`.
6. Badge → phone: `02 pass`. Auth OK.

The timeout is 5000 ms in this app, with 2 retries; on failure the app disconnects. **The
crypto is inside `libjl_auth.so` and was not analysed.** Our app will need either that
algorithm or an equivalent (open question, §9).

Connect sequence after auth (`RcspOpImpl.handleDeviceConnectedEvent`): change MTU, then
GetTargetInfo `0x03` (mask 0xFFFFFFFF), then `0xD9` if supported, then time sync, then init done.

**RCSP opcodes used with this badge** (`com/jieli/jl_rcsp/constant/Command`; full table
in the SDK):

| Opcode | Name | Use here |
|---|---|---|
| 0x01 | DATA (+xmOpcode) | xmOp 4 = voice data from badge |
| 0x03 | GET_TARGET_INFO | connect |
| 0x04 / 0x05 | RECEIVE_SPEECH_START / STOP | badge starts/stops mic stream |
| 0x1B | START_LARGE_FILE_TRANSFER | upload |
| 0x1C | STOP_LARGE_FILE_TRANSFER | upload end (badge → phone) |
| 0x1D | LARGE_FILE_TRANSFER_OP | badge pulls data blocks |
| 0x1E | CANCEL_LARGE_FILE_TRANSFER | cancel |
| 0x1F | FILE_BROWSE_DELETE | delete (music/record screens only) |
| 0x20 | LARGE_FILE_TRANSFER_GET_NAME | badge asks for the final file name |
| 0x21 | NOTIFY_PREPARE_ENV | upload step 1 |
| 0x23 | DELETE_FILE_BY_NAME | — |
| 0x24 | READ_FILE_FROM_DEVICE | read-back |
| 0x27 | DEV_PARAM_EXTEND | upload step 2 (if CRC16 supported) |
| 0x08 / 0x09 | SET_SYS_INFO / SYS_INFO_AUTO_UPDATE | volume/light attrs exist in SDK, **unused by app** |

## 4. Commands

### 4.1 Upload image / video / GIF / slideshow (the badge "wallpaper")

The view model is `sp/o0.java` (BadgeViewModel). The chain is
`R(type, preview, push)` (local history, Room) → `Q(path)` → `W` → `P` → `O` → `t`:

1. QX `0xC6 {01}`: refresh badge info (10 s timeout). The reply `0xC7` gives the size and free memory (§5).
2. Free-space check: file KB ≤ reported memory KB (`o0.W()`; SDK twin
   `MemoryCheck.hasEnoughMemory`, error 1006 "Memory is full").
3. QX `0xDC {0x0C}` (`fo/r.java` `V3(BADGE)`; `ro/a0.BADGE = 12`). Wait for ack `0xFF {DC, 00}` (`fo/r.java` `I1()`).
4. RCSP transfer: `fo/f0.java` `r()` picks the storage whose name contains
   `"SD Card 1"` and runs `com/jieli/jl_rcsp/task/TransferTask` with `WatchManager`:
   - `0x21` NotifyPrepareEnv, then `0x27` DevParamExtend (if `isSupportPackageCrc16`), then
     `0x1B` StartLargeFileTransfer (temp name `"%08x.tmp\0"`, size, crc16);
   - the badge pulls data with `0x1D`;
   - the badge asks `0x20` GetName; the phone answers with `new File(path).getName()`;
   - the badge ends with `0x1C`; cancel is `0x1E`.
   - SDK twin: `com/qix/library/legacysdk/internal/transfer/JieLiFileOperate.startSendFile1`
     (5 s ack timeout, 20 s progress watchdog).
5. On-badge file name = local name: `f_<sec>.jpg`, `v_<ms>.avi`, `gif_<ms>_push.avi`,
   `slideshow_<ms>_push.avi`. Files appear to live in folder `BAG`, because file browse enters
   `"BAG"` (`fo/f0` `onFolderReceiver`). That the firmware files uploads there is inferred.

Upload entry points: `sp/t5.java` (single image), `sp/a7.java` + `sp/g7.java` (video),
`sp/k3.java` (GIF), `sp/n4.java` + `sp/x4.java` (slideshow), `sp/b2.java` (danmaku/scrolling text).

### 4.2 Delete, list and select current item

- **The app has no badge-media list, delete or select command.**
  `o0.I()` → `fo/f0.m()` (`FileBrowseManager.loadMore`) only logs results and has no
  caller in the fragments (inferred). RCSP delete (`FileBrowseManager.deleteFile`, `0x1F`)
  is used only in `ui/device/music/a.java` and `ui/device/record/c.java`.
- Behaviour on the badge (inferred): the firmware shows the newest upload or lets the user
  swipe through stored files. **Switching clips by command is not supported by anything
  the app uses** (see §9; this matters for the avatar plan).
- The **watch-face** feature has select and delete, over QX: `0x19 [count, idx]` select
  (`fo/r.java` `O3`); `0x4C [op, idLE16]`, where op 0 registers, 1 deletes, 2 sets custom (`f3`, `P3`);
  `0x4B` lists. Dials are pushed by `DialTool` + `UpdateManager` (`0xC0` header,
  `0xC2` data chunks) in a 27-byte `BC AF type …` container (LE32 length at [13..16],
  CRC16 at [25..26]) holding `'BM' w h 16 0x80` + big-endian RGB565, or `'V' …` + raw AVI.
  Used by `ui/device/dial/b.java` (VideoDialActivity), `dp/c0.java`, `dp/p.java`.
  Whether the E87 firmware has dial slots is unknown.

### 4.3 Volume

- **No volume command in QX** (`CommandCode` and `BTCommandManager` contain no "volume").
- RCSP has `SET_SYS_INFO 0x08`, function `0xFF`, attribute `SYS_INFO_ATTR_VOLUME=1`
  (`AttrAndFunCode`), and change events via `0x09` → `OnRcspEventListener.onVolumeChange`.
  **The app never calls or registers these.**
- The badge volume is most likely Android media volume over A2DP/AVRCP (inferred).

### 4.4 Brightness and screen

- No brightness level. RCSP `SYS_INFO_ATTR_LIGHT=7` exists but is unused.
- Screen-on timeout: QX `0x1B {index}`, where index = UI list position + 1 (inferred; not seconds).
  The call path is `MoreSettingActivity` → `fo/r.java` `b4(i)` → `command_a2d_setDormant`; get is
  `command_a2d_getDormant`, parsed by `dormantReturnParse`.
- Raise-to-wake: `0x08 {3|0}` (`command_a2d_setRaiseHand`).

### 4.5 Device info and battery

| What | Request | Reply / parser |
|---|---|---|
| Badge info | `0xC6 {01}` (`command_a2d_req_badge_info`) | `0xC7` sub 1: `[1..2]` screenW, `[3..4]` screenH, `[5..6]` picW, `[7..8]` picH (LE16), `[9..12]` memory KB (LE32). `badgeInfoReturnParse`, stored as prefs `badge_pic_w`/`badge_pic_h` |
| Transcode config | `0xC6 {20, 01}` | `0xC7` sub 0x20: supportParamType, supportParamFlag, configFlag; if 2: videoQuality[3], videoFps[4], imageQuality |
| Firmware version | `0x28` | 28 ASCII bytes: pact 3 + fw 10 + UI 5 + date 10 (`versionReturnParse`) |
| Capability bitmap | `0x0C` | `FunctionReturn`; app tests bits (71 = AI chat, 47 = camera) via `oo/y0.h` |
| AI config | `0x8E {0,n}` | sub 0 `AIFunctionReturn` (provider, supports chat/record/interpretation…); sub 1 `AIAudioConfigReturn` (way, encodingType, sampleRate, frameSize, frameCount) |
| Battery | `0x29 {mask}` (`command_a2d_requestData`; init uses 191, `t4()` uses 2) | `0x27 {status, percent}` (`batteryReturnParse` → `fo/r.java` `V0`). **Tested on the E87 (2026-12-01): only mask bit `0x80` brings `0x27`;** mask 2 returns just `0x21 {00 02}`/`{01 02}` (sync start/end) with no data. Every request is wrapped in `0x21 {00 mask}` ... `0x21 {01 mask}`. Mask `01` also returns `0x22`, mask `04` returns `0x24` (meaning unknown) |
| JieLi TargetInfo | RCSP `0x03` (SDK-internal) | `TargetInfoResponse`: name, sdkType, vid/pid/uid, battery, volume/maxVol, edrAddr, MTU, capability flags. Not read by the app |

### 4.6 Other QX commands (for reference)

Time `0x02 {yearLE16, M, D, h, m, s}`; language `0x16`; 12/24 h `0x15`; units
`0x13`; do-not-disturb `0x05`; find device `0x80 {0}`; factory reset `0x09 {0}`
(**never send**); unbind `0x62 {1}`; camera mode `0x81 {0 open | 2 close}`; notification
text `0x41 {type, lenLE16, UTF-8 "title:body"}`; file state `0x87`; OTA `0x84`, `0xC0`–`0xC5`
(**never send**). The source is `com/qix/library/command/CommandCode` and the builders are in `BTCommandManager`.

## 5. Media constraints enforced before upload

- **The badge accepts only baseline JPEG or AVI.** The check is
  `com/qix/library/legacysdk/internal/transfer/FileFormatCheck`: `FF D8 FF`, or `RIFF`
  with `AVI ` at offset 8.
- **Resolution: reported by the badge** (`0xC7` picW × picH). The fallback when nothing is
  reported is **368 × 368**, hard-coded in `sp/g7.java` `H()`, `sp/t5.java`, `sp/k3.java`,
  `sp/x4.java`. **The E87 reports screen 360×360 and picture 368×368 (§8.3)**, so uploads are 368×368
and the panel shows 360×360 of them (inferred: the firmware crops 4 px per side).
- **Shape:** the advertisement has a shape tag (square/circle), but **cropping is always
  rectangular** (`CropImageView.c.RECTANGLE` in `sp/t5`). No round mask is applied.
- **Image** (`sp/t5.java`): scaled to picW×picH. The fallback path pads with white up to a
  multiple of 16 (`((i+15)/16)*16`) and encodes YUV420 JPEG via `YuvImage` NV21, quality
  82 or `100 - imageQuality` from the badge (`sp/w.java` `c()`). The ffmpeg path (`W0()`):
  `-i X -vf crop='min(iw,ih*W/H)':'min(ih,iw*H/W)',scale=W:H:flags=lanczos,setsar=1 -q:v 6 -pix_fmt yuvj420p -y out.jpg`
- **Video** (`sp/g7.java` `D`): MP4 input only.
  `-i in -t <dur> -vf scale=W:H:force_original_aspect_ratio=disable:flags=lanczos,setsar=1,fps=N -c:v mjpeg -q:v Q [-c:a pcm_s16le -ar 16000 -ac 1 | -an] -f avi -y v_<ms>.avi`
  - **Duration 3–15 s, default 5** (`sp/a7.java` wheel `jr.f(3,15)`).
  - fps from `{8,12,16,24}`, default 12 (pref `video_fps`).
  - q from `{10,7,5}`, default 7 (pref `video_hd`; 5 for 128×128), or the badge formula `((v*30+50)/100)+1`
    (`sp/w.java`).
  - Audio (pcm_s16le 16 kHz mono) is optional (pref `video_voice_state`).
  - An `eq` contrast filter is added only when the badge sent a custom config.
- **GIF** (`sp/k3.java`): GIF → MP4 at 2W×2H, 12 fps, then
  `-vf scale=W:H:…,setsar=1 -c:v mjpeg -q:v 5 -an -f avi`.
- **Slideshow** (`sp/n4.java`, `sp/x4.java`): 2–15 images, 3 s each by default, made into an
  MJPEG AVI at `-r 1/secs`.
- **Size and storage:** the only limit is file size ≤ free memory reported in `0xC7`. There is
  no slot count (inferred). The badge's USB mass-storage volume (1.4 MB FAT, `badge-dump/`)
  is not where media goes; the owner confirmed on 2026-11-30 that uploads go over Bluetooth.

## 6. Events from the badge to the phone

**The badge sends meaning-level events, not raw button presses or touches.** The firmware
maps buttons to actions (inferred). All are dispatched in `fo/r.java` `onReceiveData`;
constants are in `com/qix/library/command/CommandCode`.

| QX cmd | Constant | Payload | App action |
|---|---|---|---|
| `0xE0` | `COMMAND_RET_CHATAI` | `[0]=1` enter chat; `5` open chat UI (`[1]`=type); `6` close | opens/closes `/app/AiChatActivity` |
| `0xE1` | `COMMAND_RET_CHATAI_VSTREAM` | 0 end, 1 start, 2 clear, 3 fail | logged only |
| `0x8C` / `0x90` | `COMMAND_CON_AI_RECORD` | `{type, action}`: start/stop recording | AIManager mode AI_RECORD |
| `0x8D` | interpretation | start/stop, UI | `/app/InterpretationActivity` |
| `0x88` | translator | `0` enter; `1,a,b` languages | `AIManager.R/X` |
| `0x8F` | schedule | start/stop | AI_SCHEDULE |
| `0xE8` | `COMMAND_RET_AI_DIAL_CMD` | 1 start | AI dial / image creation |
| `0x80` | `COMMAND_CON_FIND` | 1 ring, 0xFF stop | find-phone ringtone |
| `0x81` | `COMMAND_CON_CAMERA` | 0 open, **1/3 shutter**, 2 close, 4 want preview | `CameraActivity.H0()` takes photo |
| `0x82` | music | 1 byte | parsed, not handled (AVRCP likely) |
| `0x83` | call | 0 hang up | `oo/y0.d` |
| `0x70` / `0x73` | WeChat/WhatsApp | messages, voice state | relay |
| `0x27` | battery | `{status, %}` | StateFlow |

**Mic audio, always started by the badge** (`com/jieli/jl_rcsp/impl/RecordOpImpl`,
`com/jieli/watchtool/WatchRecordManager`): RCSP `0x04` RECEIVE_SPEECH_START
`(type, freq, way)`, then `0x01` DATA with xmOp 4 (OPUS blocks), then `0x05` RECEIVE_SPEECH_STOP
`(reason, playTTS, syncIat, syncNlp)`. The phone never calls RCSP `startRecord` and the
app has no `AudioRecord`. **Correction from the capture (§8.6): the phone can start and
stop the badge mic with QX `0xE3 {0x11, aiType}` / `{0x12, aiType}`.** The badge can also
start a recording itself (button).

For our design: the camera shutter (`0x81` 1/3) and AI-chat (`0xE0`) events are the
usable "start a turn from the badge" signals, together with the speech-start/OPUS stream.
Which physical button produces which event is to be confirmed by the snoop log (§8).

## 7. AI / voice / chat features: where they run

| Feature | Badge | Phone | Cloud |
|---|---|---|---|
| Mic capture | **OPUS 16 kHz mono, 40-byte / 20 ms frames** | decode: `com.theeasiestway.opus` (libst_opus) streaming in `rn/d.java` `t()`, `rn/p.java` `a()`; `OpusManager` (libjl_opus) for files | — |
| AI voice chat (`fo/b.java`, `rn/d.java`) | shows status/question/answer text | glue only | default "CT_HELPER": Baidu ASR `vop.baidu.com/server_api`, then LLM via Azure AI Foundry + vendor proxy `swapi.yueqizhixiang.com/llm/gpt`, `api.lizheng.design`. Alt "SPARK_CHAIN": iFlytek ASR "iat", then Spark `generalv3.5`, then iFlytek TTS (`x4_yezi`) |
| TTS playback | speaker via **A2DP** (inferred) | `com/zijun/voicelib/player/AudioPlayer` AudioTrack PCM16 | iFlytek / Baidu / Azure TTS |
| Recording + summary | — | — | iFlytek RAASR + Spark LLM (`voicelib/iflytek/transcription`, `summarization`) |
| Interpretation / translator | text via `0x8D` sub 7/8, `0x88` sub 4/5 | — | iFlytek RTASR, `swapi.yueqizhixiang.com/dmp/llm/translate-1`, Azure speech |
| AI image / dial | receives image file (RCSP) | — | `CtHelper.aiImageWithBodyV3` / iFlytek TTI |
| WeChat | text/voice | — | hosted client `q.lizheng.design:8072` |
| WhatsApp | text | native `libwatchchat_wa_native_poc` (inferred, on the phone) | — |

**Text to the badge:** QX `0xE3` status (1 listening, 2 saved, 4 thinking, 5 question
follows, 7 answer follows, 11 error, 13 failed), `0xE4` recognised question text, `0xE5`
answer text (`COMMAND_SEND_CHATAI_OPST/REQTXT/RESTXT`). So the badge firmware has its own
built-in chat UI that we can drive with text (inferred from the payloads; the rendering is
in firmware).

**There is no on-phone ASR or LLM, and nothing AI runs on the badge** beyond mic encoding and
text display.

The app embeds third-party API credentials (iFlytek in `rn/d.java`; others in
`com/artillery/ctc/l.java`, `ctc/i.java`, `fo/b.java`). They were deliberately not copied here, and our app must
not use them.

## 8. HCI snoop capture, 2026-11-30

**Source:** `apk/bugreport-2026-11-30.zip`, which contains
`FS/data/misc/bluetooth/logs/btsnoop_hci.log` (1 MB, 13:45–14:56 UTC; the phone is on
UTC−5). Extracted and decoded files are in `apk/snoop-2026-11-30/` (git-ignored):
- `att.tsv`: every ATT write and notification, one per line, with the QX command or RCSP
  opcode decoded;
- `classic.txt`: connections, L2CAP channels, HFP and AVRCP traffic.

The decoder scripts are throwaway and were not kept in the repo. The log also holds the
phone's own number (HFP `+CNUM`); it is deliberately not copied here.

The owner's steps were: connect in ZRun, upload one image, upload one short video,
change volume, press both buttons, tap the screen.

### 8.1 Links and handles

The badge uses **one address, `36:83:00:00:10:d3`**, for both BLE and classic.

| Link | Handle | What it carries |
|---|---|---|
| LE | `c040` | GATT. QX writes go to ATT handle **0x000C** (FD02, Write Command). QX replies come on **0x000E** (FD01, Indication) and acks on **0x0011** (FD03, Indication). RCSP writes go to **0x0006** (AE01, Write Command) and replies come on **0x0008** (AE02, Notification) |
| BR/EDR | `c00b`, later `c00d` | A2DP (AVDTP), AVRCP (AVCTP) and **HFP over RFCOMM** (`AT+BRSF=671`, `AT+BAC=1,2`, so mSBC wideband speech is supported; `AT+VGS=15`, `AT+VGM=15`). The badge drops and re-opens this link several times during setup (reason `0x13`) |

The ATT handle numbers are this firmware's. Our app should discover services by UUID
rather than hard-code handles.

### 8.2 Connect sequence (13:45:45, repeated at 13:49:33 and 13:55:48)

All steps below were confirmed in the log.
1. Enable CCCDs, then RCSP GetTargetInfo `FE DC BA C0 03 00 06 55 FF FF FF FF 00 EF`.
2. **RCSP auth, exactly as in §3.2:**
   - phone sends `FE DC BA C0 06 00 02 00 01 EF`, then a 17-byte challenge starting `00`;
   - badge replies 17 bytes starting `01`;
   - phone sends `02 70 61 73 73`;
   - badge sends a 17-byte challenge starting `00`; phone replies 17 bytes starting `01`;
   - badge sends `02 pass`.
   - The whole exchange takes about 340 ms. The challenges are random each time.
3. QX bind `9E A7 0A 60 0D 00 | 00 06 36 6C B8 BB 00 00 | 06 36 6C B8 BB 00 00`.
   The reply `0x61` decodes as follows (field split inferred from `bindResponseParse`):
   - state `00`
   - pact `"2.9"`
   - firmware `"11.1.0.4"`
   - function bytes `57 06 00 88 10 c1 05 81 00 20 80 …`
   - UI `"1.0.0"`
4. RCSP TargetInfo response; the LTV IDs come from `AttrAndFunCode`:

| Attribute | Value |
|---|---|
| protocol version | `0x20` |
| EDR address | `36:83:00:00:10:d3`, profile `0x0E`, status 1 |
| firmware info | `00 01` |
| **sdkType** | **`0x0D` = 13 = `JL707N_WATCH`** (`JLChipFlag`) |
| uboot version | `"10"` |
| VID / PID | `0x0002` / `0x008B` |
| auth key | 16 ASCII characters (value withheld) |
| **project code** | **`"jl_sdk_ac697_publish"`** |
| protocol MTU | send `0x0110` (272), receive `0x021C` (540) |
| BLE info | not BLE-only, BLE address = EDR address |

5. The rest of the setup:
   - RCSP `0xD9` (device config) and `0x07` (system info);
   - QX time `0x02 {EA 07 0B 1E 08 2D 30}` = 2026-11-30 08:45:48 local; RCSP `0x08` sets the time too;
   - language `0x16 {01}`;
   - AI config `0x8E`:
     - sub 0 = `00 01 00 01 01 01 01 01 00 00 00`
     - sub 1 = `01 00 02 80 3E 28 00 04 00 A0 00`, where `3E80` is **16000 Hz** and `0028` is a **40-byte frame**, matching §7;
   - data request `0x29 {BF}`;
   - picture size `0xDA`: the `0xDB` reply is all zeros except a preview size of 368 × 368 (big-endian `0170 0170`).
6. RCSP file browse (`0x0C`/`0x0D`): the root holds folder **`BAG`**, and `BAG` already
   holds a `v_1796045012823…` file. This confirms the `BAG` folder (§4.1).

### 8.3 Values the badge reported

- **`0xC7` sub 1: `01 | 6801 6801 | 7001 7001 | D0010000`.**
  - screen **360 × 360**
  - picture **368 × 368**
  - free memory **464 KB**; 444 KB after the image upload, which is consistent with the 19 KB file
- `0xC7` sub 0x20: `20 01 00 01 00`. configFlag 1 with deviceSeries 0, so there is no
  custom transcode config and the app's defaults apply (12 fps, q 7, JPEG quality 82).
- Battery `0x27`: `00 4B` = 75 %; later `00 49` = 73 %.
- QX `0x21`, `0x22` and `0x24` frames sent by the badge after `0x29` carry the date
  (`1A 0B 1E` = 26-11-30) followed by zeros. These are health/sport sync replies with no
  data (inferred). The phone acks them with `0xFF {22,00}` and `0xFF {24,00}`.
- The app re-sends `0xC6 {01}` and `0xC6 {20 01}` every few seconds while its badge
  screen is open.

### 8.4 Image upload (13:53:01) and video upload (13:56:37)

Both follow §4.1 exactly:

```
QX   tx 9E 63 7A DC 01 00 0C                    set file type BADGE
QX   rx 9E .. .. FF 02 00 DC 00                 ack
RCSP tx FE DC BA C0 21 00 02 61 00 EF           NotifyPrepareEnv  -> rx status 00
RCSP tx FE DC BA C0 27 00 07 62 00 00 00 00 02 01 EF   DevParamExtend -> rx 00 01
RCSP tx FE DC BA C0 1B 00 14 63 | 00 00 4B F2 | 18 2B | "cbc855ac.tmp\0" EF
          StartLargeFileTransfer: size BE32 = 19 442, CRC16, temp name
RCSP rx FE DC BA 00 1B 00 04 00 63 01 EA EF     status 0, max data per packet = 0x01EA = 490
RCSP rx FE DC BA 80 1D 00 08 05 | 00 | 0F 50 | 00 00 01 EA EF
          badge pulls: flag 0, length 0x0F50 = 3920, offset 490
RCSP tx FE DC BA 80 01 01 EF 64 1D 00 | 9D FD | <490 data bytes> EF   ×8
          DATA, xmOp 0x1D, packet index 0..7, CRC16, 490 bytes (= 3920 / 8)
  … repeated with offsets 4410, 8330, … ; the LAST pull is offset 0, length 490,
    i.e. the badge writes the file header (FF D8 FF E0 … / RIFF…AVI) last
RCSP rx FE DC BA C0 20 00 01 0B EF             GetName
RCSP tx FE DC BA 00 20 00 26 00 0B 5C 55 | "f_1796046780.jpg\0" (UTF-16LE) EF
RCSP rx FE DC BA C0 1C 00 02 0C 00 EF          Stop (status 0) -> phone echoes response
```

- Data packets are sent as Write Commands with no ack. Flow control comes from the
  badge's `0x1D` pull requests: 8 packets of 490 B per 3920-byte block.
- The meaning of the 2 bytes after the packet index is inferred: a CRC16, as `TransferTask` computes one.
- Every GetName reply has the same 2-byte prefix `5C 55` before the UTF-16LE name. Its
  meaning is unidentified.
- File names on the badge:
  - image: **`f_1796046780.jpg`**
  - video: **`danmaku_1796046996393.avi`**, so ZRun's "danmaku" (scrolling-text video,
    `sp/b2.java`) path produced it, not `v_<ms>.avi`. The prefix makes no difference to
    the transfer.
- Timing: the image (19 442 B) took **~3 s** from `0xDC` to Stop. The video (99 666 B
  MJPEG AVI with JUNK/odml chunks) took **~9 s**, about **11 KB/s** of payload.

### 8.5 First capture: idle badge sends nothing

- The owner did **not** press the buttons during the first capture (correction: an
  earlier version of this section said they had).
- After the video transfer the badge's BLE link was silent (last packet 13:56:48 UTC).
  The badge closed the classic link at 13:56:12 (reason `0x13`). The idle badge sends no
  periodic traffic.

### 8.6 Second capture: AI chat, recordings, buttons, camera (15:10–15:21 UTC)

**Source:** `apk/bugreport-2026-11-30-b.zip`. Decoded output is in `apk/snoop-2026-11-30-b/`
(`att.tsv`, `classic.txt`). The same snoop log continues, so it also contains the first
capture.

**AI chat screen: phone → badge `0xE3 {cmd, aiType}`.** The source is
`com/zijun/zrun/ui/device/aiChat/AiChatActivity`; aiType is `this.f37460i`, which was
2, 0 or 1 in this log.

| `0xE3` payload | Sent from | Meaning |
|---|---|---|
| `0F t` | screen setup (~line 1480) | chat screen opened |
| `10 t` | `onDestroy` (~line 1510) | chat screen closed |
| **`11 t`** | `J0()` (~line 1385), record button pressed | **start badge mic** |
| **`12 t`** | `B0()` (~line 1302), record button released | **stop badge mic** |
| `01` | `rn/d.java`, `fo/b.java` | listening |
| `02` | `fo/b.java` | recording finished |
| `05` | `rn/d.java` | question text follows |
| `07` | `rn/d.java` | answer text follows |

The wire confirms `11`/`12`. Each `0xE3 {11 t}` is followed within ~0.3 s by the badge
sending `0xE1 {01}` and RCSP `0x04`. Each `0xE3 {12 t}` is followed by `0xE1 {00}` and
RCSP `0x05`. **So the phone can start and stop the badge microphone.** This corrects §6,
which said the phone never starts recording. ZRun does it through this QX command, not
RCSP `startRecord`.

Example exchange (15:11:51), "hold to talk" in the app:
```
tx QX   9E 2A 32 E3 02 00 11 02          start mic (aiType 2)
rx QX   9E .. .. E1 01 00 01             voice stream start
rx RCSP FE DC BA 80 04 00 04 05 02 10 00 EF    StartSpeech sn=05 params 02 10 00
tx QX   E3 {01}                          "listening" to badge UI
tx RCSP FE DC BA 00 04 00 02 00 05 EF    ack
rx RCSP FE DC BA 80 01 00 A2 06 04 <160 bytes> EF   ×17   DATA xmOp 04 = OPUS
tx QX   E3 {12 02}                       stop mic
rx QX   E1 {00}                          voice stream end
rx RCSP FE DC BA 80 05 00 02 17 00 EF    StopSpeech sn=17 reason 00
tx RCSP FE DC BA 00 05 00 03 00 17 00 EF ack
tx QX   E3 {02}                          recording finished
rx QX   E0 {02}
… later: tx E3 {05}, E4 "joke" (question, UTF-8), E5 <answer UTF-8>, E3 {07}
```

**OPUS stream.**
- StartSpeech params are always `02 10 00` (inferred: type 2 = OPUS, 0x10 = 16 kHz, way 0).
- Each DATA packet holds 160 bytes = 4 × 40-byte frames = 80 ms, so the stream is about 2 KB/s in real time.
  The 31 s session at 15:15:09 delivered 385 packets (30.8 s of audio).
- 14 sessions were seen, from 0 to 31 s long. Stop reason was `00` except one `01` at 15:16:27,
  which the phone stopped with `E3 {11 00}` while the badge was already recording.

**Badge-initiated recordings.** The sessions at 15:15:09, 15:16:05 and 15:19:15 start with
`0xE1 {01}` + RCSP `0x04` and no `0xE3 {11}` before them. These are presumably the owner's
button presses on the badge (inferred: the owner pressed buttons during this capture, but
press times were not logged). **A badge button can start a voice turn, and the phone
receives the audio.**

**Badge `0xE0` values seen:**
- `02` after each recording stop;
- `04` before or around some starts (15:12:25, 15:13:28, 15:13:41, 15:14:32, 15:16:27);
- `06 02` at 15:12:57: close chat, aiType 2.

`fo/r.java` (~line 8390) only acts on `0xE0` values 1, 5 and 6, so **02 and 04 are ignored by
ZRun**. Their meaning is inferred from timing: 04 = talk button pressed, 02 = recording done.

**Record mode (`0x8C`)** (the AI recording / voice-memo feature):
- phone → badge `8C {01 01}` enter, `8C {01 00}` leave, `8C {06 00}`;
- badge → phone `8C {05 01}` started and `8C {05 00}` stopped, each paired with RCSP speech
  start/stop (15:17:18–15:17:52, three sessions of 2–4 s).

**Camera mode: a fast live-image path.**
- 15:18:42: phone sends `0x81 {00}` (open camera). The badge then sends `0x81 {04}`
  (wants a preview) repeatedly.
- For each request the phone pushes a JPEG named **`photopreview.jpeg`** with QX
  `0xDC {08}` (`ro/a0.IMAGE_CAPTURE = 8`), then the normal RCSP `0x21`/`0x27`/`0x1B`/`0x1D`/
  `0x20`/`0x1C` transfer. The source is `CameraActivity` (~line 905, `cache/photo/photopreview.jpeg`).
- Each push overwrites the same file name. 32 pushes were made in 25 s:
  - ~2 KB frames took **0.17–0.29 s** each, about **2–3 fps**, including the 0.3 s gap between pushes;
  - 17–21 KB frames took 0.75–1.6 s, about 24 KB/s.
- Ended by phone `0x81 {02}` (close camera) at 15:19:08.
- **Confirmed by the owner, 2026-11-30: the badge showed the phone camera picture live
  while this ran.**

**AVRCP/HFP:** no button events appear on the classic link in this capture either.

## 9. Open questions and their impact on design.md

1. **Clip switching by command:** nothing in ZRun selects which uploaded badge file is shown.
   Options: (a) the firmware may show the latest upload, so "switch" = re-upload, which is slow;
   (b) the QX watch-face path (`0x19` select, `0x4C`) may work on the E87 if the firmware has
   dial slots; (c) the badge's built-in chat UI (`0xE3`–`0xE5` status codes "listening",
   "thinking", answer text) may already give a state display without video. To be tested.
2. **RCSP auth crypto** (`libjl_auth.so`) is needed for any RCSP file upload or mic audio. It is
   not analysed. JieLi's public SDK demos ship the same library, so the open SDK may be usable
   (inferred).
3. Buttons: partly answered in §8.6. In AI chat a badge button starts a recording, and the
   phone gets `0xE1 {01}` + RCSP speech start + OPUS. `0xE0 {04}` probably marks the press.
   Still open: an exact button-to-event map. A short capture pressing each button once,
   with times noted, would settle it.
6. **Camera preview path for the avatar (§8.6).** In camera mode the phone can push
   `photopreview.jpeg` (`0xDC {08}`) at about 2–3 fps for ~2 KB JPEGs, with no storage
   used, because the file is overwritten each time. **The owner confirmed the badge shows
   them live**, so this is the live-avatar path: open camera mode (`0x81 {00}`), then
   push small JPEG frames for idle/listening/thinking/talking. Still to test:
   - whether frames can be pushed without waiting for the badge's `0x81 {04}` request;
   - whether the badge's own camera UI covers part of the frame;
   - what the badge buttons do in camera mode: `0x81` 1/3 = shutter per §6, which could be
     a usable "talk" trigger;
   - whether camera mode and AI-chat mic recording (`0xE3 {11}`) can run at the same time.
4. ~~Real picW/picH and free memory~~. Answered in §8.3: screen 360×360, picture 368×368,
   464 KB free. 464 KB holds roughly 4–5 five-second clips at ZRun's settings
   (about 100 KB each), which limits the "pre-uploaded clip set".
5. Throughput is about 11 KB/s (§8.4). Re-uploading a 100 KB clip per avatar state takes
   about 9 s, too slow for state changes. This strengthens option (c) in item 1.

## 10. Public JieLi SDK compatibility (static check, 2026-11-30)

**Source:** github.com/Jieli-Tech/Android-JL_Health (**Apache-2.0**, updated 2026-11-25),
folder `code/tool/WatchTestTool_V0.9.0_SDK_V1.14.0/app/libs/`. Downloaded to
`apk/jieli-sdk/` (git-ignored). The same repo also holds the sample app
`HealthAide_V1.1.0_SDK_V1.14.0`.

| Library | Public SDK `.aar` | Same as ZRun's? |
|---|---|---|
| `libjl_auth.so` (RCSP device auth) | `jl_rcsp_V0.8.0_705` | **byte-identical** (SHA-256 `0b9ccabb9fad…`) |
| `libjl_crc.so` | `jl_rcsp_V0.8.0_705` | identical |
| `libjl_enc.so` | `jldecryption_v0.4` | identical |
| `libjl_fatfs.so`, `libjl_pack_format.so` | `JL_Watch_V1.14.0_11307` | identical |
| `libjl_opus.so`, `libjl_speex.so` | `jl_audio_decode_V2.1.0_20012` | identical |
| `libjl_ota_auth.so` | `jl_bt_ota` (not downloaded; OTA is out of scope) | — |

Java classes ZRun uses are all present in the public `.aar` files:
- `jl_rcsp`: `RcspAuth`, `RcspOpImpl`, `ParseHelper`, `Command`;
- `JL_Watch`: `RecordOpImpl`, `TransferTask`, `WatchOpImpl`;
- `jl_bluetooth_connect`: `BluetoothConstant`.

The `RcspAuth` class in the public SDK contains the same reset frame
`FEDCBAC00600020001EF` and the same native methods (`getRandomAuthData`,
`getEncryptedAuthData`, `setLinkKey`).

**Conclusion (static):** the public SDK implements the same RCSP auth, file transfer and
voice recording the badge accepted from ZRun in §8. Using it means our app does not
copy anything from ZRun (design anti-goal), and the licence allows it.

**Not covered by the public SDK:** the vendor QX protocol (`C2E6FD00`: bind, badge info,
`0xDC` file type, `0x81` camera mode, `0xE3` mic start/stop, `0xE0`/`0xE1` events). This is
a small framed protocol with an 8-bit sum (§3.1), which we write ourselves from this document.

**Not yet tested live:** whether the badge needs the QX bind (`0x60`) before RCSP. Both
orders were seen in the capture: RCSP auth before bind at 13:45, after it at 15:10.

## 11. Badge microphone level (from the second capture, 2026-11-30)

**Problem:** the owner reported that none of ZRun's voice commands were picked up.

**Measurement.** The 13 OPUS sessions in §8.6 were extracted from the capture, wrapped in Ogg and decoded with
ffmpeg. They are in `apk/snoop-2026-11-30-b/audio/` (git-ignored): `rec_*.wav`, `all_original.wav`,
and `boosted/` (see below).
- The audio is valid Opus: TOC `0x4B` = SILK wideband, 20 ms, mono, 16 kHz, in 40-byte packets.
- **The level is very low.** Mean −54 to −77 dBFS, peaks −27 to −53 dBFS. Normal speech for ASR is
  about −20 to −30 dBFS mean, so this is **25–40 dB too quiet**.
- The only session ZRun recognised ("joke", 15:13:59) was the loudest: −43 mean, −27 peak.
- The noise floor is very low (about −85 dBFS per 20 ms window). Speech is 22–44 dB above it in
  11 of 13 sessions, so the signal is clean, only quiet.
- ZRun sends the audio to its cloud ASR without any gain, which explains the failures (inferred).

**No device-side gain control exists.**
- Neither protocol has a mic-gain or sensitivity command: grep of `com/qix/library`,
  `jl_rcsp/constant`, the app code, `fo/` and `rn/` finds only `SYS_INFO_ATTR_SOUND_CARD_EQ_GAIN`
  (sound-card EQ, not mic).
- The HFP link already reports `AT+VGM=15` (maximum), and that applies to the HFP/SCO path, not to the RCSP OPUS stream.

**Fix: gain on the phone, before ASR.** Test results, from the project's own Vosk model
`app/src/main/assets/model-en-us`:
- per-clip gain to bring the 95th-percentile frame RMS to −20 dBFS (capped at +45 dB), plus a
  90 Hz high-pass and a limiter;
- recognition went from mostly empty to "testing", "tell me a drink" (joke), "testing one two three",
  "hello hello hello testing one two";
- 2 of 13 clips stayed unusable (speech only 9–18 dB above the floor; probably spoken far from the badge).

**For our app:**
- decode OPUS, then high-pass and AGC (+25 to +45 dB, limiter), then ASR;
- tell the owner to speak close to the badge;
- worth testing: recording through the badge's HFP/SCO mic (`AudioManager.setCommunicationDevice`,
  standard Android, no RCSP needed), which may use a different gain chain.

### 10.1 Live test with the public SDK (2026-11-30, 10:47 local)

JieLi's **WatchTestTool** (built from the public repo, `FILTER_DEVICE=false` and `TEST_OTA_FUNC=false`
in `util/WatchTestConstant.java`) connected to the badge over BLE `AE00`/`AE01`/`AE02`. Results,
from the logcat of `com.jieli.watchtesttool`:
- **`RcspAuth … auth ok`**: the public `libjl_auth.so` login succeeded, twice (10:47:01 and 10:47:13).
- `GetTargetInfo` (`0x03`), `GetDevConfigure` (`0xD9`) and `SetSysInfo` time (`0x08`) were all answered.
- TargetInfo: protocol 2.0, sdkType 13, **VID 1494 (0x05D6) / PID 139 (0x008B)**, uboot 3.1.3.0,
  firmware version 0.0.0.1, MTU send 272 / receive 540, `supportPackageCrc16=true`,
  `isSupportSmallFileTransfer=true`, `getFileByNameWithDev=true`, `supportExternalFlashTransfer=false`.
- `0xD9` WatchConfiguration reports OTA, resource update, dial op/switch/browse, screen and
  vibration settings, DND, contacts and BT-disconnect settings as supported; file browse and
  music transfer as not supported.
- Then **the tool disconnected by itself**: `WatchManager.onRcspInit` logs "设备不支持手表操作"
  and calls `disconnectDevice` when `!isMandatoryUpgrade() && !isSupportExternalFlashTransfer()`
  (`tool/watch/WatchManager.java` ~line 412). That is the test app's policy for JieLi dial
  watches with external flash, not a refusal by the badge.
- **No QX bind (`0x60`) was sent**, so RCSP auth and RCSP commands do not depend on the
  vendor bind.
- The badge's BLE advertising name was **"E01"** in this scan. Its manufacturer data is
  `FF B3 6D 36 83 00 00 10 D3 57 06`: type `0xB3` badge, shape `0x6D` round, MAC, project
  `0x0657`. It also advertises service `0xFD00` and appearance `0x00C0`.

**Conclusion:** the public JieLi SDK can log in to and command the badge. Our app should use
`jl_rcsp` + `jl_bluetooth_connect` + `JL_Watch` (`TransferTask`, `RecordOpImpl`) directly. It must
not use WatchTestTool's external-flash watch path, and must add our own QX client for the vendor commands.

## 12. Proof of concept on the real badge (2026-11-30, commit 7f7f3d7)

Code: `app/src/main/java/dev/badgeassistant/badge/`. `qx/` holds the QX codec and GATT client,
`jl/JlLink.kt` wraps the JieLi public SDK, `audio/MicGain.kt` boosts the mic and
`BadgeProbe.kt` orchestrates. It is driven by debug broadcasts `dev.badgeassistant.BADGE_*`
(see `DebugHooksReceiver`). Tests: `QxTest` (real captured frames) and `MicGainTest`.

| Step | Result |
|---|---|
| Find and connect QX GATT (`C2E6FD00`) | OK in ~1.5 s, MTU 517, link interval 15 ms, latency 0 |
| QX bind `0x60` (own random 6-byte id) | short reply `61 {02}`, then full reply `61 {00 …}` (fw "2.9"/"11.1.0.4") |
| Badge info `0xC6 {01}` | 360×360 screen, 368×368 picture, 344 KB free |
| JieLi BLE + auth + RCSP init (public SDK) | **OK**, ready ~0.7–1.1 s after QX |
| Camera mode `0x81 {00}` + `0x87 {01}` | OK |
| Frame push `0xDC {08}` + `TransferTask("photopreview.jpeg")` | **12/12 OK**. Ack ~50 ms; transfer 550–700 ms for 3–4.5 KB, 1.7 s for 19 KB. **About 1.3–1.5 fps**, with no need to wait for the badge's `0x81 {04}` request |
| Owner check of displayed frames | **Frames show.** The badge's camera UI draws a **shutter-button circle over the bottom centre** (about the bottom 10–15%). Calibration bands 1–9 of 10 were readable in the centre column, band 10 mostly covered. Avatar art must keep faces and text in the top ~85% and the bottom centre clear |
| Mic start `0xE3 {11, 2}` (after `{0F, 2}`) | **OK**: `0xE1 {01}` + RCSP speech start after 264 ms |
| Mic stop `0xE3 {12, 2}` | OK: `0xE1 {00}` + RCSP speech stop |
| OPUS decode on phone (`OpusManager`, no head, 16 kHz, mono, packet 40) | **OK**: 7.92 s recording, 126 720 samples |
| Levels | raw mean −68.1 / peak −47.7 dBFS; after `MicGain` (+40.9 dB) mean −27.2 / peak −6.8 dBFS |
| Vosk (`model-en-us`) on the recording | raw: "one two three testing testing one two three"; **boosted: "testing one two three testing testing one two three"** |

**Known issues and next steps**
- QX connect can fail right after the previous connection was dropped (e.g. app reinstall);
  a retry 5 s later worked. The real `BadgeLink` needs automatic reconnect with backoff.
- Frame rate is limited by RCSP transfer round trips, not bytes: 3 KB and 4.5 KB frames take similar
  times. Ideas: smaller JPEGs (~2 KB like ZRun), pre-rendered frames, and checking whether
  `TransferTask` can skip `0x27` DevParamExtend when CRC16 is not needed.
- ZRun must be closed while our app is connected; the badge accepts one app at a time.

## 13. Badge speaker over classic Bluetooth (2026-11-30, investigation in progress)

Sources: `apk/snoop-2026-11-30-b` (ZRun, morning) and `apk/snoop-2026-11-30-c` (our app, after
re-pairing), decoded with a classic-link decoder (HCI security events, L2CAP results, AVDTP).
Times below are UTC as in the snoop logs (phone local = UTC−5).

- **Pairing.** Android removed the badge's bond at 10:44 local (`removeBond` from the Bluetooth
  service). Re-paired by our app with `createBond()` by address (the badge is not discoverable for
  classic). The resulting bond is LE Secure Connections with cross-transport key derivation:
  BR/EDR and LE keys both present. ZRun also bonds over LE (`createBond(TRANSPORT_LE)` by reflection).
- **Badge-initiated classic connect.** After a badge restart the badge pages the phone (`AcceptConnReq`). The link key is
  accepted and encryption is on, so security is not the problem. HFP service-level connection completes and Android
  makes the badge the active call-audio (SCO) device. **The badge drops the whole ACL after
  ~5–20 s (reason 0x13)**, with or without ZRun.
- **A2DP never stays up, even under ZRun.** The badge itself starts AVDTP: DISCOVER, GET_CAPS,
  SET_CONFIG on the phone's SBC source SEP, then OPEN, and the media channel opens. Android
  meanwhile runs its own DISCOVER/GET_CAPS on the same signalling channel (between SET_CONFIG and
  OPEN). 30–240 ms after the media channel opens, the badge disconnects both AVDTP channels.
  Android's own history shows A2DP CONNECTED→DISCONNECTING within 20–40 ms on every attempt
  (08:55:52, 08:56:10, 13:42:56 local). Later phone-initiated AVDTP gets L2CAP "no resources".
- The only collision-free A2DP setup seen (phone-initiated, 13:45:42 UTC) opened the media channel and stayed until the
  badge dropped the ACL ~5 s later.
- **From our app:** `BluetoothProfile.connect` by reflection is allowed for A2DP and denied for HFP
  (needs MODIFY_PHONE_STATE). The phone cannot page the badge outside its own reconnect window
  (HCI page timeout, status 0x04), so phone-initiated A2DP only works while the badge is connectable.
- ZRun's "reconnect classic profiles" is the same reflection call, made 3.5 s after the
  BLE connection (`fo/r.java` `AppBleManager$scheduleClassicProfileReconnect$1`).

Open questions: why the badge drops A2DP right after OPEN (firmware policy vs. the interleaved
DISCOVER); what makes it drop the ACL after ~5–20 s; whether streaming audio, or an SCO audio
connection, keeps the link up.

### 13.1 First sound from the badge speaker (2026-11-30, ~15:20 local)

`SpeakerTest` (debug, `BADGE_SPEAKERTEST`) routed TTS to the badge with
`AudioManager.setCommunicationDevice(<badge SCO device>)`, `MODE_IN_COMMUNICATION` and
`USAGE_VOICE_COMMUNICATION`. **The owner heard "Hands free test, number …" from the badge speaker**,
but only after pressing the badge's on-screen button (it registered as a camera shutter / tap).
The hands-free link had been up since a badge restart about 80 minutes earlier. It went down
around sentence 6 (about 25 s into the test). The A2DP connect from the phone timed out again.

Not yet known (the log ring buffer overflowed; now enlarged with `adb logcat -G 16M`): whether
the press is needed every time (wake the badge? accept the "call"?), how long SCO stays up while
speaking, and whether the badge drops HFP when SCO audio stops.

### 13.2 Badge speaker works: A2DP while the badge's chat screen is open (2026-11-30, ~15:40 local)

**Recipe (verified; the owner heard six sentences clearly from the badge):**
1. QX `0xE3 {0x0F, aiType}` opens the badge's AI chat screen (leaves camera mode).
2. Within ~1–2.5 s **the badge itself** connects classic: ACL, then HFP, then **A2DP**, which reaches
   CONNECTED and stays up. No phone-side connect call is needed.
3. Keep the chat screen busy as ZRun does, or the badge closes it after ~8 s (`0xE0 {06 02}`)
   and drops all classic profiles: `0xE3 {05}` + `0xE4 <question UTF-8>`, then for each spoken
   sentence `0xE3 {07}` + `0xE5 <answer UTF-8>`.
4. Play speech as normal media (`USAGE_MEDIA`). Android routes it to the badge (output device type 8,
   A2DP "E01"); A2DP playing state = PLAYING.
5. `0xE3 {0x10, aiType}` closes the chat screen. Within ~1 s the badge drops A2DP, HFP and the ACL.

Results: A2DP up 2.2 s after opening the screen and **stable for 30 s of speech**.

Observations:
- Hands-free/SCO is not the useful path: SCO audio opens and closes within 0.6 s.
- Earlier A2DP failures (§13) happened when no chat screen was open: the badge's firmware ties
  A2DP to its AI chat mode.
- **Closing the chat screen, or the badge timing it out, also dropped our BLE link**
  ("connection lost") in every run. The app reconnects in ~3 s, but the avatar is gone meanwhile.
  To investigate: leave the chat screen open between turns, or find which step causes the BLE drop.

Design consequence: while the assistant **listens and talks**, the badge shows its own chat screen
(listening animation, question and answer text) and plays the voice. Our avatar frames (camera mode)
are for idle and thinking only, unless camera mode and A2DP can coexist (not yet tested).

## 14. Speech recognition for badge-mic audio (2026-11-30)

The same 14 boosted badge recordings from §8.6, compared on the PC and then on the phone:

| Recognizer | Speed | Examples ("tell me a joke", "testing") |
|---|---|---|
| Vosk small (`model-en-us`, previous) | ~0.5 s | "tell me a drink", "i'll be a joke", "testing" |
| Vosk large `en-us-0.22-lgraph` (128 MB) | 4–20 s on PC | "toby a drink", "interesting", "justin one two three": **no better, rejected** |
| Whisper tiny.en | ~0.7 s on PC | about as good as Vosk small |
| **Whisper base.en** (q5_1, 60 MB) | **~1.2–1.6 s on the Pixel** | "Tell me a joke." ×2, "Testing.", "Testing 123" |
| Whisper small.en | too heavy for the phone | slightly better again |

- Whisper does as well on raw audio peak-normalised as on boosted audio. On the phone, raw
  un-normalised audio was worse ("Test game."), so Whisper gets the `MicGain`-boosted audio.
- **Whisper invents text for near-silence:** "Thank you.", "Thanks for watching!" (the latter with
  no-speech probability 0.00). Guards in `WhisperText`: skip audio with < 200 ms of speech-level
  frames (real utterances had ≥ 280 ms, the invented one 60–80 ms); drop known invented phrases;
  drop results with no-speech probability > 0.6.
- Build: whisper.cpp v1.9.6 fetched by CMake (`app/src/main/cpp`), NDK 30.0.16248370, arm64 only,
  always `-O3`. Model `assets/whisper/ggml-base.en-q5_1.bin` from `tools/fetch-whisper-model.ps1`.
  Vosk small stays for the wake words and as the fallback.

### 13.3 Avatar while the badge talks: camera mode kills the speaker (test #1, 2026-11-30)

`BADGE_AVATARTALK`: chat screen opened, A2DP up after 3.0 s; then camera mode (`0x81 {00}`) without
closing the chat screen. **The badge closed its chat screen itself (`0xE0 {06}`), A2DP dropped
0.3 s later, then the ACL and, briefly, our BLE link.** After reconnecting, avatar frames displayed
fine (17 of 18), but all speech went to the phone speaker. The badge's speaker is available
**only while its own chat screen is showing**; camera-preview frames and badge audio cannot be combined.

Remaining idea, not yet tested: the badge's "AI dial" mode (QX `0xE8` badge→phone; `0xE9` style,
`0xEA` info, `0xEB` text, `0xEC`/`0xED` make; images sent as file type 5 `AI_IMAGE_PREVIEW`) shows a
pushed picture. Whether that mode keeps A2DP is unknown, and it can only be entered from the badge menu.

### 13.4 Pictures on the chat screen: any transfer drops the speaker (2026-11-30)

`BADGE_CHATIMAGE` with the chat screen open and A2DP up:
- **A:** QX `0xED {03}`, then `0xDC {05}` (AI image preview, acked), then RCSP transfer of `ai_<time>.png`.
  Within ~0.3 s of the transfer starting the badge closed its chat screen (`0xE0 {06}`), A2DP and
  the ACL dropped, and the transfer failed; our BLE link reset.
- **B** (after reconnect): `0xDC {02}` + `preview.jpg` transferred OK, but with no chat screen and no A2DP.

Conclusion: with this firmware, the badge speaker is only available while its chat screen shows and
no file transfer is running. The avatar (any pushed picture) and badge audio are mutually exclusive.
Changing that needs a firmware change by the maker (Shenzhen Zijun Technology).

## 15. Avatar art and animation (2026-11-30)

Frames are pre-rendered by `tools/avatar/render_avatar.py` from the owner's existing character art
(LiLi = v5 anime ninja via `tools/whoami/ninja_fg.png` + blurred `ninja_bg.jpg`; Leeroy = v4 hooded
netrunner `real_base.jpg`). Output: `app/src/main/assets/avatar/<persona>/<state>_<n>.jpg` + `avatar.json`.
States: idle (rest + blink), listening (cyan ring, 2 frames), thinking (magenta arcs, 3), talking
(LED bars on the mask, 4). `RealBadgeLink` cycles the current state's frames back to back.

Measured on the badge (each frame = `0xDC {08}` + RCSP transfer of `photopreview.jpeg`):

| Frame size | Time per frame |
|---|---|
| 12–13 KB (JPEG q40) | 1.2–1.6 s |
| 7–8 KB (q25 + dark vignette) | 0.85–1.05 s |
| 3–5 KB (placeholder faces) | 0.55–0.8 s |

Roughly 0.5 s per frame is fixed transfer overhead (prepare, start, pull, name, stop), so animation
tops out at about 1–1.5 frames per second.

## 16. Side buttons (2026-11-30)

- **Idle / camera-preview screen:** the owner pressed both side buttons (short, long, double).
  Nothing reached the phone: no QX, RCSP, AVRCP or HFP event. The firmware handles them locally.
- **Badge chat screen (badge voice conversation):** each press made the badge **leave its chat
  screen**, sending `0xE0 {06 00}` ("chat closed"). One press, probably a long one, also sent `0xE0 {05 00}` first.
  The badge then drops A2DP and its links as with any chat close (§13.2).
- The badge's on-screen shutter button (drawn by the firmware over camera-preview frames; its size
  cannot be changed from the app) sends `0x81 {01}`.

App mapping: a `0xE0 {06}` the app did not cause (the chat screen was open on our side) ends the
conversation. The badge also echoes `0xE0 {06}` after the app's own close, which is ignored.

## 17. The badge's own video (wallpaper) (2026-11-30)

- **What it is:** the badge plays the media in its `BAG` folder ("SD Card 1") whenever nothing
  else is on screen: after a side press, after its chat screen closes, while "syncing".
- **Listing and deleting:** done with JieLi's public `FileBrowseManager`:
  - `loadMore` lists the root; `appenBrowse(BAG)` enters the folder;
  - `deleteFile(sdcard, files, false, cb)` deletes;
  - a second read inside `BAG` returns nothing, so always read again from the root.
- **Uploading:** QX file type `0xDC {0C}` (BADGE), then an RCSP large-file transfer; an MJPEG AVI
  at 368×368 plays in a loop. The app keeps one clip on the badge at a time (`BadgeVideos`).
- **Transfer speed:** about 10 KB/s. A 372 KB clip takes about 50 s. The app's earlier fixed
  30 s timeout cancelled anything over about 300 KB; the timeout now grows with file size.
- **Free space:** the badge reported 992 KB with its `BAG` folder empty.
- **A side press over the avatar (camera preview)** sends `0x81 {02}` ("left camera mode"),
  more than 1.5 s after we opened camera mode, and the badge switches to its video. The link
  stays up. The badge also sends `0x81 {02}` right after the app opens camera mode, and when
  the app's chat screen replaces it; neither of those is a press.
- **While the video plays:** neither a side press nor a screen tap sends anything over QX or
  RCSP; a second side press blanks the screen. Opening camera mode (pushing a frame) wakes the
  badge from that blank screen.
- **App behaviour:**
  - a side press over the avatar, or one that ends a conversation, *parks* the app, which then
    sends nothing so the video stays on;
  - "Show avatar on badge" in the app, or a wake word, unparks it;
  - any event the badge starts by itself while parked would unpark it too, but none has been
    seen.

## 18. Long badge mic sessions (2026-12-01)

- A badge mic session started with QX `0xE3 {0x11, aiType}` and left running (no silence stop) delivers
  continuous OPUS audio, but the badge ends it by itself after about **30 s** (it sends the RCSP
  speech-stop). 20 s and 30 s sessions arrived complete (19.8 s, 30.8 s of audio).
- Restarting takes about 2 s (the stream starts that long after the request), so continuous listening
  on the badge mic has a short gap every 30 s. The phone mic has no such gap.
- At low battery (seen at 15%) the badge acknowledges `0xE3 {0x11}` but never starts the mic.

## 19. Touch and swipe on the badge screen (2026-12-01)

Guided test, the owner wearing the badge; every gesture marked in the app log. On each screen:
swipe left, right, up and down, tap, long-press and double-tap the middle (above the white circle).

| Screen | Swipes | Tap | Long press | Double tap |
|---|---|---|---|---|
| Our avatar (camera preview) | nothing | nothing | nothing | nothing |
| Badge's own video | nothing | nothing | nothing | nothing |
| Blank (second side press) | nothing | nothing | nothing | nothing |
| Badge chat screen | **left: closes the chat screen** (`0xE0 {06 00}`); right, up, down: nothing | nothing | nothing | nothing |

- No QX or RCSP data reaches the phone for any gesture on these screens. The firmware handles touch itself.
- The only touch input is the **white circle** the badge draws over the avatar (`0x81 {01}`, starts a turn).
- Side button: on the avatar it sends `0x81 {02}` (left camera mode); on the video it sends nothing and blanks the screen.
- On the chat screen a left swipe acts as "back": the badge closes the screen, sends `0xE0 {06 00}` (the same as a side
  press there) and drops its classic and BLE links, as for any chat close (13.2). The app treats it like the side button:
  it ends a conversation or meeting.
- Found during the test: the reply to the app's own battery request (`0x21` sync wrapper around `0x27`) was
  taken for a badge press and unparked the badge. Fixed: replies to our requests are ignored (`QxParse.isReplyToUs`).

### 19.1 The badge's swipe-down menu

A **slow** swipe down from the top edge opens the badge's own two-level menu. First level: leaf, light,
sound, trash, brightness, Apps and one more. Only one entry talks to the phone:

| Pick | Sent to the phone | The app now |
|---|---|---|
| Apps -> ChatGPT | `0xE0 {05 00}` (open AI chat), then the badge's own `0xE0 {06 00}` ~0.1 s later | starts a conversation with the current persona (`QxParse.isMenuChat`) |
| Trash | nothing | wipes the badge's media folder (the badge video); after each connect the app puts the chosen video back (`BadgeVideos.restoreIfMissing`) |
| Light, sound, brightness, leaf | nothing | badge-only settings |

