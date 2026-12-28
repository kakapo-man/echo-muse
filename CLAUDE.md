# echo-muse（kakapo-man fork）開発メモ

Echo Show 5（第2世代 / C76N8S / cronos）を LineageOS 18.1 にして、Meta の Muse を動かす Android アプリ。
元記事: https://zenn.dev/nuits_jp/articles/2026-12-19-echo-show-5-muse
README は Windows 前提（`gradlew.bat`, `pwsh`）だが、ここでは **WSL（Ubuntu 26.04）だけで開発する**。

## 今の状態（2026-12-21 時点）
- Echo は LineageOS 化・アプリ導入・Muse ペアリングまで完了し、音声会話できる（元記事の手順1〜4は完了）。
- ブランチ `kakapo-man/app-skills`（`kakapo-man/wsl-setup` から分岐）で、Muse から Echo の他アプリを操作する「スキル」を追加中。fork（公開リポジトリ）に push 済み（2026-12-21、以後の push もユーザーに確認してから）。main は upstream と同じ。
- 追加したスキルは実機に入れてあり、ユーザーが「すべてできている」と確認済み（2026-12-21）。

- 天気グラフ、カード表示、Widevine の L3 化を追加した（2026-12-21、実機で動作確認済み・コミット済み）。天気と両音楽アプリの再生はユーザーが確認済み。Gmail 送信の許可は Muse アプリ側にしか出ない。

## 次にやること（候補。ユーザーと優先度を決める）
1. （済）追加したスキルの実機確認。動かなくなったら `adb logcat | grep -E "EchoMuse|EchoMuseSkills"` で原因を見る。
2. 提案済みで未着手（おすすめ順）: （音量調整は済）次のアラームの確認・停止・スヌーズ（`AlarmManager.getNextAlarmClock`、`ACTION_DISMISS_ALARM`、`ACTION_SNOOZE_ALARM`）/ スリープタイマー（時間差で media.control stop）/ 自前ストップウォッチ（時計アプリは外から開始できない）/ 画面の明るさ（WRITE_SETTINGS の許可が要る）/ ネットラジオ。
3. Echo の使い道（枕元・キッチン・BGM など）をユーザーに聞いて優先度を合わせる。
4. 認識メモリが約1GB しかない件の調査（amonet 2.x なら 2GB のはず）。
5. README の国コード手順がこの ROM では効かない件を upstream に提案するか検討。
6. ブランチを push して PR を作るか、ユーザーに確認する（upstream には送らない前提）。

## スキル（Muse から呼べる命令）の作り
- `app/src/main/java/jp/nuits/echomuse/skills/AppSkills.kt`: 命令の定義（`specs()`、link.register の `commands_v2` に載る）と引数チェック（`parse()`、Android に依存しないので単体テスト可能）、YouTube 検索結果の読み取り。
- `.../skills/AppSkillExecutor.kt`: intent でアプリを起動する部分。
- `.../service/EchoMuseService.kt`: `buildDeviceDescription()` で `AppSkills.specs()` を登録、`executeDeviceCommand()` の `in AppSkills.names` 分岐で実行。`DEVICE_GUIDE_MD` にも説明を追記済み。
- テスト: `app/src/test/java/jp/nuits/echomuse/skills/AppSkillsTest.kt`。
- SDK の決まり（`downloads/muse-gadget-sdk/protocols/README.md` の Skills 節）: 名前は小文字の `<domain>.<verb>`・48バイト以内、説明は300バイト以内、型は string/integer/number/boolean/object/array、`timeout_ms` 既定 10000。このアプリは失敗時に `{"ok":false,"error":"<文字列>"}` を返す流儀。

| 命令 | 話しかけ例 | 中身 |
|---|---|---|
| `alarm.set` | 7時半にアラーム | `AlarmClock.ACTION_SET_ALARM`（SKIP_UI） |
| `timer.start` | 3分のタイマー | `ACTION_SET_TIMER`（1〜86400秒） |
| `alarm.show` / `timer.show` | アラーム一覧を見せて | `ACTION_SHOW_ALARMS` / `ACTION_SHOW_TIMERS` |
| `stopwatch.show` | ストップウォッチ出して | DeskClock を `deskclock.select.tab=3` で開く。開始はタップ |
| `youtube.play` | YouTube で〇〇を流して（動画で見せて） | YouTube 検索ページ（デスクトップ UA）から最初の `videoRenderer` を取る。既定は音だけで Muse の画面のまま、`video=true` の時だけ動画の画面。下の「YouTube の再生」 |
| `media.control` | 一時停止 / 次の曲 | `AudioManager.dispatchMediaKeyEvent` |
| `display.home` | Muse の画面に戻って | 既存の `wakeDisplayAndBringToFront()` |
| `display.show` | 買い物リストを画面に出して | 文章と一覧のカード（`DisplayCard`）。`kind` が train / shopping / schedule なら大きな情報カード（下の「情報カード」）。ユーザーが閉じるまで表示（電車だけ自動で閉じる） |
| `weather.show` | 天気は？ / 東京の天気は？ | 今日・明日・週間の天気のカード。`place` を渡すと、待機画面の場所を変えずに別の町を出す |
| `display.ask` | 画面のボタンで選ばせて | 2〜4個のボタン。最大60秒待って `{answered, choice}` を返す。Muse 本体の送信許可の代わりにはならない |
| `display.show_image` | 猫の絵を描いて Echo に出して | Muse のパソコン上の画像を `GET /fs/raw/<path>`（`protocol/VmFiles.kt`）で受け取り全画面表示。✕か `duration_ms` で閉じる |
| （命令ではない）`delta.presentation` | 猫の絵を描いて | Muse が元から持つ「画面に見せる」合図。`/chat/subscribe` で届く。`kind=image` は `image_path` を全画面表示、ほかの種類は `fallback_text` をカードで出す。頼んだ機器（`chat_context.device_id`）がこの Echo の時だけ。ログは `presentation kind=…` |
| `document.show` | スライドを作って見せて | PDF・xlsx・docx・csv・txt・md を全画面で開く（20MB まで）。右に ▲▼・PDF・印刷のボタン |
| `voice.configure` | 音量を半分に / もう少し大きく | 声と音楽で共通の音量（15段階）を 0〜100 で変える。`change` で増減、何も渡さなければ今の音量を返す。アラームの音量は別 |
| `sound.play` | 「ご飯だよ」と声で流して | Muse のパソコン上の音声（4MB・60秒まで）を `audio/SoundPlayer.kt` で鳴らす。鳴る間は音楽を小さくし、通話中はマイクに無音を送る（自分の音を聞き取らないため）。`media.control` の stop で止まる |
| （画面の操作）履歴 | チャット欄を押す | メッセージに加え、出した画像・鳴らした音声・YouTube の曲を30件まで並べ、押すともう一度開く。`protocol/SharedLog.kt` が `files/shared-items.json` に題名と場所だけ保存（中身は Muse 側から取り直すので、そちらで消えると開けない）。ペアリング解除で消す |
| `music.play` | Apple Music で〇〇 / Amazon Music で〇〇 | サービス名を言われた時だけ使う（既定は軽い `youtube.play`）。Apple: iTunes Search API で曲を探しリンクで開く（再生は1タップ）。Amazon: `playFromSearch` で自動再生 |
| `weather.set_place` | 天気を名古屋市にして | 省略時は IP アドレスから現在地を推定 |
| `weather.open` | 天気を詳しく見せて | Yahoo!天気アプリ（`jp.co.yahoo.android.weather.type1`）があればそれ、なければ市のページ |

