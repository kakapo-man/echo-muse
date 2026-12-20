# echo-muse（kakapo-man fork）開発メモ

Echo Show 5（第2世代 / C76N8S / LineageOS 18.1）で Meta の Muse を動かす Android アプリ。
元記事: https://zenn.dev/nuits_jp/articles/2026-12-19-echo-show-5-muse
README は Windows 前提（`gradlew.bat`, `pwsh`）だが、ここでは **WSL（Ubuntu 26.04）だけで開発する**。

## リポジトリ
- 場所: `~/ghq/github.com/kakapo-man/echo-muse`
- `origin` = kakapo-man/echo-muse（fork）、`upstream` = nuitsjp/echo-muse
- このフォルダでは `~/.gitconfig.kakapo-man`（user = kakapo-man）が自動で効く。gh のアクティブアカウントも kakapo-man。
- `downloads/muse-gadget-sdk` に facebookincubator/muse-gadget-sdk を `--depth 1` で取得済み（gitignore 対象）。

## 開発環境（すべて sudo なしでホーム以下に導入済み）
- JDK 17（Temurin）: `~/.local/opt/jdk-17`
- Android SDK: `~/Android/Sdk`（cmdline-tools/latest, platform-tools, platforms;android-35, build-tools;35.0.0）。SDK ライセンスは同意済み。
- 環境変数は `~/.bashrc` 末尾に記載（JAVA_HOME / ANDROID_SDK_ROOT / ANDROID_HOME / PATH）。非対話シェルでは読まれないので、スクリプトからは `bash -ic` か明示的に export すること。
- NDK は未導入（同梱の armeabi-v7a 向け `.so` を使うので不要。`build_wakeword.py` / `build_opus.py` で再ビルドする時だけ必要）。
- mise / uv あり（`mise run verify-interop` など）。ghq コマンドは未導入（配置だけ ghq 形式）。
- WSL の sudo はパスワードが必要。Claude からは実行できないので、sudo が要る作業はコマンドをユーザーに渡す。

## ビルド・テスト
```bash
./gradlew testDebugUnitTest assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```
2026-12-20 時点で BUILD SUCCESSFUL（初回 約2分、Gradle 9.9.4 / AGP 9.5.3）。

## 実機接続（usbipd-win で USB を WSL に渡す構成）
adb は WSL 側だけで使う（Windows 側には adb を入れない。入れると Echo を取り合う）。

Windows（bind は管理者 PowerShell で初回のみ）:
```powershell
usbipd list
usbipd bind --busid <BUSID>
usbipd attach --wsl --busid <BUSID> --auto-attach   # このウィンドウは開いたまま
```
Echo の BUSID は `1-12`（`1949:01e1`、Windows では「MTP USB デバイス」と表示）。bind 済み。

**adb は `ADB_EMU=0` を付けて使う。** WSL の mirrored ネットワークでは、adb サーバーのエミュレーター探索（127.0.0.1:5555 への接続）が Windows 側で応答なしのまま止まり、`adb devices` が永久に返らない。`pkill adb` してから `ADB_EMU=0 adb devices` で回避できる。

`adb root` / `adb reboot` で USB が再列挙されるので `--auto-attach` 必須。reboot 後は `adb wait-for-device` を挟む。

WSL の udev ルール（2026-12-20 追加済み）:
```bash
printf 'SUBSYSTEM=="usb", ATTR{idVendor}=="1949", MODE="0660", GROUP="plugdev"\nSUBSYSTEM=="usb", ATTR{idVendor}=="18d1", MODE="0660", GROUP="plugdev"\n' | sudo tee /etc/udev/rules.d/51-android.rules && sudo udevadm control --reload-rules
```
（ユーザーは plugdev グループ所属済み）

## 記事の手順と進み具合
前提: Bluetooth パッチ適用済み LineageOS 18.1 が Echo に入っていて `adb root` / `adb remount` が通ること。

**2026-12-20 時点: 手元の Echo は型番 C76N8S（第2世代 cronos、ユーザー確認済み）、Fire OS 6.5.6.3（NS6563/5290）のまま（未改造）。この前提を満たしていない。**
USB では MTP の口しか出ず、adb は使えない。LineageOS 化は `amonet` でブートローダーを解除する方式で、手順は別記事
https://zenn.dev/nuits_jp/articles/2026-12-18-echo-show-5-lineageos-giteki で触れられている（ただし手順は載っていない。下の調査メモ参照）。
純正 OS が OTA 更新されると解除に使う穴が塞がれ、ダウングレードもできないため、解除前は Echo を Wi-Fi につながない。

