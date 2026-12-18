# MEMORY（LifeLauncher）

詳しい説明は Obsidian の「LifeLauncher（寿命ホームアプリ）.md」。ここは作業上の学びだけ。

## 学び
- PCにJavaもAndroid Studioも無い。ビルドは GitHub Actions のみ（gradle wrapper は置かず setup-gradle で Gradle 8.9 を使う）
- 構成: AGP 8.5.2 / Kotlin 2.0.20 / Compose BOM 2024.09.00 / compileSdk 34 / minSdk 26 → 初回でビルド成功
- 署名鍵は Python の cryptography で PKCS12 を作った（keytool 不要）。alias=life、鍵とストアのパスワードは同じ
- versionCode は GitHub の run_number。上書き更新に必要
- 「必ず寿命画面から始める」は onStop と HOME の onNewIntent でページを戻して実現
- 非表示はパッケージ名単位。非表示にするとお気に入りからも外れる

## 動作確認（2026-10-07）
- `.github/workflows/e2e.yml`（手動実行）で GitHub 上の仮想スマホ（Pixel 6 / Android 14）に最新APKを入れて43項目を自動確認 → 全PASS
- 実行: `gh workflow run e2e.yml` → 結果は Artifacts の e2e-out（result.txt と操作ごとのスクショ）
- 学び: 表示中アプリの判定は `dumpsys window` の mCurrentFocus だと標準ランチャーと誤判定する。`dumpsys activity activities` の topResumedActivity を使う
- 学び: `adb shell input text` は物理キーボード扱い → キーボード操作モードになり、ページが勝手に移動して誤判定。画面キーボードのキー座標をタップする方式にした
- 学び: Compose の uiautomator ダンプに BasicTextField のプレースホルダーは出ない。入力欄は class=android.widget.EditText で探す
- 修正したバグ: 入力ダイアログを開いたままホームに戻るとダイアログが残った → ページを key(homeSignal) で作り直して解決
- 修正: 199年生まれ等のありえない生年月日・寿命は保存不可にした

## 2026-10-07 追加分の学び
- 見守りは前景サービス＋UsageStatsのイベントを2秒ごとに確認（画面オン中のみ）。裏からホームを出すため1pxの透明オーバーレイを常時置く（Android 15対策）→ API 35で動作確認済み
- e2e: `gh workflow run e2e.yml -f only=scroll -f tag=v1.0.x` でスクロールだけ・Android 15だけの短いテスト（約8分）。全部だと約30分（5分の時間切れ待ちを含む）
- API 34のエミュレーターは長時間テストで途中で落ちることがある（アプリ側の問題ではない）
- uiautomatorのタップは画面上端140px〜下端2150pxを「見えている」範囲にする（狭すぎると⚙を押せない）
- 時刻入力のTimeInputはadb入力で不安定 → 時・分をボタンで選ぶ方式に変更

## 2026-10-07 簡易モード・長押しパネル
- ユーザーのスマホでは「使用状況へのアクセス」が保護で許可できない → 許可なしの簡易モードを追加（このアプリから開いた間だけ計測。ホームに戻ると今回の利用は終了）
- 簡易モードの使えない時間帯は、電話中・ロック画面の「電話をかける」から10分以外は何を開いてもホームに戻す
- 長押しメニューは ModalBottomSheet（丸アイコン＋項目名＋1行の説明）。説明文は1行に収まる長さにする
- `gh workflow run e2e.yml -f only=simple` で簡易モードとパネルの確認（約10分）→ 18/18 合格

## 2026-10-14 新アイコン・お気に入りドラッグ・今日の調子（v1.0.17）
- アイコン: 元画像は `design/icon_source.png`、変換は `design/make_icon.py`（Pillow）。アダプティブアイコンの前景PNGを各解像度で作る。絵は108dp中76dpに置くと丸型マスクでも左上のスマホの絵が欠けない
- 画面は5枚に（4=今日の調子。寿命から指を左→右へスワイプ）。`PAGES` を変えたら e2e.sh の「一周」テストも直す
- お気に入りの並べ替えは reorderable の longPressDraggableHandle。動かさずに離したら onDragStopped でメニューを出す
- 学び: longPressDraggableHandle と clickable を並べると、動かさずに長押し→離したときに clickable も発火してアプリが開く
- 学び: combinedClickable(onLongClick) で受け止めると、長押し後の指の動きまで吸われてドラッグが効かなくなる → clickable のまま「長押し中・離して400ms以内のタップは無視」で解決
- 「今日の調子」は SharedPreferences の "days"（日付→JSON）。AI用の質問文は `buildAiPrompt()`（直近120日・CSV形式＋目標・習慣）
- Better Than Yesterday の元コードは手元・GitHub・Artifactのどこにも無かった（要件だけで作った）
- `gh workflow run e2e.yml -f only=condition` で並べ替えと今日の調子の確認（約8分）→ 21/21 合格
- e2e の学び: LazyColumn の画面外の項目は uiautomator に出ない → 上の項目を押す前に下向きスワイプで先頭に戻す

## 2026-10-16 使用時間・今何してる？・今日のタスク（v1.0.19）
- 画面は6枚に（4=今日のタスク、5=今日の調子）。PAGES を変えたら e2e.sh と condition.sh の「一周」も直す
- スマホ使用時間は UsageStats を使わず、見守りサービスが「画面オン＋ロック解除中」の2秒ごとの tick を足して数える（簡易モードでも動くため）。Guard.screenMs（日付→ms）、30秒ごと＋画面オフ時に保存
- ロック解除の検知は check() 内の wasActive（画面オフ/ロック中→解除の変化）。USER_PRESENT/SCREEN_ON でも check() を即実行
- 「今何してる？」は Guard.askPending の間、MainActivity が AskScreen をページの代わりに出す。他アプリへ逃げたら openLauncher(null,"ask") で戻す（電話中は除く）。前の答えから5分は聞かない
- 今日のタスクは Store.tasks（doneDate 付き）。前日までに完了したものは pruneTasks で消え、未完了は残る（=持ち越し）
- `gh workflow run e2e.yml -f only=tasks`（約15分、5分待ちを含む）→ 24/24 合格
- e2e の学び: 1回目のキーボード表示は遅い → 入力欄タップ後4秒待つ。誕生日未設定の寿命画面は「人生の進捗」ではなく「まずは誕生日と寿命を設定」
- 全体テスト（all）: Android 15 は 67/68（残り1つは待ち画面の撮影タイミング）。Android 34 は途中でエミュレーターが落ちた（adb: device offline、既知）

## 2026-10-19 トップ画面の作り変え・支払額（v1.0.22）
- 理由：寿命画面のデザインが参考アプリの丸写しで公開できないため。残り日数だけ残し、週数・月数・進捗バー・命日は削除。左上の見出しは「寿命」→今日の日付
- 残り日数の下は TopWidgets.kt の部品（motto/screen/tasks/spend）。並びと表示は Store.widgets（"widgets" に カンマ区切り）。「表示する項目を編集」で変更
- 今月の支払額は Spend.kt：NotificationListenerService（PaymentListener）で通知文から金額を読む。支払いの語＋金額があり、受け取り/チャージ/返金/広告の語が無いものだけ。LINE等のチャットアプリは除外。10分以内の同額は1件（アプリ通知とメールの二重計上防止）
- 通知へのアクセスも「制限付き設定」の対象 → 許可できないときは アプリ情報→︙→制限付き設定を許可
- 現在地の表示はユーザーが「後で考える」とした（未実装）
- e2e: `gh workflow run e2e.yml -f only=top`（約10分）→ 20/20。通知は `adb shell cmd notification post -t タイトル tag 本文`、許可は `cmd notification allow_listener PKG/PKG.PaymentListener`
- 全体テスト Android 15 は 66/68。2件は撮影タイミング（「残り5分」のお知らせは撮影画像には出ていた）。Android 34 はまたエミュレーターが途中で落ちた