再生中の曲（`ui/NowPlaying.kt`）: 待機画面の天気の下に、曲名・アーティスト・ジャケット・前/停止/次のボタンを出す。全アプリと Bluetooth（iPhone）の MediaSession を読むので「通知へのアクセス」が必要。一時停止から約2分で消える。Muse のメモは同じ場所に優先して出る。天気は常に表示。

情報カード（`skills/InfoCards.kt`, `MainActivity.fillInfoCard`、2026-12-24）: 天気・タイマー・電車・買い物・予定を大きく1枚だけ出し、新しいカードに差し替える（待機中は全画面、通話中は会話の上）。画像は前からの全画面表示。Echo が自分で分かるもの（家の天気、動いているタイマーの残り）は、話した言葉のキーワードですぐ出す（`InfoCards.keyword`。よその町や「天気がいいね」は出さない。選択肢のカードが出ている時も出さない）。電車・買い物・予定は中身を Muse しか知らないので、Muse が会話から判断して `display.show` で出す（`DEVICE_GUIDE_MD` で頼んでいる）。項目は「時刻 | 内容 | 補足」。天気と電車は、待機中に2分触らないと閉じる。タイマーのカードは画面を前に出さない（`toFront = false`。時計アプリの起動中に Muse の画面を前へ戻すと、タイマーが始まらない）。時計アプリで止めてもカードには伝わらないので、「止める・変える」を押すとカードを閉じて時計アプリを開く。試す: 上の ACTION_RUN_SKILL で name=`chat.keyword`、params に `{"text":"明日の天気は？"}`。

天気カード（`ui/ForecastView.kt`, `Forecast.week`、2026-12-24）: 待機画面の24時間グラフを押すと開く（前は Yahoo!天気アプリへ移動していたが、ユーザーの希望でやめた。アプリは声で `weather.open`）。Yahoo!天気アプリにならい、上に今日と明日（前日との差、6時間ごとの降水確率）、下にそのあと6日。待機画面に週間天気を常に出す枠は、場所を取るのでやめた（ユーザーの希望）。天気は1日分の値ではなく1時間ごとの予報から選ぶ（1日分の値は、過ぎた雨や降水8%の小雨まで「雨」にするため）。

