# ライセンスと外部サービス

## 自作部分

Android アプリ、PB2.BAS、AI2.BAS、E5.BAS、VX4.BAS、転送ツール、テスト、説明書の自作部分は [MIT License](LICENSE) で提供します。著作権表示と許諾文を残してください。再配布時は以下の外部ライブラリの条件も個別に確認してください。

### 配布物ごとの表示

- ソースと BASIC 転送キットは `Copyright (c) 2026 mokjpn` を含む `LICENSE` を保持します。改変、再配布、商用利用の際も自作部分には同じ MIT の著作権表示と許諾文を残します。
- Android APK では `assets/pokekana-MIT.txt` に自作部分の許諾文を入れ、下記 USB ライブラリの MIT、追加クレジット、Apache-2.0 の全文を一緒に格納します。プライバシー通知は `assets/PRIVACY.md` に収録します。ライセンスはアプリの［使い方］→［ライセンス］から確認できます。署名済み APK を配布する場合もこれらを保持します。
- 転送キットは APK の有無にかかわらずライセンス資料も含みます。BASIC 単体の実行に USB ライブラリや Android SDK は不要です。

## 依存関係

| 対象 | 用途と条件 |
| --- | --- |
| [usb-serial-for-android 3.9.0](https://github.com/mik3y/usb-serial-for-android/tree/3.9.0) | APK に組み込む USB 通信ライブラリ。配布元の [MIT License](app/src/main/assets/usb-serial-MIT.txt) と [追加クレジット](app/src/main/assets/usb-serial-NOTICE.txt) を同梱します |
| [HexDump.java](https://github.com/mik3y/usb-serial-for-android/blob/3.9.0/usbSerialForAndroid/src/main/java/com/hoho/android/usbserial/util/HexDump.java) | 上記ライブラリに含まれる Android Open Source Project 由来のクラス。Copyright (C) 2006 The Android Open Source Project。[Apache License 2.0](app/src/main/assets/Apache-2.0.txt) を APK に同梱します |
| [android-json 0.0.20131108.vaadin1](https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.pom) | Apache-2.0。ホスト PC のテスト専用。Android 版は OS の `org.json` を使います |
| [Robolectric 4.16.1](https://github.com/robolectric/robolectric)・[JUnit 4.13.2](https://github.com/junit-team/junit4) | Android 画面の模擬試験用。順に MIT・EPL-1.0。テストランタイム、Android の試験用 JAR、推移的な依存物は再配布しません |
| [libusb 1.0](https://github.com/libusb/libusb) | 転送ツールをビルドする PC 側で使用します。[LGPL-2.1-or-later](https://github.com/libusb/libusb/blob/master/COPYING)。ライブラリ本体やリンク済みバイナリの配布は行いません |

### Android の USB 通信

USB ライブラリの [上流の MIT 本文](https://github.com/mik3y/usb-serial-for-android/blob/3.9.0/LICENSE.txt) を転載しています。改変して再配布するときは MIT の表示を保持し、Apache-2.0 が適用される部分は第 4 条に従い、ライセンスの写し、該当する表示、変更ファイルの明示、上流 NOTICE がある場合の該当事項を確認します。3.9.0 の配布元ソースで独立した NOTICE は見つからず、ここでは各ドライバーと HexDump のヘッダーにあるクレジットを別途まとめています。

- FT232R 搭載機の通信には上記ライブラリの [Java 製 FtdiSerialDriver](https://github.com/mik3y/usb-serial-for-android/blob/3.9.0/usbSerialForAndroid/src/main/java/com/hoho/android/usbserial/driver/FtdiSerialDriver.java) を使用します。FTDI の D2XX・VCP、Prolific の純正ドライバー、各社のインストーラーは配布しません。PC 側のドライバーが必要な場合は利用者が各提供元の条件に従います。
- `tools/direct-build.sh` は照合済み AAR の `classes.jar` を DEX に組み込みます。上流のサンプル、テスト、AndroidX のクラス、AAR 本体、ホスト試験用 JAR は今回の APK に含みません。Android SDK、JDK、コンパイラ、試験環境も配布物に含みません。各ツールの入手・使用には各提供元の条件が適用されます。

### PC での転送

転送ツールは USB の機器情報・制御要求の確認に [Linux の PL2303 ドライバー](https://github.com/torvalds/linux/blob/master/drivers/usb/serial/pl2303.c) と [ProlificSerialDriver](https://github.com/mik3y/usb-serial-for-android/blob/3.9.0/usbSerialForAndroid/src/main/java/com/hoho/android/usbserial/driver/ProlificSerialDriver.java) を参照しています。カーネルのドライバーは同梱・リンクしていません。C ソースから作った実行ファイルや libusb 自体を再配布する場合は、使用した版とリンク形態に応じた許諾表示、対応ソースの提供、再リンク等の条件を別途確認してください。今回の配布範囲は自作ツールのソースまでです。

## 機器の資料

[UUFT CMT Manual 01.pdf](https://drive.google.com/file/d/1s_TBcWf-MCOMUlZxl-wkdAmef3ZD3ybR/view) （[同じ資料の短縮リンク](https://tinyurl.com/uuftcmt)）など、記載した資料の著作権は各権利者に帰属します。接続説明は実機の観測と資料の要約です。元の PDF、図面、ROM・ファームウェア、メーカーのプログラム・ロゴ、実機写真は配布しません。操作例の画像は自作アプリを架空のデータで表示したものです。BASIC プログラム、転送用データ、アプリの自作部分には上記の MIT ライセンスが適用されます。

## OpenAI との接続と商標

「ポケかな 接続」は利用者自身の Android 端末で動作する非公式のオープンソースクライアントです。**Sign in with ChatGPT（SIWC）の利用に、開発者への支払いや有料版への変更は不要です。** 対象の ChatGPT プラン、利用枠またはクレジットが必要です。モデルや検索はアカウント・ワークスペースの許可にもよります。既存の ChatGPT スレッドやアカウントの文脈にはアクセスしません。

利用者は自分の端末でサインインし、自分が許可したこのアプリの質問に限って対象の Responses API 推論を使います。プランやトークンの共用・販売、他人の依頼の処理、制限回避のためのアカウント切替、他のツール向けの汎用 API 中継には使えません。クライアント ID、ホスト識別子、トークン、署名鍵を他の利用者に配布しません。初回起動時に [プライバシー通知](PRIVACY.md) を確認してください。

自作部分の MIT は、SIWC 自体の再許諾、OpenAI のサービス利用権や商標の使用許可を与えません。rc5 のビルドは公開仕様に沿う Java 実装を使い、依存物に OpenAI の Devkit は含みません。[Devkit ライセンス v1.0](https://github.com/openai/sign-in-with-chatgpt-devkit/blob/main/LICENSE) は対象コード・文書とその改変物を非商用目的に限定し、独立に書いたソフトウェアがインターフェースを利用するだけでは改変物にならないと定めています。無償提供だけで非商用とは判定できません。Devkit 由来のファイルや記述を取り込む場合は、再配布の可否と条件を改めて確認してください。

署名済み APK を提供する場合は同じ版のソースと通知を示し、公開時点のプレビュー条件、利用状況の表示、認証ボタンと商標の扱いを再確認します。有料アプリやリモートホスティングについては公式の概要ページにある関心表明フォームを参照し、提供前に適用条件を確認してください。

- OpenAI [SIWC 利用条件（2026 年 11 月 4 日発効）](https://openai.com/policies/sign-in-with-chatgpt-terms/) ・ [サービス規約](https://openai.com/policies/service-terms/) ・ [クイックスタート](https://developers.openai.com/siwc/quickstart) ・ [登録と解除](https://developers.openai.com/siwc/token-sharing-open-source/profiles-and-sessions)
- OpenAI 公式 [Sign in with ChatGPT](https://developers.openai.com/siwc/token-sharing-open-source) ・ [認証](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) ・ [モデルと推論](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference) ・ [制限事項](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)
- OpenAI [利用規約](https://openai.com/policies/terms-of-use/) ・ [使用に関するポリシー](https://openai.com/policies/usage-policies/) ・ [プライバシー](https://openai.com/policies/privacy-policy/) ・ [プラン利用画面の指針](https://developers.openai.com/siwc/ui-ux-guidelines) ・ [ブランド指針](https://openai.com/brand/)
- Android 公式 [アプリ署名](https://developer.android.com/studio/publish/app-signing) ・ [USB ホスト](https://developer.android.com/develop/connectivity/usb/host) ・ [Android Keystore](https://developer.android.com/privacy-and-security/keystore)

CASIO、SHARP、各機種名、Android、OpenAI、ChatGPT その他の製品名は各権利者に帰属します。対応機種や外部サービスの説明のために記載しています。このプロジェクトは各社と提携していません。ここに記す内容はこの版の構成に基づく整理です。適用される条件や再配布の可否に疑義があるものは、配布前に各権利者に確認してください。
