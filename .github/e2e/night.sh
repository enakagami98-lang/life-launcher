#!/bin/bash
# 夜のおやすみ時間でも使えるアプリ・いつでも開けるカメラの確認（2026-12-14）
# - 設定に「おやすみ時間でも使えるアプリ」の欄がある
# - おやすみ時間の画面に「カメラ」「＋ アプリを足す」「電話をかける」
# - カメラは開ける。時計（リストに無いアプリ）は閉じられる
# - おやすみ中に足すときは理由を書く → 足すとすぐ開ける。ホームに戻っても、もう一度開いても閉じられない
# 2026-12-16 追加
# - 今夜だけ遅らせる：始まる前なら30分ごとに最大2時間（算数を解く）→「今夜は◯から」→ 元に戻すと「今週はもう使いました」
# - 使えるアプリも開いてから5分でおやすみの画面に戻る。夜の画面のボタンからもう一度開くとまた使える
# （おやすみ時間が終わると全部外れるのは単体テスト LockRangeTest で確認）
PKG=com.enakagami.lifelauncher
OUT=e2e-out; mkdir -p $OUT; R=$OUT/result.txt; : > $R
UI="python3 .github/e2e/ui.py"
N=0
log() { echo "$*" | tee -a $R; }
top() { adb shell dumpsys activity activities | grep -m1 topResumedActivity | grep -o '[a-z0-9.]*/[A-Za-z0-9.]*' | head -1; }
snap() { N=$((N+1)); f=$(printf "%02d_%s" $N "$1"); adb exec-out screencap -p > $OUT/$f.png; log "   [撮影 $f] 表示中アプリ=$(top)"; }
declare -A K=( [q]="60 1720" [w]="164 1720" [e]="272 1720" [r]="380 1720" [t]="488 1720" [y]="596 1720" [u]="704 1720" [i]="812 1720" [o]="920 1720" [p]="1028 1720"
  [a]="112 1868" [s]="220 1868" [d]="328 1868" [f]="432 1868" [g]="540 1868" [h]="648 1868" [j]="756 1868" [k]="864 1868" [l]="968 1868"
  [z]="220 2024" [x]="328 2024" [c]="432 2024" [v]="540 2024" [b]="648 2024" [n]="756 2024" [m]="860 2024" )