Muse の部屋（`ui/RoomView.kt`, `ui/RoomLive.kt`, `ui/RoomLife.kt`, `MainActivity.updateCalm`、2026-12-25、ユーザーの希望で全画面）: 待機画面を1分触らないと、画面いっぱいに Muse の部屋と、時計・日付・天気・していることを出す（X の @310u8 さんの Three.js 作品を見ての依頼。部屋も Muse も自作の模型で、相手の素材は使っていない）。することは10分ごとに時刻で変わり、音楽が鳴っていれば音楽を聴く。日の入りから日の出までは夜の部屋（仕事の場面は昼だけ）。新着と許可待ちは右上に出す。作業中・カード・画像・設定の間は出さない。通信の異常の時は部屋で隠さず、前からの「黒を35%重ねる」だけにする。夜の自動消灯が優先（部屋を触っている間は消えない）。
部屋の3D（`assets/room3d/room.js`、Three.js 0.188.0 を同梱、`RoomLive` の WebView で動かす。通信はしない）: 触ると Muse が反応し（頭・おなか・家具・床・ランプ）、右下の「戻る」で元の画面へ。待機画面の上の家の絵のボタン（`openRoom`、2026-12-25。月・設定と同じ形にするのはユーザーの希望）なら1分待たずに開く。開くまでの数秒は絵が緑になる。夜でも開き、1分触らなければ暗くなる。ボタンで開いた時は、Muse の作業中や通信が切れている時も閉じない。マイク OFF の間は、「OFF」の印を出すため六曜などを隠す。部屋の中の「部屋全体／近くで見る」で視点を変える（選んだほうを覚える。選ぶまでは場面しだい）。指で回して壁の裏から見ると、壁が透ける。家具は `route()` で近い道を選んでよける。吹き出しは顔の横に出す（上に出すと、画面の低い Echo では顔に重なる）。することは動画と同じく時刻で決まる（`RoomLife.sceneAt`。気まぐれに歩かせるのは、ユーザーの希望でやめた）。触って別のことをさせると、90秒ほどで予定に戻る。閉じるたびに WebView を捨ててメモリを返す。用意が30秒で終わらない・15秒の平均が10コマ/秒未満・WebView が落ちた時は、1時間は動画（`res/raw/room_*.mp4`）にする。動画の時は、触ると元の画面に戻る（最初のタップは下のボタンを押さない）。
部屋の焼き付き防止（`RoomView.keepMoving`、2026-12-26、ユーザーの希望）: 文字とボタンを、待機画面（`StandbyMotion`）と同じ間隔で動かす。30秒ごとに数ドット、5〜10分ごとに左右を入れ替える（ふわっと消して反対側に出す）。触ってから15秒は動かさない。
部屋のペット、カニロボ（`assets/room3d/crab.js`、2026-12-26、ユーザーの希望）: KingKong Robotics の Jumper（https://github.com/KingKongRobotics/jumper-design 、Apache-2.0。条件の文書は `lib/JUMPER-LICENSE`・`lib/JUMPER-NOTICE`、消さない）。本物の22の関節で動く。形は `crab-model.js`（約42万面を約8500面に減らし、貼り絵なし）で、`scripts/room3d/crab.py` が Blender で作る（元の STL は Git LFS）。足は床につけたまま体だけ揺らし、離れたら踏みかえる。歩く時は横歩き。居場所と、することは `PLACES`（Muse の場面ごと。ソファと机には `up` で飛び乗る。寝る時はベッドの手前の床）。自由行動は `ERRANDS` から選ぶ（Muse の仕事中はずっと、読書・お茶・うとうとの時は32〜45秒そばにいてから2つ。`ALONE`。ほかに、場面が変わるたび半々で、その場面の間ずっと Muse と別行動になる＝`apart`。ただし Muse がベッドで寝る時は、必ず一緒に寝る。ユーザーの希望）。なでる手は背中の位置（`crab.back`）に合わせ、なでる時とハイタッチの時は、体を45度こちらへ向けて腕をまっすぐ伸ばす（`aside`。正面のままだと、毛の厚みのぶん腕が顔に重なる）。踊りは展示会の動画（X の @yaman_xr さん）を見て作った。Muse と遊ぶ場面は `play`（あいさつ → なでる → ハイタッチ2回 → カニが周りを1周 → 踊る。時間割は `RoomScene.PLAY`、動画では音楽で代用）。触ると4種類の動きで返す（話さないのはユーザーの希望）。続けて4回触ると遊び始める。設定画面の「Muse の部屋にカニロボを出す」で、いない部屋にもできる（`roomCrab`。いない時は `play` の時間をストレッチにする。PC では `?crab=0`）。Echo で25コマ/秒（カニなしは26〜30）。
3D の重さ（Mali-T720 の実測、昼、960x480）: 影なし・毛なし45、影を毎回描く20、毛8枚8コマ/秒。そこで level=6（Echo用）は、部屋の影を1回だけ描き、Muse の影は丸い絵、毛は4枚重ねで面を減らし、絵の細かさは75%、上限30コマ/秒（5分触られなければ20コマ/秒。30コマのまま1時間半つけると、内部の温度が47℃から57℃に上がったため）。顔は体の丸みに沿わせて毛の中に埋める（板を足すと出っ張って見える。ユーザーの指摘）。動きは `soft()`（ばね）を通す。PC で見る: `python3 scripts/room3d/serve.py 8123` → http://localhost:8123/?level=6 （ボタンで重さ・昼夜を変えられる）。
部屋を試す: ACTION_PREVIEW_UI で mode=`room-tea-night`（`room-` のあとは work / room / read / music / tea / stretch / play / doze / sleep、夜は `-night`、動画のほうは `room-tea-clip-night`、文字とボタンの左右を入れ替えるのは `room-tea-swap-night`。戻すのは `reset`。試験表示の間は夜の自動消灯をしない）。ログは `room live`（3D）、`room <動画名>`（動画）。
部屋の動画の作り方（`scripts/room/`、3D が動かない時の予備）: `room.py` が Blender 5.2（`~/.local/opt/blender-5.2`、公式サイトの版）で部屋と Muse を組み立てて1コマずつ描き、`render.sh <コマの置き場>` が `res/raw/room_*.mp4`（960x480・15コマ/秒）にする。10本で約1時間（1コマ約2.5秒。同時に2つ動かしても速くならない）。1枚だけ見る: `blender -b --factory-startup -P room.py -- --shot tea --night --still 2 --out <場所>`。

Muse からのメッセージ（`protocol/ChatFeed.kt`, `ChatInbox.kt`）: `/chat/subscribe` を購読し、Muse が自発的に送ったものだけを出す。最新の1件を Muse の下のチャット欄に常に出し、右上の赤い印に新着の件数を出す。押すと最近50件の全文が開いて既読になる。つながるたびに `GET /chat/history?limit=100` で読み直すので、再起動や切断中の分も戻る（履歴は直近100件しか遡れないので、本文は `files/chat-messages.json` に50件まで残す。2026-12-21 にユーザーが了承。ペアリング解除で消す）。スマホで打った質問への返事は、部屋の人に見えるので出さない。判定は返信先 ID、なければ直前90秒以内にユーザーの発言があるか。予約の知らせは `metadata.message_kind=scheduled_delivery`（通話中に頼むと `voice_call_id` も付くので先に判定）、通話で話した言葉は `source` が `runtime.voice…`。`agent.status` の `needs_approval` と `approvals.snapshot` で許可待ちも出す。本物での動作はユーザーが確認済み（ログ `EchoMuse` に `chat message` / `chat answer` と出る。本文は記録しない）。見本を出す: 上の ACTION_RUN_SKILL で name=`chat.event`、params にイベントの JSON。

待機画面の「声で送る」（`audio/VoiceNote.kt`, `protocol/ChatSend.kt`, `EchoMuseService.toggleVoiceNote`）: 通話を始めずに頼む。押して話し、約2秒黙るか「今すぐ送る」で（録音中は左のボタンが「取り消し」になる）、録音（最大30秒）を `POST /chat/stream` に音声メモとして送る。文字起こしは Muse 側（SDK によると `/api/voice/dictation` は今は動いていない）。返事は文字だけで、声は出ない。返事のイベントには機器名が付かず、`ChatInbox` では「Muse からのメッセージ」として届く（2026-12-21 に実機で確認）。チャット欄と一覧には、Muse からのメッセージと、この Echo での会話の両方を並べる（`MessageLog.chat`）。会話は `files/talk-lines.json` に60件まで残し、ペアリング解除で消す。マイクを使わない試験: 24kHz の WAV を `files/voice-note-test.wav` に置き、上の ACTION_RUN_SKILL で name=`chat.voice_file`（本物の Muse に送られる）。

