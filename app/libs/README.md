# Third-party libraries in this folder

The five `.aar` files are JieLi Technology's public Android SDK binaries, unmodified, taken on
2026-11-30 from https://github.com/Jieli-Tech/Android-JL_Health
(`code/tool/WatchTestTool_V0.9.0_SDK_V1.14.0/app/libs/`). That repository is licensed under
Apache-2.0; a copy of its LICENSE is `LICENSE-JieLi-Apache-2.0.txt`.

| File | Used for |
|---|---|
| `jl_bluetooth_connect_V2.0.0_10703-release.aar` | BLE connection to the badge's RCSP service (AE00/AE01/AE02) |
| `jl_rcsp_V0.8.0_705-release.aar` | RCSP protocol, device auth (`libjl_auth.so`), file browse |
| `JL_Watch_V1.14.0_11307-release.aar` | `WatchOpImpl`, `TransferTask` (file push), `RecordOpImpl` (badge mic) |
| `jl_audio_decode_V2.1.0_20012-release.aar` | OPUS decoding of badge mic audio |
| `jldecryption_v0.4-release.aar` | runtime dependency of the above |

Nothing here comes from the ZRun app. See `docs/zrun-protocol.md` §10.