## 2026-10-20 使用時間の比較を先月比に（v1.0.24）
- 今日の調子の使用時間カード：「前の日より◯分」→「先月より使用時間が平均◯%減っています／増えています」（ConditionPage.kt の MonthCompare）
- 平均は「記録のある日（1分以上）」だけで出す。今日は途中なので、今月のほかの日に記録があれば今日は除く。先月の記録が無いときは案内＋今月の1日平均
- 前月データを仮想スマホに入れる手段が無い（release版は run-as 不可）ので、%表示そのものは e2e で確認できていない。案内文の表示だけ確認
- e2e の学び: インストール直後の最初のスワイプが空振りすることがある → tasks.sh は「今日のタスク」の画面に着くまでスワイプ（to_tasks）。修正後 26/26

## 2026-10-21 選択肢の追加（v1.0.27）
- 今していることに「ジム」「読書」を追加（全13個）。①は4行でまだスクロールなしで見える。`-f only=top` で 22/22

## 2026-10-21〜22 言語対応・選択肢の編集・新しい部品（v1.0.31）
- 画面の文字は全部 res/values*/strings.xml。**元は i18n/base.py（日本語・英語）と i18n/tr_xx.py（各言語）**。直したら `python i18n/build.py` で作り直す（書式 %1$s の数がずれると英語にされて警告が出る）
- 対応：日本語・英語（それ以外の言語の既定）・中国語簡体/繁体・韓国語・スペイン語・フランス語・ドイツ語・ポルトガル語・インドネシア語（フォルダ名は values-in）
- 文字リソースは連続した空白が1つにまとめられる（「今月の支払額  ¥」は「今月の支払額 ¥」になる）
- AI用の質問文は日本語と英語だけ。ほかの言語では英語の質問文の最後に「Please answer in ○○」を足す
- 「今何してる？」の選択肢は Guard.doingOptions / purposeOptions（"@キー" は最初からある選択肢で表示時に訳す）。編集画面は OptionsEditDialog
- ホームの最初の表示は モットー・今日のスマホ・支払額。部品は ALL_WIDGETS（motto/screen/spend/tasks/countdown/weather/habits/steps/yesterday）
- 天気は Open-Meteo（無料・キー不要、位置は小数2桁に丸める）。歩数は TYPE_STEP_COUNTER を GuardService の中で聞く（Steps.kt）
- e2e の学び：仮想スマホは英語なので `cmd locale set-app-locales PKG --locales ja-JP` でアプリだけ日本語にする。すると **キーボード（Gboard）が日本語入力の初期設定画面になり英字を打てない** → 英字を打つ間だけ en-US に切り替える（lang 関数）。また他アプリの名前も日本語（設定・連絡帳）で返る
- e2e の学び：ui.py は y>2150 を画面外とみなすので、画面の下端すれすれのボタン（ダイアログの「閉じる」など）は押せない → 戻るボタンで閉じる

## 2026-10-22 20言語に（v1.0.35）
- 追加：イタリア語・タイ語・アラビア語・ヒンディー語・ベンガル語・ロシア語・ウルドゥー語・トルコ語・ベトナム語・マラーティー語・テルグ語・タミル語（世界の話者数上位20をカバー。広東語は中国語繁体、ナイジェリア・ピジンは英語）
- 新しい言語を足す手順：i18n/tr_xx.py を作る → build.py の LANGS と LOCALE_TAG に足す → `python i18n/build.py`
- 1言語の訳は約20KB（APK 7MB の約0.3%）。直接配るAPKには全言語が入る
- アラビア語・ウルドゥー語は supportsRtl で画面が左右反転（ページのスワイプ方向も逆になる）→ 仮想スマホの撮影で確認済み
- 訳は Claude が作ったもの。公開前に、できればその言語を話す人に見てもらう（特にマラーティー語・テルグ語・タミル語・ベンガル語・ウルドゥー語）
- e2e：`-f only=lang` で9言語に切り替えて撮影（約10分）→ 9/9。全体テスト Android 15 は 67/68（残り1つは撮影タイミング）、Android 14 は仮想スマホが固まり60分で打ち切り（いつもの）
- e2e の学び：`while read ... done <<EOF` の中で adb を呼ぶと、adb が一覧を読み込んでしまいループが1回で終わる → `read <&3` と `done 3<<EOF` にする

## 2026-10-22 名前を Loosen に・使用時間の数え方の修正・朝の「今日の目標」（v1.0.42）
- 表示名は Loosen（app_name と notif_title）。パッケージ名・リポジトリ名・APK のファイル名（LifeLauncher.apk）は変えていない（上書き更新とダウンロードリンクを壊さないため）
- 不具合の原因：制限アプリの使用時間は「待ち画面を通して開いた間」しか数えていなかった → 通知・履歴から開いた Instagram/X は0のまま
- 直し方：Guard.usedMs = max(自前の記録, スマホ本体の使用記録)。本体の記録は Guard.systemUsage()（今日0時からの ACTIVITY_RESUMED〜PAUSED/STOPPED を足す、15秒キャッシュ）。「使用状況へのアクセス」が無いと本体の記録は読めない → 設定に赤字の注意
- 確認用ログ：`adb logcat -s Loosen`（usage events=… limited=pkg:秒）
- 今日の目標：Guard.needGoal()＝ 目標オン・夜のおやすみ時間オン・今は使えない時間ではない・今日の夜の時間が終わった（日付をまたぐなら昨日の曜日）・今日の目標が空。true の間 MainActivity は GoalScreen、GuardService は他アプリから戻す。onUnlock では「今何してる？」より優先
- トップの部品に "goal"（今日の目標）。設定の「使えない時間帯」にオン/オフ（最初はオン）
- e2e：`-f only=count`（5/5）、`-f only=goal`（14/14）。e2e の学び：日本語表示だと時計アプリの名前は「時計」、通知の中身は `dumpsys notification --noredact` でないと見えない

## 2026-10-24 使い方（チュートリアル）（v1.0.44）
- TutorialScreen.kt：7ステップ（ようこそ→寿命→ホームアプリ→お気に入り→使いすぎ防止→トップの情報→使い方）。説明を読みながらその場で設定し、「次へ」で保存
- 自動で出るのは Store.tutorialDone が false かつ誕生日が未設定のとき（＝入れたばかり）。設定の「使い方をもう一度見る」からも開ける
- ホームアプリは RoleManager.createRequestRoleIntent(ROLE_HOME) で直接選ばせる（Android 10+）。isDefaultHome() で設定済みか判定
- 文字は i18n/tutorial.py（KEYS と言語ごとのリスト）。build.py が base.py と合わせて読む
- e2e：`-f only=tutorial`。新しく入れると使い方が出るので、ほかのテストは日本語にした直後に「スキップ」を押す
- e2e の学び：画面の下端（y>2150）にある「次へ」などは ui.py の tap では押せない → `ui.py tapraw` を使う
- 公開に向けて：次は課金（Stripe 希望。Google Play の課金ルールの確認が必要）、その次にセキュリティの相談