画像の全画面表示（`ui/PictureView.kt`）: 指で動かし、「拡大／全体」ボタン・2本指・2回押しで大きさを変え、✕で閉じる（前はどこを触っても閉じ、滑らせただけで消えた）。縦が横の1.6倍より長い画像は、横幅いっぱいで先頭から見せる。
Echo に入れ直す前に、記録の `call phase` を見て通話中でないことを確かめる（入れ直すと通話が切れる）。

画面の部品の決まり（2026-12-21、ユーザーの指摘）: 押せるものだけを、塗りつぶした丸いボタンにする（緑 `mint`＝主な操作、紺 `0xFF2B3A6B`＝ふつう、赤＝終了）。状態は背景も縁もない色つきの文字。お知らせの枠は角を小さく（8px）する。
通話が自動で切れるまで: 黙って15秒は「話してください」のまま、そのあと5秒の秒読み（ユーザーの希望。2026-12-24 に30秒から短縮。`CallSilenceTimer`）。待つ間もマイクの音は Muse に送られる。

通話の状態（`ui/CallStatusView.kt`）: 会話の上の小さな文字1か所だけで示し、画面の枠と同じ色にする（大きい・濃い・くるくる回る印は、ユーザーの希望でやめた）。水色＝話してよい（声に合わせて棒が動く）、紫＝待つか作業中（作業中は話しかけてもよい）、緑＝Muse が話す、黄＝もうすぐ切れる、赤＝マイク OFF。Muse の頭の上の枠は、検索など中身のある作業の時だけ出す。水色へは1秒続いた時だけ変える（`steadyTurn`。作業の合間の一瞬で色が行き来しないため）。
動画の切り替え（`showClip`）: 前の動画の最後の絵に重ねて0.25秒でふわっと変える。縮む演出は動画の四角いふちが見えるのでやめた。動画が始まるまでの絵は `idle` の1コマ目（アカウントの静止画は背景が灰色で四角く見える）。
「考えています」が消えない不具合（2026-12-21 修正、`protocol/TurnTracker.kt`）: Muse は発言の終わりを全部は名指しで知らせない。残りなし（`async_handoffs_pending`=0）の合図で古い発言も終わりにする（SDK の `voice_call.py` の `_follow_work` と同じ）。念のため20秒何も届かなければあきらめる。調べる時はログの `voice turn_…` と `call phase …`。

通話の答え方（`CallVoice`, `EchoMuseRuntime.setCallVoice`）は3つ。通話画面の左上のボタンを押すたびに切り替わり、設定でも選べ、次の通話でも続く。「声あり」。「声なし」＝音量だけ0にして流し続けるので、字幕の進み方は同じ。「サイレント」＝音声は捨て（再生を待たずに次を話せる）、返事は `protocol/CallCaptions.kt` が書き終わりまで隠して全文を一度に出し、読む時間のぶん無言で切れるまでを延ばす。声あり以外では通話の合図音も鳴らさない。`sound.play` と音楽は消さない。作った音声で通話を試す: `chat.voice_file` と同じ WAV を置き name=`call.voice_file`（試験中は部屋のマイクの音を送らない）。

Muse が今していること（`MainActivity.doing` / `renderDoing`）: 検索も、ほかの作業（`agent.status`）も、サイレントで返事を書いている間も、Muse の頭の上の同じ枠に出す（待機・通話とも）。頼んだ作業が終わったあとの返事には `response.created` が来ないので、返事の途中かどうかは `openResponse` では分からない。`CallCaptions` は文字が4秒止まったことで判断する。

選択肢（`protocol/OptionQuestion.kt`, `EchoMuseService.askOption`）: Muse がチャットで出す選択肢ボタン（メッセージの `widgets` の `kind=option`）を、`display.ask` と同じカードで出す。押すと `/chat/stream`（`message_origin.kind=options_widget`）で答え、`/widgets/state` で回答済みにする。この Echo から頼んだ時だけ。10分で閉じ、スマホで答えても閉じる。`display.ask` は Muse が自分でその命令を選んだ時だけの別の仕組み。
許可待ち: 待機画面のチャット欄と、通話画面の会話の上の帯で知らせる。許可そのものは Echo からできない（SDK に窓口がない。SDK には通話で声で許可できるとあるが、Gmail の送信では効かなかった。2026-12-21 ユーザーが確認）。

検索中の表示（`EchoMuseService.followBrowser`, `MainActivity.renderBrowser`）: Muse が自分のパソコンのブラウザを使うと、`delta.presentation` の `kind=browser_task`（SDK の説明にはない。2026-12-21 に実機で確認）が同じ id のまま何度も届く。`version` は変わらないので、新しいかどうかは `updated_at_ms` で見る。「検索中・何手目・ページ名」だけを出し、「見る」を押した時だけ `latest_screenshot.url`（`sandbox://` を取れば `/fs/raw` で読める JPEG）を全画面にする（ユーザーの希望）。機器名が入っていないので、直前のユーザーの発言がこの Echo からの時だけ出す。6秒新しい知らせがなければ履歴から読み直す。
作業中の通話（`EchoMuseUiState.workingHere`）: この Echo から頼んだ検索や `agent.status` の作業が続く間は、紫の枠と作業中の動きのままにし（表示は「検索中／作業中　話しかけてもOK」）、無言による自動終了も数えない（通話全体の上限5分は変わらない）。`hatch.voice.turn_settled` の `async_handoffs_pending` は返事待ちの意味もあるので使わない。ログは `activity …` と `browser task …`。`kind=file` は下の「資料」。