softword() { w=$1; for ((i=0;i<${#w};i++)); do adb shell input tap ${K[${w:$i:1}]}; sleep 1; done; }
key() { adb shell input keyevent "$@"; sleep 2; }
ok() { log "PASS | $1"; }
ng() { log "FAIL | $1"; }
expect_app() { sleep 1; t=$(top); if echo "$t" | grep -q "$2"; then ok "$1 ($t)"; else ng "$1 ($t)"; fi; }
expect_not_app() { sleep 1; t=$(top); if echo "$t" | grep -q "$2"; then ng "$1 ($t)"; else ok "$1 ($t)"; fi; }
expect_text() { if $UI hasp "$2" >/dev/null; then ok "$1 「$2」あり"; else ng "$1 「$2」なし / 画面の文字: $($UI texts | paste -sd' ' | cut -c1-200)"; fi; }
expect_exact() { if $UI has "$2" >/dev/null; then ok "$1 「$2」あり"; else ng "$1 「$2」なし / 画面の文字: $($UI texts | paste -sd' ' | cut -c1-200)"; fi; }
expect_no_text() { if $UI hasp "$2" >/dev/null; then ng "$1 「$2」が出ている"; else ok "$1 「$2」なし"; fi; }
lang() { adb shell cmd locale set-app-locales $PKG --locales $1 >/dev/null 2>&1; sleep 3; adb shell input keyevent KEYCODE_HOME; sleep 3; }
clock() { adb shell am start -n com.google.android.deskclock/com.android.deskclock.DeskClock >/dev/null 2>&1 || adb shell monkey -p com.google.android.deskclock 1 >/dev/null 2>&1; sleep 6; }

adb install -r LifeLauncher.apk >/dev/null && log "インストール成功"
adb shell cmd locale set-app-locales $PKG --locales ja-JP >/dev/null 2>&1
adb shell cmd package set-home-activity $PKG/.MainActivity >/dev/null
sleep 3; key KEYCODE_HOME; sleep 3; bash .github/e2e/skip_tutorial.sh
adb shell appops set $PKG GET_USAGE_STATS allow
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
key KEYCODE_HOME; sleep 3
log "   カメラのアプリ: $(adb shell cmd package query-activities -a android.media.action.STILL_IMAGE_CAMERA | grep -m1 packageName | tr -d ' ')"

log "== 1. 設定に「おやすみ時間でも使えるアプリ」の欄"
$UI tap "設定" >/dev/null; sleep 2
$UI see "おやすみ時間でも使えるアプリ" >/dev/null; snap settings
expect_text "欄の見出し" "おやすみ時間でも使えるアプリ"
expect_text "最初は電話とカメラだけ" "電話とカメラのほかに使えるアプリはありません"
expect_text "ゲームは選べない説明" "ゲームは選べません"
$UI see "おやすみ時間中は電話以外の通知を止める" >/dev/null
expect_text "通知を止めるスイッチ（2026-12-19）" "おやすみ時間中は電話以外の通知を止める"
expect_text "許可が無いときの案内" "おやすみモードへのアクセス"
adb shell cmd notification allow_dnd $PKG >/dev/null 2>&1; sleep 1
log "   おやすみ前の zen_mode=$(adb shell settings get global zen_mode | tr -d '\r')"

log "== 1b. 今夜だけ遅らせる（夜を2時間後〜4時間後にして（テスト中に始まらないよう）、算数を解いて30分遅らせる）"
H=$(adb shell date +%H | sed "s/[^0-9]//g"); S=$(printf "%02d" $(( (10#$H + 2) % 24 ))); E=$(printf "%02d" $(( (10#$H + 4) % 24 )))
log "   端末の時刻 $(adb shell date +%H:%M | sed "s/[^0-9:]//g") → 夜を ${S}:00〜${E}:00 にする"
$UI tap "23:00" >/dev/null; sleep 2
$UI tap "$((10#$S))時" >/dev/null; $UI tap "00分" >/dev/null; sleep 1
$UI tap "決定" >/dev/null; sleep 1
$UI tap "06:00" >/dev/null; sleep 2
$UI tap "$((10#$E))時" >/dev/null; $UI tap "00分" >/dev/null; sleep 1
$UI tap "決定" >/dev/null; sleep 1
expect_text "開始時刻" "${S}:00"; expect_text "終了時刻" "${E}:00"
$UI tap "夜をオンにする" >/dev/null; sleep 3
# 設定の「夜のおやすみ時間が終わったら…」に部分一致しないよう、夜の画面の見出しは完全一致で見る（2026-12-19）
if $UI has "夜のおやすみ時間" >/dev/null; then ng "まだ始まっていないのに夜の画面"; else ok "まだ始まっていない"; fi
$UI see "算数を解く" >/dev/null; $UI tap "算数を解く" >/dev/null; sleep 1
$UI see "今夜だけ遅らせる" >/dev/null; snap delay_row
expect_text "遅らせる欄" "今夜だけ遅らせる"
expect_text "遅らせる条件" "最大2時間・週に1回まで"
$UI tap "今夜だけ遅らせる" >/dev/null; sleep 2; snap delay_pick
expect_text "時刻を選ぶ" "今夜は何時からにしますか？"
expect_exact "30分後" "${S}:30"
expect_exact "2時間後" "$(printf "%02d" $(( (10#$S + 2) % 24 ))):00"
expect_no_text "2時間30分後は無い" "$(printf "%02d" $(( (10#$S + 2) % 24 ))):30"
$UI tap "${S}:30" >/dev/null; sleep 2; snap delay_math
Q=$($UI texts | python3 -c "import sys; print(next((t[:-4] for t in sys.stdin.read().strip().split(' | ') if t.endswith(' = ?')), ''))")
ANS=$(python3 -c "import sys; print(eval(sys.argv[1].replace('×','*')))" "$Q")
log "   問題: $Q = $ANS"
$UI tapclass android.widget.EditText >/dev/null; sleep 2; adb shell input text "$ANS"; sleep 1; key KEYCODE_BACK
$UI tap "遅らせる" >/dev/null; sleep 2; snap delayed
expect_text "遅らせた時刻" "今夜は ${S}:30 から"
expect_exact "元に戻すボタン" "元に戻す"
$UI tap "元に戻す" >/dev/null; sleep 2; snap delay_undone
expect_text "週に1回" "今週はもう使いました"
expect_no_text "遅らせた時刻は消える" "今夜は ${S}:30 から"
$UI see "理由を書く" >/dev/null; $UI tap "理由を書く" >/dev/null; sleep 1

log "== 2. 今の時刻を含む夜の時間にする（始まりを ${H}:00 に）"
$UI see "${S}:00" >/dev/null; $UI tap "${S}:00" >/dev/null; sleep 2
$UI tap "$((10#$H))時" >/dev/null; $UI tap "00分" >/dev/null; sleep 1
$UI tap "決定" >/dev/null; sleep 3; snap locked
expect_text "ロック画面が出る" "夜のおやすみ時間"
expect_exact "カメラのボタン" "カメラ"
expect_text "アプリを足すボタン" "アプリを足す"
expect_exact "電話のボタン" "電話をかける"
sleep 4; Z=$(adb shell settings get global zen_mode | tr -d '\r')
if [ "$Z" != "0" ]; then ok "おやすみ時間に入ると通知が止まる（zen_mode=$Z）"; else ng "おやすみ時間なのに通知が止まっていない（zen_mode=0）"; fi
log "   $(adb shell dumpsys notification | grep -m1 -o 'Loosen おやすみ時間[^,]*' )"

log "== 3. カメラは開ける・リストに無いアプリは閉じられる"
$UI tap "カメラ" >/dev/null; sleep 8; snap camera
expect_not_app "カメラが開く（ホームに戻されない）" $PKG
sleep 6; expect_not_app "しばらくたってもカメラのまま" $PKG
key KEYCODE_HOME
clock; snap clock_blocked
expect_app "時計アプリは閉じられる" $PKG

log "== 4. おやすみ中に Chrome を足す（理由を書く。英字を打つので英語表示で）"
lang en-US; snap locked_en
expect_text "英語のロック画面" "Night rest time"
expect_exact "英語のカメラ" "Camera"
$UI tapp "Add an app" >/dev/null; sleep 2; snap add_dialog
expect_text "アプリの一覧" "Chrome"
$UI tap "Chrome" >/dev/null; sleep 2; snap why
expect_text "理由を聞かれる" "Why do you need this app now?"
$UI tapclass android.widget.EditText >/dev/null; sleep 4; softword taxi; sleep 1; key KEYCODE_BACK
$UI tap "Add and open" >/dev/null; sleep 8; snap chrome_opened
expect_app "足すとすぐ Chrome が開く" com.android.chrome
sleep 6; expect_app "しばらくたっても Chrome のまま" com.android.chrome
key KEYCODE_HOME; snap back_home
expect_exact "ロック画面にChromeのボタン" "Chrome"
adb shell monkey -p com.android.chrome 1 >/dev/null 2>&1; sleep 8; snap chrome_again
expect_app "ホーム以外から開いても Chrome は使える" com.android.chrome
key KEYCODE_HOME
clock; expect_app "時計アプリはやはり閉じられる" $PKG

log "== 5. 使えるアプリも、夜の画面のボタンから開いて5分たつと戻される"
$UI tap "Chrome" >/dev/null; sleep 8; snap chrome_button
expect_app "ボタンから Chrome が開く" com.android.chrome
log "   (5分待つ)"; sleep 300; snap after_5min
expect_app "5分たつとおやすみの画面に戻る" $PKG
expect_text "おやすみの画面" "Night rest time"
$UI tap "Chrome" >/dev/null; sleep 8
expect_app "ボタンからもう一度開くとまた使える" com.android.chrome
key KEYCODE_HOME

log "== 結果: PASS $(grep -c '^PASS' $R) / FAIL $(grep -c '^FAIL' $R)"
