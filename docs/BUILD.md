# Android アプリのビルド

[ポケかな](../README.md) のバージョン 0.4.3-rc5 を、macOS または Linux でビルドします。SDK 付属のコマンドを使う構成です。この版のソースを展開し、`app/` と `tools/` があるディレクトリで実行してください。

## 入手方法を選ぶ

[プライバシー通知](../PRIVACY.md) は APK にも入ります。起動時は初回・旧版からの更新とも、同意後に会話や登録を開きます。配布を検討する場合は [SIWC の確認](RELEASE.md#siwc-の確認) も参照してください。

[0.4.3-rc5 の配布ページ](https://github.com/mokjpn/pokekana/releases/tag/v0.4.3-rc5) から `pokekana-0.4.3-rc5.apk` と `pokekana-0.4.3-rc5-basic-kit.zip` を入手できます。署名済み APK があれば、Android アプリのビルドは不要です。ファイルの確認は下の「3. 署名と内容を確認する」に進みます。

| 0.4.3-rc5 の配布物 | SHA-256 |
| --- | --- |
| APK ファイル（160,364 バイト） | `9e2e6afcc12b26c20d662a05ae9d8a893480053ff8e8356702b5f7fef74d7821` |
| 公開署名証明書（署名者 1 件、v2 / v3） | `4586fd053ea81ac0bd3e5af131cde04a6d2aa222fd8d94a9bbf4f83530962867` |

ソースから作る場合は、自分の鍵で署名するため配布 APK とは署名者が異なります。

| 状況 | 手順 |
| --- | --- |
| 初めて自分でビルド | 下の手順で端末用の APK を作成し、初回作成した鍵を保管します |
| 自分でビルドした 0.3.2 などから更新 | 元のビルド環境で `$HOME/.local/share/pokekana/signing/` の鍵とパスワードがそろっているか確認します。同じ鍵でビルドし、旧版と新しい APK の署名者を照合します |
| 配布 APK を使いたい | ダウンロードした APK と署名者を確認し、下の「4. 自分の Android へ入れる」に進みます |
| 以前の署名鍵がない・署名者が異なる | 更新を中止します。アプリのアンインストールやデータ消去で会話・認証情報を失います。新規の試験には別の端末を使えます |

同じ `dev.kanalink.pocket.direct` でも、自前の鍵と配布者の鍵は通常異なります。アプリ ID、バージョン、APK のハッシュだけでは更新できるか判断できません。ソース同梱の自己署名用スクリプトは配布者の署名を再現しません。

## 1. 必要なもの

- JDK 17 または 21（`java` だけでなく `javac`、`jar`、`keytool` が必要）
- [Android SDK](https://developer.android.com/studio) の **Android SDK Platform 35**、**Android SDK Build-Tools 35.0.0**。USB ケーブルでインストールする場合は **Platform-Tools** も用意します。
- Bash、Python 3.9 以降、curl、unzip、shasum、Git

SDK Manager で上記を導入し、`ANDROID_HOME` に SDK の場所を指定します。既定の検索先は macOS が `$HOME/Library/Android/sdk`、Linux が `$HOME/Android/Sdk` です。JDK が複数ある場合は `JAVA_HOME` と `PATH` を同じ JDK に合わせてください。

```sh
javac -version
python3 --version
```

## 2. 依存ファイルの取得とビルド

```sh
./tools/direct-deps.sh app
./tools/direct-build.sh
```

最初のコマンドが JitPack から USB ライブラリ 3.9.0 を `build/deps/` に取得し、SHA-256 を照合します。2 番目のコマンドはネットワークを使いません。依存ファイルの再照合、コンパイル、ライセンスの同梱、署名、署名検証、zipalign と権限の確認まで行います。ハッシュ不一致の場合は処理を止め、取得元とバージョンを確認してください。

| 項目 | 値 |
| --- | --- |
| 出力 | `build/direct/pokekana-0.4.3-rc5.apk` |
| アプリ ID | `dev.kanalink.pocket.direct` |
| バージョン | `0.4.3-rc5`（versionCode 13） |
| API レベル | 最小 26、対象 35 |
| 宣言する権限 | `android.permission.INTERNET`。USB は接続機器ごとに許可 |
| 署名の確認 | `build/direct/verified.txt` |
| APK 情報 | `build/direct/badging.txt` |

初回は **このビルド専用の署名鍵とパスワード** を `$HOME/.local/share/pokekana/signing/` に作ります。自分だけが読めるように保ち、ペアで安全にバックアップしてください。このフォルダーを Git、Issue、共有ストレージに載せないでください。これは APK に署名するための鍵です。OpenAI 用の鍵は作成しません。

### 既存の鍵で別途署名する場合

`./tools/direct-build.sh --unsigned` は鍵を作成・参照せず、整列済みの `build/direct/pokekana-0.4.3-rc5-aligned-unsigned.apk` を作って終了します。未署名のままではインストールできません。既存アプリを更新する場合は、そのアプリの署名者が同じ証明書を使用します。[配布前の照合とキット作成](PACKAGE.md) を参照してください。

## 3. 署名と内容を確認する

取得したファイルのパスに合わせて `APK` を設定します。SDK のある PC で次を実行します。

```sh
APK=./pokekana-0.4.3-rc5.apk  # ダウンロードしたフォルダーで実行
BT="$ANDROID_HOME/build-tools/35.0.0"
shasum -a 256 "$APK"
"$BT/apksigner" verify --verbose --print-certs "$APK"
"$BT/aapt2" dump badging "$APK" | grep -E '^package:|^uses-permission:|^launchable-activity:'
```

- 配布 APK はファイルの SHA-256 と `Signer #1 certificate SHA-256 digest` を配布者の公表値 2 つとそれぞれ比較します。ZIP に入っていても展開した APK 自体を確認します。未署名版のハッシュとは別の値です。
- 更新時は、以前使った信頼できる APK にも同じ署名検証を行い、署名証明書の SHA-256 が新旧で一致することを確認します。署名の検証失敗、不一致、確認不能、意図しない権限があれば導入を中止します。
- 再ビルドを比較する場合は [同一条件での再現手順](RELEASE.md) を使います。署名者が変われば署名済み APK のハッシュも変わります。

## 4. 自分の Android へ入れる

APK を自分のスマートフォンへ移して開き、Android の案内に従います。一時的に「この提供元を許可」を使ったら、導入後に戻してください。ADB を使う場合は、信頼できる PC に対象の端末だけをつないでから次を実行します。

```sh
adb devices
# 対象が 1 台だけで device と表示されたことを確認してから実行
adb install -r "$APK"
```

**すでに同じアプリ ID の別署名版があると、上書きできません。** 同じ鍵を使うか、既存のアプリを保ったまま別の端末で試してください。アンインストールやデータ消去をすると端末内の会話と認証情報を失います。USB デバッグは導入後にオフにできます。

通知に同意後、AI オフのまま［デモを試す］→［次ページ］を選びます。`2 / 3` と濁点付きのカナが表示されたら [実機の操作ガイド](USAGE.md) へ進めます。USB 経由で AI を使う場合は Android の画面ロックと、システムの本人確認機能が必要です。

旧版からの更新時は、以前の会話と機種設定、認証記録を最初の登録で読みます。保存済みの会話 DB を移動しません。認証記録は次回の更新時に複数登録用の形式に変わります。旧 APK へのダウングレードやアプリデータの復元による互換性は確認していません。

[実機を使わないテスト](TESTING.md) · [ライセンス](../NOTICE.md)