資料（`ui/DocumentView.kt`, `protocol/OfficeReader.kt`, `EchoMuseService.openDocument`）: Muse が作ったファイルを Echo で確認・印刷する。PDF は全ページ（見えているページだけ描く）。xlsx・docx・csv・txt・md は Echo が中身を読んで簡単な HTML にする（見た目は完全には同じにならない。グラフは出ない）。計算結果が保存されていない式は式のまま出し、「PDF」ボタンで Muse に頼める。pptx などは「PDF にして見る」のカードを出し、押すとユーザーの発言として Muse のチャットに頼む（本物のスライド6ページで約10秒）。`document.show` の3秒後に同じファイルが `delta.presentation` でも届くので、60秒以内の同じ場所は開き直さない。
資料の拡大: 「拡大／全体」ボタン・2本指・2回押し。PDF は、そのページだけを細かく描き直して `PictureView` で重ねる（`DocumentView.beginCloseUp`）。▲▼は残りの部分 → 次のページの順に進む。HTML（Excel・Word）は WebView の拡大で、ボタンの時は左上を保つ。
実機で画面を触る試験の前に、`dumpsys power` の `mLastUserActivityTime` で、しばらく触られていないことを確かめる（ユーザーの操作と重なった）。2本指の試験は、`InputManager.injectInputEvent` を呼ぶ小さな dex を root の `app_process` で動かす。
印刷: Android 標準の印刷画面を開く（`com.android.bips`＝標準の印刷サービス。同じ Wi-Fi のプリンターが対象）。印刷画面が開くところまで確認済み。実際のプリンターでは未確認（2026-12-21）。
Google のアプリは入れない方針: この ROM には Google Play 開発者サービスがなくログインできない見込みで、メモリも足りない。Google ドライブは Muse 側でつなぎ、Muse に取ってきてもらう。

待機中のしぐさ（`ui/IdleActView.kt`, `MainActivity.standbyClip`）: 2〜5分ごとに、伸び・寝る（90秒）・おやつ（18秒）・体操（15秒）のどれか。夜間モード中と0〜5時は寝る（30分ずつ）。Muse から届く動画に寝る・食べるはないので、寝るのは `waking` の最初の1コマ（目を閉じている）を横にして布団を描き、食べるのは `idle` に絵文字を重ね、体操は `waking` を揺らしている。試す: `adb shell am broadcast -n jp.nuits.echomuse/.service.AdminCommandReceiver -a jp.nuits.echomuse.ACTION_PREVIEW_UI --es mode sleep`（`eat`、`exercise`、戻すのは `reset`）。

待機画面の左の列（`spreadColumn`）: 上の余白にロゴと日付（`26/12/21(月)`）、その右に小さく2段で六曜・月齢と、日の出・日の入り。その下に時計（秒つき）・天気・音楽またはメモ。音楽もメモもない時は時計と天気を少し下げて上下の釣り合いを取る。
六曜と月齢（`weather/Almanac.kt`）は Echo の中で計算する（2025〜2032年の98か月を ICU の韓国暦〔同じ時間帯〕と照合するテストあり）。日の出・日の入りは Open-Meteo の `daily=sunrise,sunset`。
待機画面の右の列: Muse（直径224）とチャット欄（328x210）でほぼ半々（ユーザーの希望）。チャット欄は新しい順に20件で、指でスクロールでき、押すと一覧が開く。

通話画面の会話（`protocol/TalkLog.kt`, `MainActivity.renderCall`）: この Echo で話した会話を最大60件、灰色の小さい字で載せる（あなたの言葉は緑）。出した画像（見本つき）・音声・YouTube も同じ流れの中に並び、押すと開く（YouTube は音を拾うので通話を切ってから）。見本は `cache/thumbs/`。元は `/chat/history` と `/chat/subscribe` で、`chat_context.device_id` がこの Echo のものだけ（スマホの会話は出さない）。今の通話の Muse の言葉は字幕（`callLines`）から出す。通話が終わって2秒後に履歴を読み直して埋める。画面に触ると、通話が自動で切れるまでの時間が延びる。ログは `talk line, user=…`。

アバターの動き（`protocol/AvatarSync.kt`, `MainActivity.standbyClip` / `renderCall`）: 動画はすべて Muse の `/api/gadget/identity` から届くもの。`agent.status` の `activity_code` で切り替え、`activity_text` を頭の上の枠に出す。作業中＝`working`、`making_something`＝光る玉、作り終わり＝`milestone_level_up`（星とマント）、ほかの作業の終わり・新着・許可待ち・2〜5分ごと＝`waking`（伸び）、通話で Muse が話す時＝`call_idle`（縦長なので正方形に切り抜く）。通話の段階は実際に音が出ているかで決める（返事が開いたまま黙って作業している間は「考えています」）。`connecting` は `idle` と、`waiting_for_subagents` は `working` と同じ動画なので使わない（2026-12-21 時点）。

「Muse 再接続中…」のままの時: ログの `link ended: …` を見る。`UNREACHABLE` は Muse 側のクラウドのパソコンが眠っている印で、Echo は `/vm/wake` で起こす頼みを送る（`asked Muse's computer to wake: <番号>`）。2026-12-26 0:30 は 401 で断られた（断られると SDK の決まりで10分は頼まない）。SDK によると、スマホの Muse アプリは開く時にこのパソコンを起こす。

Bluetooth で曲名は出るのに音が出ない時: `dumpsys bluetooth_manager` の「A2DP Sink State」の Active peer が、つながっている iPhone と違うアドレスのままになっている（音が捨てられる）。`adb shell am force-stop com.android.bluetooth` で消え、自動で再起動する。その後 iPhone からつなぎ直す。`svc bluetooth disable` は Killed になり効かない。

YouTube の再生（`skills/NewPipePlayer.kt`、2026-12-21 に実機で確認）: 音だけの時は、NewPipe 0.29.1 が車載画面向けに公開している再生サービス（MediaBrowserService）につなぎ、`playFromMediaId("//org.schabi.newpipe/item/stream/0?url=…")` で頼む。NewPipe は「通知へのアクセス」を持つアプリを受け入れる。つながらない時は動画で開く。動画は `watch?v=` のリンクを渡す。NewPipe に曲が残っていると動画が自動で始まらないので、先に `MainPlayer.CLOSE` を送って閉じる。NewPipe の「優先する開くアクション」は「動画プレイヤー」のままにする（バックグラウンドにすると `video=true` でも音だけになる）。通話中に曲を流すと、Muse の返事が終わって3秒後に通話を切り、それまでマイクには無音を送る（`endCallForMusic`）。履歴は `MUSIC`（音だけ）と `VIDEO` に分ける。
試験で音量を変える時は `dumpsys audio` の `streamVolume` で先に控える（`cmd media_session volume --get` は何も返さない）。試験の後は履歴も元に戻す。