## 2026-10-24 課金（Google Play 定期購入）（v1.0.47）
- 版を2つに分けた（productFlavors）：`github`＝com.enakagami.lifelauncher（課金なし、LifeLauncher.apk）、`play`＝com.enakagami.loosen（課金あり、Loosen-play.aab/.apk）。BuildConfig.PAYWALL で切り替え
- Billing.kt：定期購入 `loosen_yearly`（基本プラン yearly 20ドル、特典 free-trial 3日は Play Console 側で設定）。Billing Library 8.0.0。購入後は acknowledge 必須（3日以内にしないと自動返金）
- 未購入（3日の無料期間終了後）は PaywallScreen：購入カード＋普通のアプリ一覧。Loosen の機能（使いすぎ防止・夜のロック・質問・目標）は止まるが、スマホ自体は使える（スマホを使えなくするのは Play のポリシー違反）
- 通信できないときは最後に「購入中」を確認してから7日間は使える
- compileSdk/targetSdk 36（2026-08-31以降の新規アプリは API 36 が必須）。AGP 8.9.1、Gradle 8.11.1
- Play Console の手順は Obsidian「Loosen_GooglePlay公開と課金の手順.md」
- e2e：`-f only=paywall`（10/10）。全体テストは使い方のスキップを set-home-activity の後にしないと止まる。全体（Android 15）67/68 合格

## 2026-10-24 セキュリティ対策（v1.0.53）
- R8 を有効に（isMinifyEnabled + isShrinkResources）。APK 8.5MB → 2.5MB。proguard-rules.pro で Log.d/v/i を消す（count.sh の logcat 表示は出なくなるが合否には使っていない）
- Integrity.kt：署名の指紋（SHA-256）を確認し、違えば Billing.locked。指紋は build.gradle.kts の certSha256()（release.p12 から自動）＋ GitHub 変数 `PLAY_CERT_SHA256`（Play Console「アプリの署名」の値）
- **PLAY_CERT_SHA256 が空なら確認しない**（Play から入れたアプリは Google の鍵で署名されるので、空のまま確認すると全員止まる）
- build.gradle.kts で java.security.* を直接書くと `java` 拡張とぶつかってエラー → 先頭で import する
- リポジトリは Public だった（フォーク0）。非公開化はユーザーが行う。非公開だと Actions は月2000分まで
- e2e：paywall 10/10、top 39/39、全体（Android 15）67/68（残りは既知のタイミング）。1回目は入力抜けで 64/68
- 詳細は Obsidian「Loosen_セキュリティ対策.md」

## 2026-10-25 身体の調子・円グラフ・目標の達成（v1.0.55）
- 「今日の調子」→「身体の調子」（ページ名と最初の点数）。調子がいい日の判定は DayLog.score()＝身体の調子・集中度・気分の平均（睡眠の質は除く）≥7
- DayLog に bedTime（昨夜寝た時刻）・wakeTime（今朝起きた時刻）・bedPhone（寝る前30分のスマホの分数）・alcohol を追加。就寝が12時以降なら前日の夜とみなす。両方入れると睡眠時間を自動計算
- 寝る前のスマホ・使用時間の補完は Guard.unlockedIntervals（UsageEvents 15〜18：画面ON/OFF・ロック表示/解除）。本体の記録は1週間ほどで消えるので、bedPhone は DayLog に保存する
- 今月平均が変わらない件：見守り（GuardService）が止まっていた日は0分→平均から除かれていた。Guard.syncFromSystem() が onResume で直近7日を本体の記録で補う（多い方を採用、10分に1回まで）。今月平均は「今月（昨日まで）」と表示
- トップの「今日のスマホ」をタップ → アプリ別の円グラフ（Guard.systemUsage、1分未満と自分・systemui は除く、上位6＋その他）
- 今日の目標：タップ → 「達成した！」→ Congratulations のお祝い。Guard.goalDone（日付の一覧）。AIの質問文に goal / achieved 列
- AIへの質問文は全20言語に翻訳（i18n/body.py）。%7$s に Locale.getDisplayLanguage(その言語) を入れて「○○語で答えて」
- 最初の色：背景 #FFF7DA（薄黄色）、アクセント #1C2E5C（紺）、明るい背景の文字色も紺 #16213E。見本に「薄黄色」「紺色」を追加（7個×2列）
- i18n：変えたキーは body.py に移し、base.py と tr_xx.py から消した（同じキーが2か所にあると混乱するため）
- e2e：goal 20/20、top 39/39、condition 26/26。condition のお気に入り並べ替えは日本語表示だとアプリ名が「時計」「設定」になり（設定は歯車と同名）失敗していた → 1〜3は英語表示で行う。画面外の確認は `ui.py see`
- e2e（全体）の「ありえない誕生日」系の3件は v1.0.53 から時々出る（バックスペースの入力抜け）。今回の変更とは無関係

## 2026-10-25 支払い通知の読み取りを強化（v1.0.60）
- PayPay が反映されなかった原因（推定）：「PayPay残高で支払いました」の「残高」や「還元」を広告の言葉として弾いていた
- 支払いのアプリ（アプリ名か見出しに PayPay・カード・銀行など）は「残高・還元・チャージ・%」があっても読む。受け取り・返金・最大・以上の・もらえる などはどのアプリでも弾く
- 見出し・長い本文・まとめ表示の各行（android.textLines）・subText・tickerText まで読む。「3円相当」「ポイント」の前の数字は金額にしない
- 切れたら requestRebind（onListenerDisconnected と、ホームを開いたとき）。つながったときに残っている通知も読む。通知キー＋時刻で二重に数えない（prefs "seen"、300件）。重複判定は通知の時刻で10分以内・同額
- e2e top 42/42（PayPay の3パターンを追加）

## 2026-10-25 クローズドテスト用の版（v1.0.62）
- flavor `playtest` を追加：applicationId は play と同じ com.enakagami.loosen、PAYWALL=false。リリースに **Loosen-test.aab** として出る
- 使い分け：内部テスト（自分で課金を試す）＝ Loosen-play.aab、クローズドテスト（12人×14日、全部無料で使ってもらう）＝ Loosen-test.aab、本番＝ Loosen-play.aab
- 同じアプリIDなので、Play に上げるたびに versionCode（＝run_number）が前より大きい必要がある。古い run の AAB を後から上げない
- Loosen-test.aab にも BILLING 権限は入っている（課金ライブラリから）。Play Console で定期購入を作るのに使える
- 課金する個人デベロッパーは住所が全部 Google Play に表示される（公式ヘルプ）。公開前に対策を決める（ユーザーはとても嫌がっている）

