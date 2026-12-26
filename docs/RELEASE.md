# 公開前チェック　0.4.3-rc4

[変更点・実機の範囲](../CHANGELOG.md) ・ [作成手順](PACKAGE.md) ・ [試験手順](TESTING.md) ・ [再配布条件](../NOTICE.md)

この作業はローカルで完結します。ソースのタグ、転送キット、署名済み APK ごとに配布の可否を判断します。rc4 は候補版で、実機確認は以前の版の記録です。

| 対象 | 含めるもの | 確認するもの |
| --- | --- | --- |
| ソース | Android、4 機種の BASIC、PC 転送ツールのソース、資料、テスト、ライセンス | 対象コミットと一致。ビルド出力と署名材料なし |
| 標準キット | `LOAD/` の 5 本、`terminal/` の 4 本、操作案内、データの扱い、許諾文、検査値 | 18 ファイル。機種別の CRLF・終端と SHA-256。APK なし |
| APK を含む配布 | 上記キットに承認済みの署名済み APK を 1 本追加する場合のみ | 別途承認、同じ版のソース、配布用署名、アプリ更新と実機再確認 |

## 1　公開対象を絞る

- [ ] 公開先の先端と共通の履歴があるか確認します。レビュー時の起点は [0.3.2 のソース](https://github.com/mokjpn/pokekana/commit/ce2d5bac1e57878aff65d1fb23c9b79088c7f742) です。公開直前に先端を再確認し、他の更新があれば差分を確認し直します。
- [ ] 作業ツリー、各コミットの著者・コミッター・本文、追加された全ファイルを確認します。リポジトリ直下の丸ごと圧縮や、秘密の可能性がある差分の公開ログへの貼り付けは避けます。
- [ ] 対象 4 機種、操作手順、既知の制約、掲載画像が一致しているか確認します。メーカー資料は参照リンクのみ。ROM、商標ロゴ、USB ドライバー、実機写真、個人の履歴や識別子、署名鍵、認証記録を除外します。

```sh
BASE=ce2d5bac1e57878aff65d1fb23c9b79088c7f742
git merge-base --is-ancestor "$BASE" HEAD
git status --short --branch
git log --format=fuller "$BASE"..HEAD
git diff --stat "$BASE" HEAD
git diff --check "$BASE" HEAD
git diff "$BASE" HEAD -- terminal/
python3 tools/check-public.py
```

[照合スクリプト](../tools/check-public.py) はローカルのクリーンな Git checkout で使用します。追跡ファイルの型・パス・内容、ライセンスと掲載画像のハッシュ、内部リンク、機種、バージョン、基本の除外規則を確認します。秘密の文字列や権利関係の判断は別途必要です。

## 2　ソースと BASIC キットを作り直す

Git、Python 3.9 以降、unzip、shasum を使用します。例は新しい作業用ディレクトリにだけ生成します。タグの作成やアップロードは伴いません。

```sh
set -eu
DEST="$(mktemp -d)"
NAME=pokekana-0.4.3-rc4
SRC="$DEST/$NAME-source.zip"
KIT="$DEST/$NAME-basic-kit.zip"
git archive --format=zip --prefix="$NAME/" -o "$SRC" HEAD
python3 tools/release-kit.py "$KIT"
python3 tools/check-public.py --source "$SRC" --kit "$KIT"
unzip -q "$SRC" -d "$DEST/source"
unzip -q "$KIT" -d "$DEST/kit"
(cd "$DEST/kit/$NAME" && shasum -a 256 -c SHA256SUMS.txt)
(cd "$DEST" && shasum -a 256 "$NAME-source.zip" "$NAME-basic-kit.zip" > SHA256SUMS.txt)
```

- [ ] 上の 2 ファイルを同じ環境で再出力した結果とバイト単位で比較します。ソース ZIP のコメントはコミット ID です。圧縮ツールや環境の異なるアーカイブ、GitHub が自動生成する ZIP ではハッシュが変わり得ます。
- [ ] 秘密情報検査は Git 履歴と展開直後の各 ZIP で実施します。例は [Gitleaks](https://github.com/gitleaks/gitleaks) 8.28.0。結果には秘匿化を指定し、検査ログは配布物に入れません。

```sh
gitleaks git --redact --log-opts="--all" .
gitleaks dir --redact "$DEST/source"
gitleaks dir --redact "$DEST/kit"
```

## 3　最終ソース ZIP から再現する

[ビルド環境](BUILD.md) を用意します。次の手順で外部ファイルを取得するのは `direct-deps.sh` のみです。オフラインでは検査済みの依存ファイルを展開先の `build/deps/` に置いてから実行します。

```sh
(
  cd "$DEST/source/$NAME"
  ./tools/direct-deps.sh all
  ./tools/direct-build.sh --unsigned
  ./tools/test-core.sh
  ./tools/test-fast.sh
  ./tools/test-direct.sh --loopback
  python3 tests/release_kit.py
  python3 tests/public_export.py
  python3 tools/release-kit.py "$DEST/rebuilt.zip"
  cmp "$DEST/rebuilt.zip" "$KIT"
)
```

| この版で照合したもの | SHA-256 |
| --- | --- |
| `usb.aar`　usb-serial-for-android 3.9.0 | `9e9c0538ecb65e63585a49e0a4e7e36d7ac4d0b33e55f2f773297b0fa656f072` |
| `android-json.jar`　ホスト試験専用 | `dfb7bae2f404cfe0b72b4d23944698cb716b7665171812a0a4d0f5926c0fac79` |
| 整列済み **未署名** APK　照合用、インストール不可 | `78d2d58eb7b81f9dc7bb9dcc78f0bbc0c31d6c785b078a4725184191a8e3d29d` |

照合環境は Linux x86_64、Temurin 21.0.13.1、Android SDK Platform 35 revision 2、Build-Tools 35.0.0、Python 3.13.5、zlib 1.3.1 です。ツールチェーン差で値が変わる場合は、入力と APK 各エントリーを照合して差異を解明するまで署名を保留します。

- [ ] [仮想シリアル試験](TESTING.md) も実施します。署名を用意していない場合、配布キット 4 テストのうち APK の 1 件はスキップされます。個人の署名材料を含めず、隔離したテスト環境で署名ありの組み合わせも確認します。
- [ ] 通常の公開ソースに付属する試験と、別の環境で実施した Android 画面などの模擬試験 30 件を分けて記録します。実機試験や、実サービスからの応答をこれらの結果に含めません。

## 4　署名済み APK を別に配布する場合

- [ ] 配布者の署名環境で、[署名とキット作成](PACKAGE.md) に従い、承認済み未署名版と内容を照合します。公開する証明書の名義に個人情報が含まれないか確認します。APK 内の MIT 2 件、USB クレジット、Apache-2.0 を開き、外部依存物の許諾文も点検します。
- [ ] [セキュリティ](../SECURITY.md)・[データの扱い](../PRIVACY.md) とアプリの表示を照合します。公式の認証先、初回プラン案内、使用状況リンク、初期の履歴・検索オフ、ログアウト、申請や利用条件の変更を再確認します。
- [ ] 同じ署名での更新、既存会話の保持、4 機種だけの選択、AI オフでの `RUN` → `3`、カナ・ページ・履歴・終了を点検します。[機種別の残る確認](../CHANGELOG.md) を記録します。実際の AI 送信は利用者が同意した範囲に限ります。
- [ ] 公表するのは対象コミット、版、アプリ ID、版コード、**配布する各 ZIP と署名済み APK 自体の SHA-256**、**公開署名証明書の SHA-256 フィンガープリント**、確認範囲と制約です。鍵、パスワード、未署名 APK、ローカル試験用 APK、個人の記録を含めません。署名の異なる既存版を削除しないよう案内します。

各段階で問題があればその配布を保留します。ライセンス、サービス利用条件、商標の適用に疑義がある場合は提供元に確認します。