音楽アプリの制約（2026-12-21 に実機で確認）:
- 両アプリとも MediaBrowserService は Echo Muse からの接続を拒否し、`MEDIA_PLAY_FROM_SEARCH` は画面が開くだけで曲は始まらない。
- Amazon は MediaSession の `playFromSearch` で再生できる。指名した曲とは違う曲になる（契約プランの制限と推定）。「通知へのアクセス」が必要: `adb shell cmd notification allow_listener jp.nuits.echomuse/jp.nuits.echomuse.skills.MediaAccessService`（許可済み。アプリを消して入れ直したらやり直す）。
- Apple は `playFromSearch` を adb（shell）からは受けるが、Echo Muse からは無視する。相手を偽る回避はしない方針。再生・一時停止のメディアキーは効く。
- Amazon Music も無効化した（2026-12-21、ユーザー合意。電源を入れるたびに自動で起動し、メモリを使うため）。戻す: `adb shell pm enable com.amazon.mp3`。無効の間、`music.play` の amazon は失敗を返す。
- Echo の Apple Music は重いので無効化した（2026-12-21、ユーザー合意）。戻す: `adb shell pm enable com.apple.android.music`。Apple Music は iPhone から Bluetooth（Echo の A2DP sink）で流す。接続と、Muse からの再生・停止・次の曲はユーザーが確認済み。曲名の指定は Bluetooth の仕組み上できない（iPhone の Siri に頼む）。
- 操作窓口（MediaSession）はアプリ起動中に作り直されるので、毎回取り直す。

話しかけずに試す（adb 専用。結果は logcat の `EchoMuse`）:
`adb shell "am broadcast -n jp.nuits.echomuse/.service.AdminCommandReceiver -a jp.nuits.echomuse.ACTION_RUN_SKILL --es name display.show --es params '{\"title\":\"a\",\"body\":\"b\"}'"`

天気（`weather/`, `ui/WeatherView.kt`）: iOS の Yahoo!天気ウィジェットに合わせた表示（ユーザーの希望で画面の1/4まで。今は 440x168＝約16%で固定。濃い色で背景が透ける見た目が好み）。点線は24時間前の気温。灰色の印は今の気温（予報の前後の時刻から計算した値で、実測ではない）。最高・最低の札と重なる時は、上下どちらかに逃がし、それでも重なるなら点だけにする。予報は Open-Meteo、現在地は ipwho.is（Echo に GPS もネットワーク測位もないため）、市町村コードは国土地理院、詳細ページは Yahoo。30分ごとに更新し、場所は `files/weather-place.json` に保存。Muse のメモ（`display.card`）がある間は天気の代わりにメモを出す。

待機画面の背景（`wallpaper/WallpaperRepository.kt`, `ui/WallpaperFader.kt`、2026-12-22）: Bing の「今日の画像」を1日1回取り（`HPImageArchive.aspx`、非公式なので止まることがある）、直近8枚を `files/wallpapers/` に残して1時間ごとに順番に出す。取れない時は前の写真、1枚もなければ湖の絵（`lake.webp`）。明るい写真ほど濃い紺を重ねる（`WallpaperSource.veil`）。写真は他人の著作物なので、公開リポジトリに入れない。ログは `wallpaper <ファイル名>`。

夜の自動消灯（`ui/NightHours.kt`, `MainActivity.updateNight`、2026-12-22）: 既定は23:00〜7:00。この間に1分使わないと、黒い画面に薄い時計だけになる（動画も止める）。触る・通話・Muse が画面に何か出す・声で送ると点く。暗い時の最初のタップは点けるだけで、下のボタンは押さない。Muse からの新着だけでは点けない。この時間帯に月のボタンを押すとすぐ暗くなり、ほかの時間は前からの手動の夜間モード。設定画面で入切と時刻（30分刻み）を変える。

調べて分かった制約:
- 裏から他アプリを開くには `appops set jp.nuits.echomuse SYSTEM_ALERT_WINDOW allow` が必要（実機では許可済み。アプリを消して入れ直したらやり直す）。
- DeskClock（LineageOS 18.1）が外から受ける action は SET_ALARM / SET_TIMER / SHOW_ALARMS / SHOW_TIMERS / DISMISS_ALARM / DISMISS_TIMER / SNOOZE_ALARM のみ。ストップウォッチ開始はない。
- NewPipe は言葉での検索を外から受けない（`MEDIA_PLAY_FROM_SEARCH` も YouTube の URL が必要、`/results` の URL も不可）。
- YouTube 検索ページはモバイル UA だと動画 ID が取れない。デスクトップ UA で取れる。

## Echo の状態と、こちらで変えた設定
- LineageOS 18.1 cronos v0.6（2026-11-01）。TWRP 3.7.0 あり（音量上ボタンを押しながら電源で起動）。SELinux は Permissive。バッテリーはなく、表示の 100% は見かけだけ。
- Wi-Fi 国コード JP: `/system/etc/init/echo-muse-wifi-jp.rc`（boot_completed で `cmd wifi force-country-code enabled JP`）。README の `ro.boot.wificountrycode=JP`（vendor build.prop）はこの ROM では読み込まれなかったので元に戻した。
- `/system/usr/keylayout/gpio-privacy-button.kl` を配置（元記事の手順1）。
- ロック画面は無効（`locksettings set-disabled true`）。ロック画面の裏で開いたアプリが表示されなかったため。
- 「Lineage Recovery を OS と一緒に更新」はオフ（TWRP を残すため）。
- ワイヤレス adb を常時有効（`persist.adb.tcp.port=5555`）。
- 入れたアプリ: F-Droid（署名 43238d51…ccab を確認）、Aurora Store（匿名ログイン）、NewPipe、Amazon Music、Apple Music。
- **Widevine（DRM）は L3 で動かしている**: 純正の L1 用 `/vendor/lib/liboemcrypto.so` は SIGSEGV で落ちる。`/system/etc/init/echo-muse-widevine-l3.rc`（控えは `scripts/device/`）が起動時に空ファイル `/system/etc/echo-muse-empty.so` を重ねて隠し、L3（ソフト処理）に切り替える。Amazon Music と Apple Music の再生を確認済み（どちらも重い）。戻すには rc を消して再起動。ROM を入れ直したら再設定が必要。
- Bluetooth は修正パッチなしで正常（BLE 機能の宣言あり・クラッシュ0回）。v0.6 には修正が入っているらしい。
- 純正時代の小さなパーティションの控え: `downloads/echo-backup-20261220/`（kb, dkb, MISC, boot-stock, p10, persist, metadata, boot0, boot1）。

