# ライセンスと外部サービス

## 自作部分

Android アプリ、PB2.BAS、AI2.BAS、E5.BAS、VX4.BAS、転送ツール、テスト、説明書の自作部分は [MIT License](LICENSE) で提供します。著作権表示と許諾文を残してください。再配布時は以下の外部ライブラリの条件も個別に確認してください。

## 依存関係

| 対象 | 用途と条件 |
| --- | --- |
| [usb-serial-for-android 3.9.0](https://github.com/mik3y/usb-serial-for-android/tree/3.9.0) | APK に組み込む USB 通信ライブラリ。配布元の [MIT License](app/src/main/assets/usb-serial-MIT.txt) と [追加クレジット](app/src/main/assets/usb-serial-NOTICE.txt) を同梱します |
| [HexDump.java](https://github.com/mik3y/usb-serial-for-android/blob/3.9.0/usbSerialForAndroid/src/main/java/com/hoho/android/usbserial/util/HexDump.java) | 上記ライブラリに含まれる Android Open Source Project 由来のクラス。Copyright (C) 2006 The Android Open Source Project。[Apache License 2.0](app/src/main/assets/Apache-2.0.txt) を APK に同梱します |
| [android-json 0.0.20131108.vaadin1](https://repo.maven.apache.org/maven2/com/vaadin/external/google/android-json/0.0.20131108.vaadin1/android-json-0.0.20131108.vaadin1.pom) | Apache-2.0。ホスト PC のテスト専用。Android 版は OS の `org.json` を使います |
| [libusb 1.0](https://github.com/libusb/libusb) | 転送ツールをビルドする PC 側で使用します。[LGPL-2.1-or-later](https://github.com/libusb/libusb/blob/master/COPYING)。ライブラリ本体やリンク済みバイナリの配布は行いません |

ライブラリの AAR、JAR、Android SDK、コンパイラ、メーカーの ROM・マニュアル・ドライバーはリポジトリに含みません。APK の同梱表示は［使い方］→［ライセンス］で確認できます。転送ツールは USB の機器情報・制御要求の確認に [Linux の PL2303 ドライバー](https://github.com/torvalds/linux/blob/master/drivers/usb/serial/pl2303.c) と [ProlificSerialDriver](https://github.com/mik3y/usb-serial-for-android/blob/3.9.0/usbSerialForAndroid/src/main/java/com/hoho/android/usbserial/driver/ProlificSerialDriver.java) を参照しています。カーネルのドライバーは同梱・リンクしていません。

## OpenAI との接続と商標

このプロジェクトは各自が自分の端末でビルド・使用するオープンソースのクライアントです。プラン利用は対象の Responses API 推論に限られ、ChatGPT の既存スレッドやアカウント文脈にはアクセスしません。サインインとプラン利用には OpenAI の利用条件やアカウントの権限が適用されます。コードの MIT ライセンスから、外部サービスの利用権や商標の使用許可が得られるわけではありません。有料サービス化やリモートホスティングを行う場合は事前に提供元の最新条件を確認してください。

- OpenAI 公式 [Sign in with ChatGPT](https://developers.openai.com/siwc/token-sharing-open-source) ・ [認証](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) ・ [モデルと推論](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference) ・ [制限事項](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)
- Android 公式 [USB ホスト](https://developer.android.com/develop/connectivity/usb/host) ・ [Android Keystore](https://developer.android.com/privacy-and-security/keystore)

CASIO、SHARP、各機種名、Android、OpenAI、ChatGPT その他の製品名は各権利者に帰属します。対応機種や外部サービスの説明のために記載しています。このプロジェクトは各社と提携していません。