## 2026-10-26 待ち画面・夜の画面・使用時間の数え方（v1.0.66）
- 開く前の待ち時間：三つ葉結び → 円に一定の速さで変わる線（GuardUi.kt の LooseningKnot）。**わざと退屈に**：数字（残り秒数）は出さない、動きは小さく、色は薄い（Ink 55%）。面白いと30秒があっという間に過ぎるため（ユーザーの考え）。最初の待ち時間は 30秒（Guard.waitSec の既定）
- 見本は4つ（A 結び目→円 / B ときどき1か所 / C 毛玉 / D 薄い線）を見せて A に決定。B・C は「惜しいが納得感がない」
- 夜のおやすみ時間の画面は、設定の色に関係なく夜空（#0F1730→#1C2E5C、三日月 #F2B84B、文字 #FFF7DA）。「%1$s まではスマホを使えません」は \u0000 で前後に分けて時刻だけ大きく出す（どの言語でも新しい文字が要らない）。その間はステータスバーのアイコンを白に。電話のボタンは下から120dp（下の端だと e2e の tap が届かない）。朝の集中時間は今まで通り
- 「今日のスマホ」と円グラフの数え方を統一：アプリを使っていた時間の合計（UsageEvents の RESUMED→PAUSED、Guard.appTotalMs）。このホーム画面と systemui は数えない。円グラフの「その他」には1分未満のアプリも入れて合計を一致させる。過去7日も syncFromSystem で同じ数え方に置き換え
  - ずれの原因：前は「画面をつけてロック解除していた時間」で数えていた（8時間19分）が、円グラフはアプリの時間（約5時間20分）だった
- e2e：simple.sh・condition.sh のお気に入りは、日本語表示だとアプリ名が「時計」「設定」になる点に注意。トップの部品が増えたのでお気に入りまで2回スクロール
- Python で Kotlin を書き換えるとき "\u0000" のような書き方をすると、本物の NUL 文字が入ってしまった（grep が binary 扱い）。バイトで置き換えて直した

## 2026-10-26 改行・「詳しく」・朝の時間帯の削除・タスクの期限（v1.0.71）
- 改行：MainActivity で ProvideTextStyle に LineBreak(Balanced, Strict, WordBreak.Phrase) を全体に。日本語は文節で、どの言語も行の長さをそろえて折り返す（「す。」だけ次の行、を防ぐ）。Hyphens.Auto は「Non in-serito」のように単語を切るのでやめた
- 長い説明は MoreInfo（Ui.kt）：「詳しく ▾」で開く。st_note・ul_note・tr_note・ai_desc・pie_note・s_home_desc・s_reminder_desc・s_lock_desc・ask_hint・goal_note・limit_desc。支払いの許可の説明と購入画面の解約の注意は、隠すと困るので出したまま
- 設定画面の一番下が画面下のナビゲーションに隠れていた → 最後の余白を120dpに（ダイアログの中では systemBarsPadding が効かない）
- 朝の集中時間はなくした（設定から消し、Guard.activeLock も夜だけ。前にオンにしていた人も読み込み時にオフ）
- 「今日のタスク」→「タスク」。Task に due（ミリ秒）。期限が近い順（Store.sortedTasks：未完了→期限→登録順）。長押しの並べ替えはやめた。追加・編集は日付→時刻の順に選ぶ（最初は明日18:00）。期限切れは赤。ホームの部品は上位3件＋「… ほかN件」
- i18n：tasks.py（page_tasks・w_tasks・task_add・tasks_empty を base/tr から移した、期限と「詳しく」の文字）
- e2e：tasks 28/28（期限の確認を追加）、top 42/42、condition 26/26、lang 9/9、simple 18/18、goal 20/20

## 2026-11-04 使用時間の数え漏れ・今日の言葉・振り返り日記・日めくり（v1.0.73）
- 不具合：ゲーム（MHOutlanders 5時間54分）が「今日のスマホ」に入らず、本体 9時間36分に対しアプリは 2時間32分
  - 原因：Guard.usageBetween がアプリ単位で「RESUMED〜PAUSED/STOPPED」を数えていた。ゲームは 起動画面 PAUSED → 本編 RESUMED → 起動画面 STOPPED の順に記録されるので、最後の STOPPED で本編の分が丸ごと消えていた
  - 直し方：画面（className）ごとに前面を追い、そのアプリの画面が1つでも前面にある間を数える。終わりは PAUSED のみ（STOPPED は見ない）。画面オフ(16)・電源(26/27)で全部止める。0時より6時間前から読み、区間内だけ足す（日またぎで開きっぱなしの分）
- 今日の言葉（部品 "quote"）：Store.quotes（id・text・by・source・note）。毎日の1つは Random(日付の epochDay) で選ぶ＝1日中同じ。タップで全画面 QuoteScreen（詳細・＋新しく追加する・一覧→編集）
- 振り返り日記（部品 "journal"）：Store.journal（日付→JournalEntry 8欄）。書きたい日だけ。1文字ごとに自動保存（画面が消えても残る）。昨日の分も書ける
- 全画面は Journal.kt の FullPanel：systemBarsPadding → imePadding → verticalScroll。保存・完了ボタンは上の見出し（下だとキーボードに隠れる）。見出しは欄の外。LauncherApp の panel で出し、ホームボタンで閉じる
- 前から使っている人にも quote・journal を1回だけトップに足す（prefs "addedQuoteJournal"）。新規の最初の並びは motto,quote,screen,spend,journal
- 日めくり（Tear.kt）：その日に初めて今日の目標（Guard.setDailyGoal）かタスク（Store.addTask）を登録したとき Guard.tearToday() → Guard.tearPending。prefs "tornDay" で1日1回。昨日の残り日数の紙が右上を軸にめくれて落ち、今日の数字が出る（約2.8秒、タップで閉じる）。誕生日未設定なら月の名前＋日付でめくる
- i18n：i18n/journal.py（37キー×20言語）を build.py の extras に追加
- e2e：`-f only=journal`（新規）。ui.py に tapbelow（見出しのすぐ下の入力欄を押す）と focused（入力中の欄の下端）を追加。キーボードの上端は dumpsys window InputMethod の frame から
- トップの部品が2つ増えたので、お気に入りまでのスクロールを condition.sh・simple.sh は3回、e2e.sh は2回に
- e2e の注意：全画面パネルの下のホーム画面の文字も uiautomator に出る（重なっていても消えない）。hasp で調べるとホーム側に当たることがある
- e2e 結果：journal 28/28、tasks 28/28、goal 20/20、condition 26/26（v1.0.73〜74）
- e2e の学び：キーボードが出ている間に画面の下半分でスワイプすると、Gboard のなぞり入力で「to」などが入る → tapbelow のスクロールは上半分（y 600〜1200）で行う
- e2e の学び：dumpsys からキーボードの高さを取る方法はうまくいかなかった（128 が返った）。Pixel 6 の英字キーボードの上端は撮影画像で約1515 → journal.sh の KB_TOP に固定
- e2e の学び：日めくりは約2秒で消える。撮影してから uiautomator で調べると間に合わない → 先に hasp で調べる
- 使用時間の直り具合（ゲーム）は仮想スマホでは試せない（ゲームが無い）。実機で確認してもらう

