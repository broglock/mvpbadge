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
its own `sdkType` at runtime in the RCSP TargetInfo response.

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
| Battery | `0x29 {mask}` (`command_a2d_requestData`; init uses 191, `t4()` uses 2) | `0x27 {status, percent}` (`batteryReturnParse` → `fo/r.java` `V0`) |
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
  `sp/x4.java`. The design.md listing says 1.7"; the real values must be read from `0xC7`.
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
`(reason, playTTS, syncIat, syncNlp)`. **The phone never calls `startRecord` and the app
has no `AudioRecord`.** Recording starts when the user triggers it on the badge.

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

## 8. HCI snoop capture (step 4): pending

Not done yet. `adb shell setprop persist.bluetooth.btsnooplogmode` is refused without
root, so the owner must enable it in Developer options (Enable Bluetooth HCI snoop log →
Enabled), toggle Bluetooth, then in ZRun connect, upload one image and one short video,
change volume, press both buttons, and tap the screen. Then run
`adb bugreport apk/bugreport-<date>.zip` and extract `FS/data/misc/bluetooth/logs/btsnoop_hci.log`.
What to look for:
- `9E`-prefixed writes to FD02 (`0xC6`, `0xDC 0C`) and the `0xC7` reply, which gives the real picW/picH/memory;
- RCSP `FE DC BA … 1B/1D/20/1C … EF` on AE01/AE02;
- whatever FD01 frames the button presses produce;
- whether the volume change shows up as AVRCP only.

## 9. Open questions and their impact on design.md

1. **Clip switching by command:** nothing in ZRun selects which uploaded badge file is shown.
   Options: (a) the firmware may show the latest upload, so "switch" = re-upload, which is slow;
   (b) the QX watch-face path (`0x19` select, `0x4C`) may work on the E87 if the firmware has
   dial slots; (c) the badge's built-in chat UI (`0xE3`–`0xE5` status codes "listening",
   "thinking", answer text) may already give a state display without video. To be tested.
2. **RCSP auth crypto** (`libjl_auth.so`) is needed for any RCSP file upload or mic audio. It is
   not analysed. JieLi's public SDK demos ship the same library, so the open SDK may be usable
   (inferred).
3. Which button sends which event (snoop log).
4. Real picW/picH and free memory (`0xC7`).
