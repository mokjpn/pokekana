# 署名と転送用キットの準備

[ビルド](BUILD.md) ・ [検証](TESTING.md) ・ [利用者向けガイド](START.md) ・ [ライセンス](../NOTICE.md) ・ [公開前チェック](RELEASE.md)

[0.4.3-rc5 の配布ページ](https://github.com/mokjpn/pokekana/releases/tag/v0.4.3-rc5) では、APK と BASIC キットを別ファイルで提供します。ここでは配布物をローカルに作ります。[作成ツール](../tools/release-kit.py) は、実機への転送、APK への署名、外部へのアップロードを行いません。

## BASIC だけをまとめる

ソース一式の最上位で Python 3.9 以降を使います。Git、Android SDK、シリアル機器は不要です。

```sh
python3 tools/release-kit.py pokekana-0.4.3-rc5-basic-kit.zip
python3 tests/release_kit.py
```

新しい ZIP を指定します。既にある場合は上書きしません。配布用に指定した以下のファイルだけが入ります。

| パス | 内容 |
| --- | --- |
| `README.md` | [4 機種のガイド](START.md)。キット単体で読めます |
| `LOAD/` | 終端を含む送信用の PB2、AI2、E5、VX4 と VX-4 用の 2 行の CHECK |
| `terminal/` | 4 本の BASIC、ソースの SHA-256 |
| `LICENSE`、`NOTICE.md`、`PRIVACY.md`、`app/src/main/assets/` | 自作部分の許諾文、外部ライセンス、データの扱い |
| `SHA256SUMS.txt` | この一覧自体を除くキット内の全ファイルの SHA-256 |

`.LOAD` はテキストエディターで保存し直さず、そのまま送ります。送信バイト数とハッシュは [検証表](TESTING.md) にあります。ZIP を展開し、中の `pokekana-0.4.3-rc5` に移動して `shasum -a 256 -c SHA256SUMS.txt` で照合できます。ZIP 自体のハッシュは、入手元が提示する値と別途照合してください。

## 署名済み APK も入れる場合

1. `./tools/direct-build.sh --unsigned` の出力を確認し、承認した未署名 APK の SHA-256 を控えます。作り直した場合は再び照合します。
2. 署名者の保管環境で同じ APK に署名します。鍵やパスワードはキット作成ツールに渡しません。Android Build-Tools 35.0.0 の `apksigner` を使い、v1 なし・v2 と v3 あり・v4 なしで、**別ファイル**へ出力します。署名後に再圧縮や整列を行わないでください。
3. 既存の配布版を更新する場合は、信頼できる旧版の `apksigner verify --print-certs` 等で、元の署名証明書の SHA-256 を独立に確認します。証明書の公開情報は APK の利用者が読めます。個人名・メールを含まないことを署名者が確認してください。署名が違う場合や署名者が不明な場合は止め、既存アプリは削除しません。
4. `ANDROID_HOME` を設定し、次の 4 項目をすべて指定します。環境変数は順に、署名済み APK のパス、整列済み未署名 APK のパス、その承認済みハッシュ、元の署名証明書のハッシュです。値に秘密鍵やパスワードを使いません。

```sh
python3 tools/release-kit.py pokekana-0.4.3-rc5-with-app.zip \
  --signed-apk "$SIGNED_APK" \
  --unsigned-apk "$ALIGNED_APK" \
  --unsigned-sha256 "$APPROVED_SHA256" \
  --cert-sha256 "$EXPECTED_CERT_SHA256"
```

ツールは 4 機種の行数・改行・終端・ハッシュを照合します。APK 同梱時は署名者 1 件、署名検証、整列、アプリ ID `dev.kanalink.pocket.direct`、versionCode 13、0.4.3-rc5、起動 Activity、宣言権限 INTERNET、9 エントリーすべての内容、プライバシー通知とライセンスを照合します。追加されるのは `APK/pokekana-0.4.3-rc5.apk` だけです。署名鍵、未署名 APK、ビルド用フォルダー、履歴、端末の設定、実験ログ、ROM やメーカーの PDF は同梱しません。

## 公開前の確認

- 上のテストで転送ファイルの再現、書き換え・不完全な引数・既存ファイルへの出力の拒否を確認します。SDK とビルド済みの署名・未署名両版と検証記録があれば、正しい組み合わせと署名者・内容不一致の拒否も試します。テスト用の署名では公開しません。
- 実機の更新に使った APK とキット内の APK の SHA-256 が一致し、ログイン・会話を残せたこと、機種選択、USB の往復、`RUN` → `3`、文字の混在、`0` での終了を確認します。新たな AI 送信は本人の同意がある試験だけにします。
- 配布する版と同じソース、既知の制約、ライセンス、ZIP と署名済み APK 各ファイルの SHA-256、公開署名証明書の SHA-256 フィンガープリントを用意します。自前の異なる署名では上書きできないことを明示します。公開するファイルの中身とコミット情報を点検し、実機確認が済んだ組み合わせだけを明示します。ZIP の作成だけでは公開されません。