LineageOS 化の調査メモ（2026-12-20）:
- 上の別記事は技適の検討記事で、手順は載っていない。
- ロック解除: R0rt1z2/amonet（ブランチ mt8163-cronos）。GitHub にあるのは一部のソースだけで、実行用一式（fastbrick, bootrom-step.sh, main.py, bin/）は XDA のスレッドでのみ配布。XDA は自動取得すると 403 になるので、ユーザーにブラウザで落としてもらう。
  https://xdaforums.com/t/rom-unofficial-11-cronos-lineageos-18-1-for-the-amazon-echo-show-5-2021.4772598/
- amonet は 2.0.1 以上を使う（2.0.0 は不具合あり、1.x は廃止）。
- fastbrick は preloader をわざと壊して MediaTek の bootrom モードに落とし、USB 経由で攻略コードを送る。USB のタイミングに敏感なので、WSL + usbipd で動くかは未確認。
- ROM: lineage-18.1-cronos-v0.6（2026-11-01）を `downloads/lineageos/lineage-18.1-20261101-UNOFFICIAL-cronos.zip` に取得済み。sha256 は公式の値 45f5464c…a22 と一致。TWRP で Format Data → Advanced Wipe（Data/System/Cache）→ Install → もう一度 Format Data → Reboot System の順に入れる。SELinux は Permissive。ミュートボタンが電源ボタンを兼ねる。
- 解除スレッド（XDA、ユーザーが本文を貼付）の要点:
  - 現行は amonet-cronos-v2.0.2.zip（スレッド1つ目の投稿の添付）。対応 Fire OS の版は書かれていない。
  - 手順: zip を展開 → Linux は `./fastbrick.sh`、Windows は `fastbrick.bat` を実行 → Echo を AC 電源につないで3ボタン同時押し → 画面に「=> FASTBOOT mode...」→ micro USB で PC につなぐ → スクリプトが検出 → `YES` と入力 → 10秒の猶予のあとは中断厳禁（中断すると永久文鎮）→ 最大5分 → TWRP で再起動。
  - この機種は BROM の USB ダウンロードモードがないので、文鎮化すると復旧できない。LK / Preloader / TZ / TEE1 は絶対に書き換えない。
  - 解除後のボタン: 音量下だけ押しながら電源 → fastboot、音量上だけ → TWRP、ミュート+音量下（USB 接続必須）→ Preloader USBDL（mtkclient で救出用）。
  - Fire OS に戻す: TWRP で Factory Reset → ftvdb.com の純正 update.bin を .zip に改名して Install。
- amonet-cronos-v2.0.2.zip の中身を確認済み（2026-12-20、sha256 7d0139c3…972d、ユーザーの Downloads にあり）:
  - PC がやるのは `fastboot flash brick bin/fastbrick.img`（114MB）を送るだけ。fastboot が8秒で返らなければ「成功」とみなす。あとの書き換えは Echo 自身が行う。
  - 事前チェック（読むだけ）: `fastboot getvar product`（CRONOS）、`getvar unlock_status`、`getvar lk_build_desc`。LK のビルド年が 2026 以上なら「塞がれている」として何もせず終了する。
  - 8秒の判定があるため、usbipd 経由で転送が遅いと誤判定のおそれ。本番は Windows で直接 `fastbrick.bat` を動かす方針（要: Windows 用 fastboot ドライバー）。
- 事前チェック結果（2026-12-20、WSL から fastboot で読み取りのみ）: product=CRONOS、unlock_status=false、lk_build_desc=3c87b1c-20220128_013456（2022年ビルド → 対策前）、max-download-size=0x6d00000（fastbrick.img はこれより28バイト大きい）。
  - fastboot モードの Echo は `0bb4:0c01`（BUSID は同じ 1-12）。usbipd の bind と udev ルール（0bb4）を追加済み。
  - WSL から `powershell.exe` / `usbipd.exe` を直接呼べる。管理者が要る bind は `Start-Process -Verb RunAs` で UAC を出してユーザーに「はい」を押してもらう。sudo が要る時は `cmd.exe /c start wsl.exe -d Ubuntu-26.04 -- bash <script>` で別ウィンドウを開いてパスワードを入れてもらう（`!` 経由の sudo は不可）。
