# Android アプリのビルド

[ポケかな](../README.md) のバージョン 0.4.3-rc4 を、macOS または Linux でビルドします。SDK 付属のコマンドを使う構成です。この版のソースを展開し、`app/` と `tools/` があるディレクトリで実行してください。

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
| 出力 | `build/direct/pokekana-0.4.3-rc4.apk` |
| アプリ ID | `dev.kanalink.pocket.direct` |
| バージョン | `0.4.3-rc4`（versionCode 12） |
| API レベル | 最小 26、対象 35 |
| 宣言する権限 | `android.permission.INTERNET`。USB は接続機器ごとに許可 |
| 署名の確認 | `build/direct/verified.txt` |
| APK 情報 | `build/direct/badging.txt` |

初回は **このビルド専用の署名鍵とパスワード** を `$HOME/.local/share/pokekana/signing/` に作ります。自分だけが読めるように保ち、ペアで安全にバックアップしてください。このフォルダーを Git、Issue、共有ストレージに載せないでください。これは APK に署名するための鍵です。OpenAI 用の鍵は作成しません。

### 既存の鍵で別途署名する場合

`./tools/direct-build.sh --unsigned` は鍵を作成・参照せず、整列済みの `build/direct/pokekana-0.4.3-rc4-aligned-unsigned.apk` を作って終了します。未署名のままではインストールできません。既存アプリを更新する場合は、そのアプリの署名者が同じ証明書を使用します。[配布前の照合とキット作成](PACKAGE.md) を参照してください。

## 3. 自分の Android へ入れる

APK を自分のスマートフォンへ移して開き、Android の案内に従います。一時的に「この提供元を許可」を使ったら、導入後に戻してください。ADB を使う場合は、信頼できる PC に対象の端末だけをつないでから次を実行します。

```sh
adb install -r build/direct/pokekana-0.4.3-rc4.apk
```

**すでに同じアプリ ID の別署名版があると、上書きできません。** 同じ鍵を使うか、既存のアプリを保ったまま別の端末で試してください。アンインストールやデータ消去をすると端末内の会話と認証情報を失います。USB デバッグは導入後にオフにできます。

起動後は AI オフのまま［デモを試す］→［次ページ］を選びます。`2 / 3` と濁点付きのカナが表示されたら [実機の操作ガイド](USAGE.md) へ進めます。

[実機を使わないテスト](TESTING.md) · [ライセンス](../NOTICE.md)