## 2026-11-06 使用時間の数えすぎ・日記のページ・使い方（v1.0.76）
- 不具合：LINE が実際より長く出る（3時間46分、別の日は21時間）。原因はアプリごとに別々に開始・終了を見ていたこと。終了の記録が抜けると他のアプリを使っている間も増え、画面を消した後に開始の記録が出ると次に画面を消すまで増え続けた（v1.0.73 で STOPPED を終了に使わなくしたことで表面化）
- 直し方：UsageTimeline.kt。一番前のアプリは常に1つ、画面オン＋ロック解除中だけ数える。全アプリの合計は実際の時間を超えない。ゲームの起動画面→本編は画面単位で追うので抜けない
- 単体テスト app/src/test/.../UsageTimelineTest.kt（12件）。build.yml で毎回実行し、失敗したら APK を作らない。実機の順番はここに足す
- 本体の Digital Wellbeing はゲームを少なく出す（本体側の問題で、こちらでは直せない）。比べるときはゲーム以外で
- 日記：トップの部品をやめ、ページに。7枚（4=日記、5=タスク、6=身体の調子）。書く・読む画面は全画面パネル（JournalPanel、panel の値は "edit:日付" か "view:日付"）。j_card_empty は未使用のまま
- 使い方：8ステップ（7=毎日の記録 StepDaily）。文字は i18n/guide.py。**新機能を足したら使い方にも足す**（ユーザーの依頼）
- e2e：journal 31/31、tutorial 25/25、count 5/5、condition 26/26、tasks 28/28。e2e の学び：使い方の最初の数字はキーボード表示が遅くて抜ける → 5秒待つ。テストだけの修正は [skip ci] で APK を作らない

## 2026-11-12 今日の言葉のお気に入り・自分の文の改行・使い方の改行・天気の削除
- 今日の言葉：Quote に fav。毎日のくじはお気に入りを FAV_WEIGHT(=3) 枚入れる。編集画面の上に「今日表示する」（Store.showQuoteToday、prefs "quotePick"="日付:id"、その日だけ）と「☆ お気に入り」（登録済みならその場で保存）。一覧はお気に入りに★
  - お気に入りの切り替えや言葉の追加でくじの枚数が変わると今日の言葉が入れ替わる → saveQuote で今出ている言葉をその日の quotePick に固定してから保存
- 改行の使い分け（ユーザーの指示）：**「句読点で改行」「行をそろえる」はアプリの文言だけ**。ユーザーが書いた文（日記・言葉・タスク・目標・モットー・習慣）と入力欄は Ui.kt の userTextStyle()（LineBreak.Simple＝画面の端まで書いて折り返す）。新しく入力欄やユーザーの文を出す Text を作ったら必ず付ける。日本語以外だとわけがわからなくなるため
- 使い方の日本語は指示どおりの位置に \n（tut1・tut2・tut4、日記の j_intro）。tut5（使いすぎアプリ）は区切らず userTextStyle で自然に折り返す。「毎日を振り返る機能も使えます」は一度24spにしたが、ユーザーの判断で26spに戻した（**文字を小さくしてまで1行にしない**。入らない行は2行に分かれてよい。ようこそ画面の2行目も同じ）。ほかの言語の文言は変えていない
- 天気を削除（Weather.kt、ALL_WIDGETS の weather、INTERNET と位置情報の許可、weather_/wx_ の文字、e2e top.sh）。loosen-site のプライバシーポリシーと紹介ページの「外に出るのは天気用の位置だけ」も直した（改定日 2026-11-12）
- e2e：journal.sh に「2b. お気に入りと今日表示する」を追加

## 2026-11-16 集中タイム・習慣のチェック・表示するページ・AIに渡す期間・目印（v1.0.79）
- 今日の目標の例（goal_hint）を「例：普段と違う道を歩く」に。訳は i18n/focus.py（base・tr_xx からは消した）
- ページの並び：寿命 → アプリ → **習慣 → 目標** → 日記 → タスク → 身体の調子。MainActivity の pageIds(store)。PAGES 定数はやめ、数が変わると key(count) で pager を作り直す
- 表示するページ：Store.hiddenPages（prefs "hiddenPages"）、OPTIONAL_PAGES（habits/goals/journal/tasks）。設定の PagesSection。隠しても中身は消さない
- 習慣のページ：左の丸でチェック、右に「N日連続」。チェックは日付ごとに残る（Store.habitDone）ので 0:00 に自然に外れる。ページは20秒ごとに日付を読み直す
- AIに渡す期間：Store.aiRange（7/30/0=全期間、最初は全期間）。aiDates() で日付を選ぶ。前の takeLast(120) はやめた（記録は最大400日）。ロック解除の答えは今まで通り直近14日
- 集中タイム（Focus.kt）：トップの部品 "focus"（前からの人にも "addedFocus" で1回だけ追加）→ 長さ（15〜180分）と使えるアプリを選んで開始。Guard.focusStart/focusUntil/focusApps/focusLog（400日）。GuardService は電話・設定・使えるアプリ以外をホームに戻す。簡易モードは集中の画面から開いたアプリ（focusOpened）だけ許す
  - 画面は深緑（#0D2620→#1E4A3F、ミント #8FD3B6）。残り時間の輪、使えるアプリのボタン、電話、「長押しで集中をやめる」（2.5秒）。最後まで終わると「おつかれさまでした」（途中でやめたら出さない）
  - 集中中は「今何してる？」を聞かない。AI の質問文に「集中タイムの記録」（日付,開始,終了,分）を足す（ai_focus_section）
  - 見送り（ユーザー判断、頭の片隅に）：指定アプリの使用時間を前日より少なく制限する案
- 「他のアプリの上に重ねて表示されています」の通知：原因は常に置いていた1pxの目印。**ホームを呼び出す直前に置き、5秒後に片づける**（GuardService.openLauncher / dropAnchor、置いてから300ms待って呼ぶ）。e2e で時計アプリが閉じられること・何もしない間は目印が無いことを確認。ただし制限アプリ使用中の残り時間の線（フローティングバー）を出している間は、Android の仕様で通知が出る
- 使い方：毎日の記録に「習慣」「集中タイム」のカード、ページ案内に「表示するページで隠せる」（tut7_pages）
- e2e：`-f only=focus`（新規）33/33、journal 39/39。ui.py に hold（長押しの時間指定）、スクロールは20回まで（設定が長くなった）。設定の SwitchRow は文字を押しても切り替わる

## 2026-11-21 開く前の確認（入力式・算数）・集中中の通知停止・課金オフ（v1.0.80）
- アプリの目的（ユーザーの言葉）：**スマホの使用時間を減らすことではなく、無意識にスマホを触るのを減らして自由な時間を増やし、幸福を感じやすい生活を取り戻す**。機能を足すときはこれを基準にする
- ロック解除時の確認：選択肢（Guard.doingOptions など）と「選択肢を編集」は削除。「今何してますか？」「なぜ開きますか？」を自分の言葉で書く（AskScreen.WriteAsk、100文字まで、userTextStyle）。**「なんとなく」は記録できない**（ask_vague_words＋日本語・英語の言い方を含むと赤い注意が出て押せない）。答えは今まで通り UnlockLog に残り AI に渡る（直近14日）。古い記録の "@idle" などは L10n の opt_ の文字で表示されるので opt_ の文字は消さない
- 算数モード：Guard.askMode（"write"/"math"、prefs "askMode"）。身体の調子の画面のスイッチの下で選ぶ。MathQuiz.make は 8つの形（a×b+c、(a+b)×c、a×b−c÷d など）で答えは 1〜999、割り算は割り切れる。数字は画面のボタンで入れる。3回まちがえると別の問題。解いても記録は残さない（Guard.solvedMath、5分は聞かない）。単体テスト MathQuizTest（5000問）
- 集中中の通知停止：FocusQuiet.kt。Loosen 専用の AutomaticZenRule（電話：誰でも＋2回目の着信、アラームは通す、音・画面の効果は全部止める）を startFocus でオン、stopFocus と GuardService の FocusQuiet.sync（画面オフでも毎回）でオフ。ユーザー自身のおやすみモードの設定は書き換えない。要「おやすみモードへのアクセス」（ACCESS_NOTIFICATION_POLICY）、Android 10 未満は切り替え自体を出さない。Guard.focusQuiet（既定オン）
- 課金：play flavor の PAYWALL を false に（入社先が個人の収入を禁止しているため当面無料）。Billing.kt・PaywallScreen は残す。設定と使い方の最後に「これからについて」（pay_future_title/body）
- 初年度半額の準備：Early.firstSeen（prefs "early"、記録とアプリを入れた日の早いほう）。有料にするときは Play Console で「デベロッパー指定」の特典（1年目10ドル）を作り、firstSeen が有料化の日より前の人だけ offerTag で出す
- 使い方：毎日の記録の先頭に「開く前のひと呼吸」、集中タイムの説明に通知停止。文字は i18n/ask.py（build.py の extras の最後）。ページ名・AI ボタン名は各言語の実際の表記（page_condition・ai_title）にそろえた
- e2e：tasks（書いて答える・なんとなく不可・算数）、top（方式の選択肢）、focus（zen_mode が 1→0、許可は `cmd notification allow_dnd`）、tutorial