- Bluetooth パッチ（jxlarrea/lineageos-echo-show-camera の patches/0017）はビルド済みイメージがない。本来は LineageOS をソースからビルドする（数百GB・数時間）。中身は設定の修正2点（bluetooth_le 機能の宣言漏れと A2DP オーバーレイ）なので、adb root/remount で端末上のファイルを直接直せる可能性がある（未検証）。

- [x] 環境構築・fork・ビルド
- [x] LineageOS 化（2026-12-20 完了。amonet v2.0.2 → TWRP → lineage-18.1-cronos-v0.6。Bluetooth パッチは未適用）
- [x] udev ルール追加、usbipd attach、`adb devices` で Echo が見える
- [x] 手順1: OS 事前設定（国コードは下の補足のとおり rc ファイルで固定）
  ```bash
  adb root
  adb shell cmd wifi force-country-code enabled JP
  adb shell cmd wifi get-country-code
  adb remount
  adb push scripts/gpio-privacy-button.kl /system/usr/keylayout/gpio-privacy-button.kl
  adb shell chmod 644 /system/usr/keylayout/gpio-privacy-button.kl
  adb reboot
  ```
- [x] 手順2: `adb install -r app/build/outputs/apk/debug/app-debug.apk`
- [x] 手順3: SDK トークン発行（2026-12-20 済み。set-sdk-token.sh で登録・動作確認済み）（https://gadgets.muse.ai/settings/sdk-tokens、ユーザーが操作）→
  `scripts/set-sdk-token.sh mgst_... --open-pairing`（10分間 BLE ペアリング受付）
- [x] 手順4: スマホの Muse アプリ（2026-12-20 済み。MuseGadget36BB12、Wi-Fi 接続・アバター同期を確認）で Developer mode > Allow community devices → Add Device で `MuseGadgetXXXXXX`（ユーザーが操作）

## 補足
- **普段の adb は Wi-Fi 経由で使う**: `ADB_EMU=0 adb connect <EchoのIP>:5555`（`persist.adb.tcp.port=5555` 設定済みで再起動後も有効。IP はルーター次第で変わりうるので `adb shell ip -4 addr show wlan0` で確認）。Wi-Fi なら 20MB を約1秒で送れる。
- F-Droid（署名 SHA-256 43238d51…ccab を確認）を導入済み。APK は `downloads/apks/` に置く。
- **Widevine（DRM）が壊れている**: `android.hardware.drm@1.1-service.widevine` が `WVDrmPlugin::getProvisionRequest` → MTK_MODULAR_DRM_Crypto で SIGSEGV。Amazon Music（com.amazon.mp3）と Apple Music は起動直後にこれで落ちる（メモリ不足ではない）。NewPipe（DRM 不要）は入れてある。
- 認識メモリが約1GB（MemTotal 996824K）。amonet 2.x なら 2GB になるはずとの記述あり。未調査。
- **LineageOS 起動中の adb は、約1MB 以上の転送で USB ごと切れる**（usbipd 経由。TWRP では 20MB/s で問題なし）。大きなファイルは `adb reboot recovery` → TWRP で `/cache` に push → LineageOS に戻して `pm install` する。小さなコマンドは普通に通る。
- 機器番号は状態ごとに変わる: 純正 1949:01e1 / fastboot 0bb4:0c01 / TWRP 18d1:4ee2 / LineageOS 1949:0331（USB デバッグ ON で 1949:0338）。いずれも BUSID 1-12 で bind 済み。
- adb は `ADB_EMU=0` で、サーバーを `setsid adb -a nodaemon server &` で先に起動しておくと安定する。
- Wi-Fi 国コード: `ro.boot.wificountrycode=JP` を vendor build.prop に書いても読み込まれなかった（README の方法は効かない）。代わりに `/system/etc/init/echo-muse-wifi-jp.rc`（boot_completed で `cmd wifi force-country-code enabled JP`）を置き、再起動後も JP になることを確認済み。
- 純正時代の小さなパーティションの控え: `downloads/echo-backup-20261220/`（kb, dkb, MISC, boot-stock, p10, persist, metadata, boot0, boot1）。
- `scripts/set-sdk-token.sh` は `set-sdk-token.ps1` の bash 版として追加（未コミット）。2026-12-20 に実機で登録とペアリング受付まで動作確認済み。
- このファイル（CLAUDE.md）も未コミット。upstream に送らない前提ならコミットしてよいか都度ユーザーに確認。
- pairing.json は3時間ごとに refresh_token の世代が変わる。別環境へ複製や古いバックアップへの復元をすると再ペアリングが必要。
- 端末の Wi-Fi テザリング（SoftAP）は使わない（電波法・5GHz 制限）。