- 動画の再生中に本体ごと再起動した（2026-12-21 18:18、kernel panic）。メモリ不足ではない。画面の部品のエラー（M4U translation fault、DISP_OVL1）→ 大量の記録の書き出しで約1秒詰まる → マイクの SPI 転送が時間切れ → `mtk_spi_interrupt` の NULL 参照で停止。最初のエラーの原因は不明。調べ方: `adb root` して `/sys/fs/pstore/console-ramoops`。対策の候補（NewPipe の既定の解像度を 480p へ、起動時に `/proc/sys/kernel/printk` を下げる）は、ユーザーが「やらない」と決めた。

## 2台目: Lenovo ThinkSmart View（CD-18781Y、2026-12-26）
- LineageOS 24（Android 17、64ビット専用、メモリ約2GB、画面 800x1280）。https://github.com/salaman/tsv-lineage の作者が配る版を https://tsv.chrs.pw/ （Windows の Chrome か Edge）で書き込んだ。純正の bootloader unlock はしない（起動できなくなることがある）。
- 書き込みモード（05c6:9008）: 電源を抜き、音量＋と−を押したまま電源を挿す。Windows では Zadig で `QUSB__BULK` に WinUSB を入れる。書き込み後に 05c6:900e で止まったら、USB と電源を抜き、電源だけ挿し直す。
- 純正の控え: `D:\ThinkSmart-backup`（boot, system, vendor, userdata, cache, oem, GPT。指紋は確認済み）。他の機体に書き戻さない。
- 2026-12-28 から、Echo と Lenovo は同じネットワークにいない（手元の PC から届くのは Lenovo だけ）。Lenovo は `adb mdns services` で探す（この日は 192.168.128.125）。
- つなぐ: `adb connect 192.168.2.162:5555`（2026-12-26 時点の IP。`adb tcpip 5555` で開いた分は、再起動で消える）。消えたら、設定の開発者向けオプションの「ワイヤレス デバッグ」をオンにしてもらい、`adb mdns services` に出る番号（毎回変わる）へ `adb connect` する（この PC は許可済み）。`persist.adb.tcp.port` は root が要り、Lenovo では開発者向けオプションの「root 権限でのデバッグ」がオフなので未設定。`adb root` を試すと接続が切れる。USB は Echo と同じで、約1MB以上を送ると止まる。Echo と2台あるので `ANDROID_SERIAL` を必ず指定する。
- アプリは Echo と同じ APK（32・64ビットの両方入り）。部品は `scripts/build_opus.py arm64-v8a` と `scripts/build_wakeword.py --abi arm64-v8a`（NDK 27.2.12479018、SDK は `.cache/muse-gadget-sdk` に決められた版）。画面は `ui/PanelFrame.kt` が横960のまま約1.33倍にする。縦は480ではなく600になり、背景と部屋は全体に広がり、文字とボタンは480の並びのまま中央に置く（`Stage`）。Echo では480のままで何も変わらない。
- 付けた設定: マイク・位置・Bluetooth の許可、`SYSTEM_ALERT_WINDOW`、通知へのアクセス、ロック画面なし、`wm user-rotation lock 3`（横向き。`lock 1` だと、置いた時に上下が逆になる。再起動しても残る。`monkey` で起動すると固定が外れて縦になるので、`am start -n jp.nuits.echomuse/.ui.MainActivity` で起動する）、時刻は Asia/Tokyo。
- NewPipe 0.29.3（公式 GitHub の APK、2026-12-28）。「優先する開くアクション」は「動画プレイヤー」を「常に」、通知は許可しない。音だけ・動画とも Muse の命令で再生できるのを確認済み。試験で音を消す時は `voice.configure` の volume=0 を使い、`streamVolume:0` を見てから流す（`cmd media_session volume --set` は効かず、夜中に音が出た）。
- マイクとカメラは本体のスイッチで切れる（`dumpsys sensor_privacy` の `state_type=1` が切れている印）。Android 14 以降は、マイクの許可の前にサービスを始めるとアプリが落ちる（`EchoMuseService.start` で待つ）。電源を入れた時も、裏からはマイクのサービスを始められないので、先に画面を開き、`MainActivity` から始める（再起動して自動で始まるのを確認済み）。
- SDK トークンはアカウントに1つで、Echo と同じものを使う。作り直す時は両方に入れ直す。ペアリング名は `MuseGadgetC695E7`。

## リポジトリ
- 場所: `~/ghq/github.com/kakapo-man/echo-muse`
- `origin` = kakapo-man/echo-muse（fork）、`upstream` = nuitsjp/echo-muse。upstream には送らない前提。
- このフォルダでは `~/.gitconfig.kakapo-man`（user = kakapo-man）が自動で効く。gh のアクティブアカウントも kakapo-man。
- `downloads/`（gitignore 対象）: `muse-gadget-sdk`（facebookincubator/muse-gadget-sdk、`--depth 1`）、`lineageos/`（ROM zip）、`apks/`、`echo-backup-20261220/`。