## 2026-11-22 おやすみ・集中中のメモ（v1.0.82）／リポジトリ非公開
- Memo.kt：夜の画面（NightLockScreen）と集中の画面（FocusScreen）に ModeMemoField。1文字ごとに保存（prefs "memo_night"/"memo_focus"、1000文字まで）
- その時間が終わってメモがあれば Guard.memoDue() → MainActivity が MemoScreen を出す（集中の「おつかれさまでした」より先）。**「閉じる」でしか消えない**：BackHandler で戻るを無効、背景は押せない、ホームでも残る、GuardService が他のアプリからホームに戻す。閉じるとメモは消える
- 夜のメモは仮想スマホで確認していない（夜の画面を出したまま設定を変えられないため）。集中のメモと同じ部品・同じ判定
- e2e：focus 47/47（メモを書く→やめる→端・戻る・ホーム・他アプリでも残る→閉じるで消える）、tutorial 28/28（カードが増えたので see でスクロール）、tasks 38/38
- 2026-11-22 リポジトリを非公開に。**Actions は月2000分の枠（kunexpo-bot と共有）**。e2e は1本10〜25分なので、変えたところだけ `-f only=` で回す。Releases の APK も GitHub にログインしないと落とせない

## 2026-11-23 習慣の時刻とお知らせ・アプリごとの使えない時間・言葉の入力欄
- 習慣：Item に time（0:00 からの分、null＝決めない）。追加・編集は ItemsPage の HabitDialog（目標は今まで通り TextInputDialog）。行とトップの部品に時刻を出す
- お知らせ：HabitRemind.kt。GuardService.check の先頭（画面オフでも）から呼び、20秒に1回 prefs "habits"/"habitDone" を読む。時刻を過ぎて未チェックなら1日1回（prefs "habitReminded"="日付|id,…"）。登録した時点で過ぎている時刻はその日は鳴らさない（onTimeSet）。チェックするとお知らせを消す。押すと習慣のページ（Intent extra "open_page"、MainActivity で 400ms 待ってからスクロール）
  - POST_NOTIFICATIONS を追加。時刻つきで保存したときだけ許可を聞く（Android 13+）。許可を出すと見守りの常駐通知（IMPORTANCE_MIN）も通知欄の下に見えるようになる
- アプリごとの使えない時間：Guard.appBlocks（prefs guard "appBlocks"={pkg:[開始,終了]}）、毎日・日付またぎ可（LockRange を流用）。アプリ一覧・お気に入りの長押しメニューに BlockItems/BlockChooser（最初は 5:00〜10:00）。GuardService は使用状況モード・簡易モードの両方で "block" でホームに戻し、MainActivity が BlockedDialog を出す。ホームから開こうとしたときも同じ
- 今日の言葉：トップのカード・全画面・入力欄を quoteStyle()（19sp/28、太字斜体、中央、userTextStyle）と同じ横幅（外20dp＋内 QuoteSidePad 22dp）にそろえた。入力欄は BasicTextField＋VisualTransformation（QuoteMarks）で “ ” を付けて見せる（保存する文字には付けない）。**入力と表示で改行位置を同じにする**のがユーザーの依頼
- 文字は i18n/remind.py（build.py の extras の最後）。tut_more_habits・tut_more_quote はここで上書き、使い方の毎日の記録に「アプリごとの使えない時間」のカード
- e2e：focus.sh に習慣の編集の「Time / None」、journal.sh に入力欄の説明を追加。使えない時間は仮想スマホで時刻を合わせにくいので未テスト（実機確認待ち）

- 2026-11-23 リポジトリを公開に戻した（ユーザーの指示：Google Play に公開するまで公開のまま）。公開中は Actions の分数制限なし。APK はログイン不要

## 2026-12-01 単語帳・何分使うか・未来の自分へのメッセージ・上限の延長は明日から・目標を目立たせる・朝の今日のタスク・言葉は18文字
- 算数（MathQuiz）は「簡単すぎる」とのことで削除。askMode は "write"/"flip"/"type"。"math" の人は "write" に戻す
- 単語帳：Guard.cards（prefs guard "vocab"＝[{id,f,b,m}]）、Vocab.kt（pick＝miss が多いほど出やすく、直前の問題は避ける／isCorrect＝NFKC・大小・空白を無視、「/、,」区切りのどれか）。問題が0件なら理由を書く方式で聞く（usesVocab）。めくる＝覚えてた/忘れてた、入力＝正解まで（3回まちがえると答えを見せる）。単体テスト VocabTest
- 何分使うか：Guard.useTimerOn（既定オフ、オンにするとき通知の許可）。答えたあとに 5/10/15/30 → Guard.useUntil。UseTimer.check（GuardService から毎回）で過ぎたらお知らせ。画面を消したら取り消す
- 未来の自分へのメッセージ：Guard.futureMsgs/futureOn（既定オン、未登録なら出ない）。AskScreen と待ち画面（GuardDialog）に1つランダム
- 設定の置き場所：UnlockOptions.kt（方式・単語帳の編集・何分・メッセージ）を「身体の調子」のカードと設定の「スマホを開くとき」（UnlockSection）の両方に出す
- 上限の変更（ユーザーと相談して決定）：**延ばす・外すのは翌日0時から**、短くする・新しく決めるのはすぐ。Guard.pendingLimits（prefs "pendingLimits"={pkg:[分(-1=外す), 日付]}）、applyPendingLimits は rollDay/isLimited から。setLimit は true=すぐ／false=予約。長押しメニューと設定に「明日から◯分」「予約を取り消す」（PendingLine）
- 今日の目標を目立たせる：トップの GoalCard は未達成ならアクセント色。ロック解除時・待ち画面に TodayGoalBanner。"goal" 部品は前からの人にも1回だけ一番上に（"addedGoalTop"）
- 朝の今日のタスク：GoalScreen で目標を決めたとき、Guard.morningTasksOn かつタスクのページを隠していなければ taskStepDay=今日 → MorningTasksScreen（持ち越しのタスク＋追加、「これで1日を始める」か「今日はタスクなし」）。設定の使えない時間帯の欄にスイッチ
- 「タスク」→「今日のタスク」（page_tasks・w_tasks を unlock.py で上書き）。「これからについて」（有料化の予定）は設定・使い方から削除（文字は ask.py に残っている）
- 今日の言葉：QuoteWrap（Journal.kt）で18文字ごとに改行（全角1・半角0.5、英単語は空白で、自分の改行はそのまま）。文字の大きさは画面幅から18文字が入る大きさ（最大19sp）。カード・全画面・入力欄（VisualTransformation）で同じ。単体テスト QuoteWrapTest
- 文字は i18n/unlock.py（build.py の extras の最後）。使い方に「使う時間の上限を変えるとき」のカード
- e2e：tasks（単語帳・メッセージ・何分）、simple（予約）、goal（朝のタスク）、top（方式の選択肢・今日のタスク）、tutorial（有料化の案内なし）

