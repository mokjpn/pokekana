# ポケかな ｜ Pokekana

**[0.4.3-rc5 をダウンロード](https://github.com/mokjpn/pokekana/releases/tag/v0.4.3-rc5)**　[Android 用 APK](https://github.com/mokjpn/pokekana/releases/download/v0.4.3-rc5/pokekana-0.4.3-rc5.apk) ・ [4 機種の BASIC 転送キット](https://github.com/mokjpn/pokekana/releases/download/v0.4.3-rc5/pokekana-0.4.3-rc5-basic-kit.zip) ・ [初回の接続と転送](docs/START.md) ・ [変更点](CHANGELOG.md)

**ポケコンのキーで質問し、4 行の画面で質問と回答を読み返すための Android アプリと BASIC プログラムです。** スマートフォンが USB 通信、カナの整形、ページ分割、会話の保存、任意の AI 接続を担当します。

<img src="docs/vx4-preview.png" align="right" width="238" alt="Android 上の VX-4 用プレビュー。架空の質問と回答を 32 桁 4 行で表示した例">

### 初めて使うとき

［データの扱い］を確認し、納得できた場合に［同意して始める］を押します。[同じ通知と利用の止め方](PRIVACY.md) はアプリの［使い方］からも読めます。**ログインは任意**です。

1. Android 8.0 以降で「ポケかな 接続」を使います。上の署名済み APK と BASIC キットをダウンロードし、[検証値](https://github.com/mokjpn/pokekana/releases/tag/v0.4.3-rc5) と [導入手順](docs/BUILD.md) を確認してください。自分でビルドすることもできます。**更新には従来と同じ署名が必要です。既存アプリは削除しないでください。**
2. 初回の通知に同意した後、機種を選び［デモを試す］→［次ページ］→［前ページ］で表示を確認します。ログインも USB 機器も不要です。
3. [転送キット](docs/PACKAGE.md) の `LOAD/` から自分の機種のファイルを使います。[初回の接続・転送ガイド](docs/START.md) で端子を照合し、**プログラムと変数を退避してから** PC 経由で転送します。
4. 変換器の USB 側を Android に移します。まず AI オフで `ABC123` を往復させ、`ｶﾞﾊﾟ`、長文の `TEST` の順に試します。

[対話とキー操作](docs/USAGE.md) · [困ったとき](docs/USAGE.md#5-困ったとき) · [デモの撮り方](docs/DEMO.md)

<br clear="right">

## 対応する 4 機種

**Unihertz Jelly Star と CASIO VX-4 で rc5 の USB 接続と AI 回答の表示を確認しました。** Galaxy Note10+ では同じ APK で上書き更新と起動を確認しました。表は以前の版を含む実機の記録です。[版ごとの確認範囲](docs/TESTING.md)

| 機種と手順 | BASIC | 実際に使った接続 | 対話時 | 実機で確認したこと |
| --- | --- | --- | --- | --- |
| [CASIO PB-1000](terminal/README.md) | [PB2](terminal/PB2.BAS) | FA-7、25 ピンクロス、USB–RS-232C | 32×4、2400 bps | カナ、ページ、履歴、AI 対話と文脈の継続 |
| [CASIO AI-1000 ＋ OM-53B](terminal/README.md) | [AI2](terminal/AI2.BAS) | 同じ FA-7 一式 | 32×4、2400 bps | カナ、ページ、履歴、PB-1000 の会話を引き継いだ AI 対話 |
| [SHARP PC-E500 国内版](docs/E500.md) | [E5](terminal/E5.BAS) | UUFT CMT、SHARP 15 ピン | 40×4、1200 bps | LOAD、双方向通信、AI 対話。FTDI は RTS オン固定 |
| [CASIO VX-4](docs/VX4.md) | [VX4](terminal/VX4.BAS) | UUFT CMT、CASIO 側面 30 ピン | 32×4、2400 bps | 標準 RAM での LOAD、ガパ表示、双方向通信、AI 対話。修正した終了処理は未確認 |

**BASIC 転送は全機種 300 bps**、表の速度は `RUN` 後です。いずれも 8N1、CRLF。対話は USB ホスト対応の Android とカナ仮表を使います。[UUFT CMT 提供元の説明書](https://drive.google.com/file/d/1s_TBcWf-MCOMUlZxl-wkdAmef3ZD3ybR/view) ・ [短縮リンク](https://tinyurl.com/uuftcmt)

対象は表の 4 機種と構成に限ります。AI-1000 の標準 LISP、PC-E500 海外仕様、VX-4 の 3 ピン、他機種、USB メモリーや CMT 音声での対話は対象外です。他の 3 機種は以前の版での確認です。

## USB で AI を使うとき

- Android に PIN・パターン・パスワードのいずれかを設定してください。USB の使用許可に続き、［AI で開始］で接続ごとに本人確認します。画面ロック未設定でもエコーと手動対話は使えます。
- **［送信上限］の初期値は 1 回です。** 続けて質問するときは［AI 接続］で必要な回数を選びます。前のやり取りを踏まえてほしい場合は［同じ会話・入力元の AI 履歴も送る］を別にオンにします。
- 1 問の後に `ERR 09` が出たら、Android の「受付終了」を確認します。前の回答は `3` で読めます。[同じ会話で続ける手順](docs/USAGE.md#5-困ったとき)

## 0.4.3-rc5 で変わったこと

- 普段使う機種、USB・AI の開始と停止、現在の状態、質問と回答をまとめました。表示や通信の細かな設定、診断は必要なときに開けます。
- 接続中はポケコンで送信を確定します。USB 切断、画面ロック、アプリを離れたとき、新しい質問が 15 分ないときに許可を解除します。
- プランを使えるかどうか、利用上限、再ログインの必要性を分けて案内します。同じ端末で別のワークスペースを使うときは、登録を選んで認証すると会話も切り替わります。

## 文字とキー操作

- モデルに表示桁数、使える文字、カタカナの読み、記号、長さを先に伝えます。漢字などが混ざったときは、スマホに保存した回答からポケコン用の表示を作ります。読みの不確かな文字などは `?` とし、スマホの［全文を見る］で保存本文を読めます。[変換と省略の範囲](docs/USAGE.md#カタカナで読みづらいとき)
- 旧設定が対象外の機種なら USB を開く前に選び直します。会話はそのまま残ります。rc3 からは BASIC の再転送は不要です。更新後は同じ会話を選び、USB を開始して `RUN` → `3` で表示を更新します。
- `1` で質問、入力後に確認して `1` で送信。`WAIT` 中は `5`。`4`・`6` で前後の対話、`2`・`8` で次・前ページへ進みます。VX-4 は 2 ページ、ほかの 3 機種は 3 ページを本体で再表示できます。古い PB2・AI2 で履歴の端でもページ位置を保つには [375 行の追記](terminal/README.md) を参照してください。

## AI とデータの扱い

［手動で対話］なら外部へ質問を送らずに使えます。AI は **Continue with ChatGPT**（表示がなければ［AI 接続］から）で本人がサインインし、利用できるモデルと上限を選びます。API キーや自前の中継サーバーは不要です。[OpenAI 公式のプラン利用](https://developers.openai.com/siwc/token-sharing-open-source) は対象の Responses API 推論に限られ、利用枠やクレジットを消費することがあります。

**Free で使えるか**　[公式ヘルプ](https://help.openai.com/en/articles/20001542-using-your-chatgpt-plan-in-other-apps-and-sites) は、対応するオープンソースツールを全 ChatGPT ユーザーが利用できると案内しています。[開発者向けの導入例](https://developers.openai.com/siwc/quickstart) には Plus・Pro の記載があります。ポケかなの実機で AI 回答を確認したのは従来版と Pro の組み合わせです。**Free を含む他プランは未検証**です。利用可否とモデルは、選んだアカウント・ワークスペースの許可、ポリシー、モデル一覧、利用上限で決まります。

「ポケかな 接続」は独立した非公式アプリです。Sign in with ChatGPT（SIWC）の利用に開発者への支払いや有料版への変更は要りません。**本人が管理する端末で、ご自身の質問にだけ**使ってください。[利用条件](NOTICE.md#openai-との接続と商標) と [公開前の確認事項](docs/RELEASE.md#siwc-の確認) を参照してください。

会話はポケかなで作成します。既存の ChatGPT のスレッドやアカウントの文脈にはアクセスできません。履歴送信と Web 検索は初期状態でオフです。送信上限は最大 100 回。履歴を有効にすると、同じ会話・入力元の直近 4～100 往復のうち送信サイズに収まる分を使います。検索を実行したときだけ本文と出典の対応を検証します。回答を確認できなくても自動で再送しません。

シリアル線は暗号化されません。AI オフでも、選んだ会話の USB 側の記録を接続機器から読めます。試験は新規の会話と信頼できる機器で始めてください。

[プライバシー](PRIVACY.md) · [セキュリティ](SECURITY.md) · [通信仕様 K2](docs/K2.md) · [試験方法](docs/TESTING.md) · [配布用キットの作り方](docs/PACKAGE.md) · [公開前チェック](docs/RELEASE.md)

## ライセンス

自作部分は [MIT License](LICENSE) © 2026 mokjpn。外部ライブラリの条件と各社の商標は [NOTICE.md](NOTICE.md) を参照してください。CASIO、SHARP、OpenAI が提供・保証する製品ではありません。