## 開発環境（すべて sudo なしでホーム以下に導入済み）
- JDK 17（Temurin）: `~/.local/opt/jdk-17`
- Android SDK: `~/Android/Sdk`（cmdline-tools/latest, platform-tools, platforms;android-35, build-tools;35.0.0）。
- 環境変数は `~/.bashrc` 末尾にあるが、Claude の Bash（zsh・非対話）では読まれない。毎回 export する:
  `export JAVA_HOME=$HOME/.local/opt/jdk-17 ANDROID_HOME=$HOME/Android/Sdk ANDROID_SDK_ROOT=$HOME/Android/Sdk PATH=$HOME/.local/opt/jdk-17/bin:$HOME/Android/Sdk/platform-tools:$PATH ADB_EMU=0`
- Claude の Bash は zsh なので、`$A` のような変数に入れたコマンドは単語分割されない。`${PIPESTATUS}` ではなく `${pipestatus}`。
- NDK は未導入（同梱の `.so` を使うので不要）。
- WSL の sudo はパスワードが必要。Claude からは実行できず、`!` 経由でも入力できない。sudo が要る時は `cmd.exe /c start wsl.exe -d Ubuntu-26.04 -- bash <スクリプト>` で別ウィンドウを開き、ユーザーにパスワードを入れてもらう。
- WSL から `powershell.exe` / `usbipd.exe` を直接呼べる。管理者が要る操作は `powershell.exe -Command "Start-Process ... -Verb RunAs -Wait"` で UAC を出し、ユーザーに「はい」を押してもらう。

## ビルド・テスト・インストール
```bash
./gradlew testDebugUnitTest assembleDebug    # → app/build/outputs/apk/debug/app-debug.apk
adb -s <EchoのIP>:5555 install -r app/build/outputs/apk/debug/app-debug.apk   # ペアリング情報は消えない
adb shell monkey -p jp.nuits.echomuse -c android.intent.category.LAUNCHER 1    # 入れ直した後に起動
```

## Echo への接続
**普段は Wi-Fi 経由の adb を使う（USB は使わない）。**
```bash
ADB_EMU=0 adb connect 192.168.2.161:5555   # 2026-12-21 時点の IP。変わっていたら Echo の設定画面か、USB 接続で ip -4 addr show wlan0
export ANDROID_SERIAL=192.168.2.161:5555
adb root    # root が要る時。adbd が再起動するので、その後 adb connect し直す
```
- `ADB_EMU=0` は必須。WSL の mirrored ネットワークでは、adb のエミュレーター探索（127.0.0.1:5555）が応答なしで止まり、`adb devices` が返らなくなる。不安定な時は `pkill -x adb; setsid adb -a nodaemon server &` でサーバーを先に起動する。

USB（usbipd-win で WSL に渡す）は、Wi-Fi が使えない時や TWRP・fastboot の時だけ:
- Echo の BUSID は `1-12`。Windows で `usbipd attach --wsl --busid 1-12 --auto-attach` を開いたままにする。
- 機器番号は状態ごとに変わり、それぞれ bind が要る（すべて bind 済み）: 純正 1949:01e1 / fastboot 0bb4:0c01 / TWRP 18d1:4ee2 / LineageOS 1949:0331（USB デバッグ ON で 1949:0338）。
- udev ルール `/etc/udev/rules.d/51-android.rules` に 1949・18d1・0bb4 を登録済み（plugdev）。
- **LineageOS 起動中の USB adb は、約1MB 以上の転送で接続ごと切れる。** 大きいファイルは Wi-Fi で送るか、TWRP で `/cache` に push してから `pm install` する。
- adb は WSL 側だけで使う（Windows 側に adb を入れると Echo を取り合う）。

## Muse 関連
- SDK トークンは Muse アプリと同じアカウントで https://gadgets.muse.ai/settings/sdk-tokens から発行し、`scripts/set-sdk-token.sh mgst_... --open-pairing` で登録（10分間 BLE ペアリング受付）。トークンはファイルやログに残さない。
- 今のトークンは会話の記録に残っているので、動作確認後に再発行して Echo の画面から入れ直し、古いものを無効にするようユーザーに提案済み。
- ペアリング名は `MuseGadget36BB12`。持ち主を変える時は、Muse アプリでこの Echo を削除する（Echo 側が自動で解除する）か、`adb shell pm clear jp.nuits.echomuse`（トークンも消える）。Echo の画面には解除ボタンがない。
- pairing.json は3時間ごとに refresh_token の世代が変わる。別環境へ複製や古いバックアップへの復元をすると再ペアリングが必要。
- 端末の Wi-Fi テザリング（SoftAP）は使わない（電波法・5GHz 制限）。

## LineageOS 化の記録（2026-12-20、やり直す時の参考）
- 純正 Fire OS 6.5.6.3（NS6563/5290）、LK ビルド 2022-01-28 の状態から解除。
- 解除: XDA の解除スレッド（Rortiz2 "[UNLOCK][ROOT][TWRP][UNBRICK] Amazon Echo Show 5 2nd Gen - 2021 (cronos)"）添付の amonet-cronos-v2.0.2.zip。XDA は自動取得すると 403 なので、ユーザーにブラウザで落としてもらった。
- 流れ: Echo を AC 電源につないだまま3ボタン同時押し → `=> FASTBOOT mode` → `fastbrick.sh`（`TERM=xterm` が必要。`TERM=dumb` だと冒頭の `clear` で止まる）→ `YES` → 自動で TWRP が起動。WSL + usbipd でも成功した。
- fastbrick は LK のビルド年が 2026 以上なら何もせず終了する（対策済みの印）。この機種は BROM の USB ダウンロードモードがなく、文鎮化すると復旧できない。LK / Preloader / TZ / TEE は絶対に書き換えない。
- ROM 導入: TWRP で `twrp format data` → `twrp wipe system/cache/data` → zip を push（sha256 確認）→ `twrp install` → もう一度 `twrp format data` → `twrp reboot`。ROM の配布元は https://github.com/amazon-oss/releases （タグ lineage-18.1-cronos-v0.6）。
- 解除後のボタン: 音量下だけ → fastboot、音量上だけ → TWRP、ミュート+音量下（USB 接続必須）→ Preloader USBDL（mtkclient で救出用）。
- Fire OS に戻す: TWRP で Factory Reset → ftvdb.com の純正 update.bin を .zip に改名して Install。