## 2026-12-05 集中のカウントアップ・算数（2桁×2桁）復活・言葉のチェンジ・1日1回の5分延長・寿命を日付で・使い方を短く（v1.0.86）
- 集中タイム：startFocus() は長さなし、focusUntil = OPEN（Long.MAX_VALUE）でやめた時刻が終わり。stopFocus は focusSeen を書かない → 終えると FocusDoneScreen（おつかれさま）。メモがあれば先にメモ。FOCUS_LENGTHS・focusLastMin は削除。前の版の時間指定の集中は until で終わる処理を残した。輪は1時間で1周
- 算数：MathQuiz.NUMBERS＝21〜99で1の位≠0、a≠b、答え441〜9801（入力は4桁まで）。askMode は "write"/"math"、"flip"/"type" の人は "math" に。単体テスト MathQuizTest
- 単語帳・未来の自分へのメッセージは削除（Vocab.kt・VocabTest・UnlockOptions の Vocab/FutureDialog・AskScreen の Flip/TypeAsk/FutureMessage）。**prefs "vocab"/"futureMsgs" は残してある**。復活させるなら a118770 を参照。strings の vocab_*/fm_* も残っている
- 言葉のチェンジ：Store.changeQuoteToday（今の言葉以外を FAV_WEIGHT 付きのくじ→showQuoteToday）。QuoteScreen の「編集」の左、言葉2つ以上のとき
- 5分延長：Guard.EXTRA_MIN=5、prefs "extraDay"/"extraPkg"。remainingMs に足す。GuardDialog の使い切り表示に canExtend() のときボタン → useExtension → onLaunch(5)。1日1回（アプリ問わず）
- 寿命の日付：Store.lifeEnd（prefs "lifeEnd"、null＝年齢）、deathDate()。設定の「日付で決める／年齢で決める」。LifePage は life_until＋lifeDateText（FormatStyle.LONG）。使い方は年齢のまま（lifespan が同じなら lifeEnd を保つ）
- トップの最初の部品：DEFAULT_WIDGETS（motto, goal, screen, spend, quote, focus）。使い方の並び WIDGET_ORDER＝おすすめ→その他、保存もこの順。違うときだけ「おすすめに戻す」（tut6_reset）
- 使い方の文章を全面的に短く（ユーザーの依頼「全体的にもっと分かりやすく簡潔に」）。i18n/dec05.py は言語ごとの辞書 D で書く形（KEYS/L に変換）。build.py の extras の最後
- e2e：focus（長さなし・から集中しています・長押しで終える→メモ→おつかれさま）、tasks（算数2桁×2桁＋何分使う）、journal（2c チェンジ）、tutorial（ほかにもこんな機能）、top（方式は理由/算数）。5分延長は未テスト（実機確認待ち）
- 2026-12-05 loosen-site（紹介サイト）を v1.0.86 に合わせて更新：料金欄を「いまは全部無料」に、開く前は「30秒待つ→なぜ開くかを書く／算数」、5分延長、集中タイムの画面（data-st/data-step 6）を追加。プライバシーポリシーに「通知の送信」「マナーモードの変更」を追加（改定日 2026-12-05）。機能を変えたらサイトとポリシーも合わせる
- 2026-12-05 紹介サイトを https://loosen-app.vercel.app/ に移した（GitHub Pages はユーザー名が見えるため）。更新は loosen-site で vercel deploy --prod --yes

## 2026-12-14 おやすみ時間でも使えるアプリ・カメラはいつでも・使い方が途中で終わる不具合・使い方の文言（v1.0.89）
- 不具合：使い方の「ホームアプリに設定する」→ アプリが作り直され、showTutorial（!tutorialDone && birth==null）が false になって使い方が終わっていた（寿命の画面で birth を保存済みのため）。直し方：Store.tutorialStep（prefs "tutorialStep"、-1＝見ていない）にページを保存し、MainActivity は tutorialStep>=0 なら続きから出す。設定の「もう一度見る」は 0 を保存してから開く
- おやすみ時間でも使えるアプリ（ユーザーと相談して決めた案B）：Guard.nightApps（prefs guard "nightApps"）。**足すとすぐ使える／おやすみ中に足すときは理由（askMode=write）か算数（math）／ゲームは選べない（ApplicationInfo.category==GAME または FLAG_IS_GAME）／外すのはすぐ**。「翌日から」案は飲み会の当日に間に合わないので不採用。15分だけ全部解除する抜け道も不採用
  - UI は NightApps.kt：夜の画面（NightLockScreen、全体をスクロール可に）にカメラ・使えるアプリ・「＋ アプリを足す」・電話。設定の「使えない時間帯」に NightAppsEditor
  - GuardService：使用状況モードは nightAllows で通す。簡易モードは夜の画面から開いたとき Guard.focusOpened を立てて通す（onResume で null）
- カメラはいつでも：cameraPackages()（STILL_IMAGE_CAMERA / IMAGE_CAPTURE に応えるアプリのうち、本体に最初から入っているものだけ。後から入れたアプリは抜け道になるので入れない）を isBlockable から外す → 夜・集中・アプリごとの使えない時間・開く前の質問のどれでも開ける。manifest の queries に2つの intent を追加。集中の画面にもカメラのボタン
- 使い方：文言はユーザー指定（日本語の \n は指定の改行）。全角数字は半角にそろえた。「使いたいものだけ…」（tut_more_body）は表示しない。ほかの機能の並び：開く前→上限→アプリごとの使えない時間→おやすみに使えるアプリ→集中→メモ→習慣→タスク→日めくり→日記→言葉。「集中中」→「集中タイム」は日本語だけ（memo_title_focus・focus_quiet・tut_more_memo*）
- 文字は i18n/dec14ja.py（日本語だけの言い換え）と i18n/dec14.py（20言語）。build.py の extras の最後
- e2e：night.sh を新設（21項目）、focus.sh（カメラのボタン・集中タイムの文言）、tutorial.sh（force-stop しても同じページから続く・日本語に切り替わるまで待つ）
- 実機で確認してほしいこと：ゲームが選べないか（仮想スマホにゲームが無い）、実機のカメラアプリ名がカメラ扱いになるか
- 2026-12-14 loosen-site も v1.0.89 に合わせた：夜の画面の絵に「カメラ・地図・電話」、説明に「電話とカメラはいつでも／夜も使えるアプリを選べる（ゲーム不可）」（日英）。プライバシーポリシーは許可・集めるデータが変わらないので据え置き

## 2026-12-14（2回目）習慣の曜日・トップの虫眼鏡・分かり切った説明文の削除（v1.0.90）
- 習慣の曜日：Item.days（1＝月…7＝日、null＝毎日。保存は habits の JSON に "days"）。**継続日数はやる日だけ数える**（ユーザー：「継続は毎日やることと同義じゃない」。月水金なら1週目3、2週目6）。やらない日は数えない・途切れない、今日がやる日で未チェックでも今日のうちは途切れない、やらない日のチェックは数えない。計算は Habits.kt の habitStreakOf（単体テスト HabitStreakTest）
  - 編集は HabitDialog の曜日の丸（最初は全部＝毎日、0個は保存不可）。トップの習慣カードは今日やる習慣だけ（無ければ habits_none_today）。HabitRemind はやる日だけ
- 虫眼鏡：LifePage の歯車の左。SearchDialog → Intent.ACTION_VIEW で検索URL（Search.kt の SEARCH_ENGINES：Google / Yahoo! JAPAN / Bing / DuckDuckGo）。Store.searchEngine（prefs "searchEngine"）。設定の「検索」で選ぶ。Safari は Android に無いので入れていない
- 説明文の削除（ユーザーの方針：AIっぽい、分かり切ったことは書かない。**新しい説明文を書くときも同じ**）：j_intro・q_same_note は表示しない、habits_reset・j_autosave・tasks_empty・items_empty・mt_sub・math_sub は一部を削った。opt_edit_hint は元から未使用。「また明日」「AIに分析がおすすめ」「目標を決めてからスマホを使いましょう」はユーザーの判断で残す
- 使い方：tut_more_focus・tut_more_habits（曜日の1行は追加）・tut_more_tear をユーザー指定の改行で、「検索」のカードを最後に。文字は i18n/dec14b.py
- e2e：focus.sh（虫眼鏡・Days・「The number on the right」なし）、goal.sh（朝のタスク画面の確認文を「そのまま持ち越しています」に）

## 2026-12-16 今夜だけ遅らせる・夜に使えるアプリは5分ずつ・朝に全部外す（v1.0.91）
- きっかけ：「友人と夜までゲームしたい」など当日わかる楽しい予定への対応。ユーザーと相談して決めたルール：
  - **今夜だけ遅らせる**：設定の「使えない時間帯」の NightDelayRow（NightApps.kt）。**始まる前だけ**、30分ごとに**最大2時間**、**週に1回**（月曜に戻る、決めた日の週で数える）。理由（例：友だちと夜までゲームする）か算数のあと。元に戻すのはすぐできるが回数は戻らない。次の日は元の時刻（Guard.nightDelayDay＝遅らせた回の始まりの日付で覚えるだけ）。prefs guard "nightDelayDay"/"nightDelayMin"/"nightDelayWeek"
  - 案の比較：今夜だけ止める（抜け道になりやすい）・今夜だけゲームも足せる（5分で閉じるのでゲームに不向き）は不採用。ユーザーは「Aに、もうちょい厳しい条件」→ 最大2時間＋週1回を選んだ（「1時間前までに決める」「理由と算数の両方」は選ばなかった）
  - **夜に使えるアプリは開いてから5分**でおやすみの画面へ（Guard.NIGHT_USE_MS、Guard.openNightApp で夜の画面のボタンから開くたびに5分。履歴などから開いても5分を過ぎていれば戻す。バーは残り時間）。カメラ・電話は時間なし。nightUseUntil は保存しない（アプリが作り直されたら0＝厳しい側）
  - **夜に使えるアプリは、おやすみ時間が終わると全部外れる**（ユーザー：毎回すべてクリア、終わったら）。昼に足したら今夜の終わりまで、夜中に足したらその夜の終わりまで。Guard.purgeNightApps を GuardService.check が2秒ごとに呼ぶ。prefs "nightAppsUntil"。前の版で足した人は今の（次の）夜の終わりまで。夜の時刻を変えたら期限を計算し直す
- LockRange に sessionStart / nextStart / endAfter（単体テスト LockRangeTest）。activeLock は遅らせた回の遅らせた分だけ null
- 文字は i18n/dec16.py（20言語、na_desc と tut_more_night を上書き）。使い方の「おやすみ時間に使えるアプリ」に5分・朝に外れる・遅らせるを追記（文言はこちらで作成、ユーザー指定ではない）
- e2e night.sh：1b（夜を2〜4時間後にして算数で30分遅らせる→元に戻す→今週はもう使いました）、5（Chrome をボタンから開いて5分後に戻される→もう一度開ける）。朝に外れるのは e2e では見ていない（単体テストのみ）
- 紹介サイト（日英）に「5分ずつ」「今夜だけ最大2時間遅らせる（週に1回）」を追加して vercel deploy 済み

## 2026-12-19 言葉の分野・色分け・検索／待ち画面が2回出る不具合／おやすみ中は通知を止める（v1.0.92）
- 言葉に分野：Quote.cat（prefs life "quotes" の "cat"）。発言者（by）と分野（cat）を薄い色の名札で表示（今日の言葉の下・一覧）。**色は QuoteTags.PASTELS（白を混ぜた12色、RGB どれも 0xC0 以上）**、名前が最初に出てきた順で決まる（足しても変わらない）。分野は6色ずらして発言者と並ばないように。名札の文字は背景が暗い色でも濃い紺（TAG_INK）
- 編集画面：発言者・分野の欄の下にこれまでの名前の名札（タップで入れる、もう一度で消す）＝書き方と色をそろえるため
- 検索（言葉の一覧の上）：欄＋「すべて／言葉／発言者／分野」。言葉＝本文・出どころ・メモ、すべて＝それ＋発言者・分野。発言者・分野は名札（名前＋件数）で絞り込み。NFKC＋小文字で比べる。単体テスト QuoteTagsTest
- 待ち画面が2回出る不具合（ユーザー報告：Instagram で30秒待って15分を押しても、もう一度待たされる。2回目はアプリ名が com.instagram.android＝ホーム画面が作り直された直後で一覧が未読込）：MainActivity は見守りサービスに最初に呼ばれたときの intent（guard_pkg）を覚えていて、作り直されるたびに古い合図を再生していた。→ GuardService が guard_at（時刻）を付け、handleGuardIntent は「履歴から・5秒より前・もう使える状態（sessionActive かつ残り30秒以上）・block なのに今は開ける」を無視、同じアプリの待ち画面が出ていれば出し直さない。名前は一覧が無くても PackageManager から出す、key が無いときは getLaunchIntentForPackage で開く。**実機確認待ち**
- おやすみ時間中は電話・アラーム以外の通知を止める（ユーザーの依頼）：FocusQuiet に夜用の自動ルール（prefs quiet "nightRule"/"nightOn"、名前 night_quiet_rule）。GuardService の2秒ごとの FocusQuiet.sync で Guard.activeLock()!=null なら on、外れたら off（今夜だけ遅らせた分も activeLock に従う）。Guard.nightQuiet（既定オン）、設定の「使えない時間帯」にスイッチ＋許可が無ければ「許可する」。許可は集中タイムと同じ「おやすみモードへのアクセス」
- 文字は i18n/dec19.py（20言語、tut_more_quote と tut_more_night を上書き）。使い方の言葉のカードに色分け・検索、おやすみのカードに通知の1行（文言はこちらで作成）
- e2e：journal.sh 2d（名札・分野の名札から入力・分野/発言者/単語で検索）、night.sh（スイッチと許可の案内、`cmd notification allow_dnd` のあと夜に入ると zen_mode≠0）
