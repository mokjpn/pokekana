# 公開前チェック　0.4.3-rc4

[変更点・実機の範囲](../CHANGELOG.md) ・ [作成手順](PACKAGE.md) ・ [試験手順](TESTING.md) ・ [再配布条件](../NOTICE.md)

この作業はローカルで完結します。ソースのタグ、転送キット、署名済み APK ごとに配布の可否を判断します。rc4 は候補版で、実機確認は以前の版の記録です。

**AI 接続を含む版の公開判断は保留です。** [SIWC の確認](RELEASE.md#siwc-の確認) に、事前通知、USB の操作権限、登録と解除に関する残件をまとめました。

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

## SIWC の確認

2026 年 12 月 26 日に、[Sign in with ChatGPT 利用条件](https://openai.com/policies/sign-in-with-chatgpt-terms/)（2026 年 11 月 4 日発効）、[クイックスタート](https://developers.openai.com/siwc/quickstart)、[ローカル OSS 向けのプラン利用](https://developers.openai.com/siwc/token-sharing-open-source) を rc4 のソースと照合しました。採用したのは OSS の動的登録と端末内へのコールバックです。[一般のモバイル連携](https://developers.openai.com/siwc/native-mobile) の登録済み HTTPS リンクやパートナー審査を経たという主張はしません。

「対応済」は記載範囲をソース・文書上で確認したもの、「不足」は実装や案内の差、「未検証」は実機・運用・適用条件の確認を要するものです。**rc4 の実機認証・推論・解除は未検証です。** 表は OpenAI の承認や法的適合の保証を意味しません。Java の行番号は `e8cfa7d` の `app/src/main/java/dev/kanalink/pocket/` 以下、マニフェストは `app/src/main/AndroidManifest.xml` を参照します。

### 利用条件と実装

| 項目と該当節 | 判定 | 根拠と限界 |
| --- | --- | --- |
| 独自名・非公式の表示（1、5） | 対応済 | `AndroidManifest.xml` 10 行と `Plan.java` 145–157 行の初回登録名は「ポケかな 接続」。再認証で名前を再送しない。`PlanPanel.java` 34–39 行は推奨文言 Continue with ChatGPT。[README](../README.md) と [NOTICE](../NOTICE.md) に非公式と明記 |
| 本人のブラウザー認証（1、2.1） | 対応済 | `PlanHub.java` 44–50、73–86、118–141 行。保存したホスト ID、Custom Tabs、初回の動的登録と再認証を区別。`PlanCallback.java` 17–68 行で接続元と Host をループバックに限定。パスワード・Cookie・API キーを取得しない |
| コード交換と本人確認（1） | 対応済 | `Plan.java` 145–224 行、`PlanAccount.java` 43–82 行。毎回の state、nonce、PKCE S256、発行されたクライアント ID、同じ戻り先、署名・発行元・宛先・期限・本人識別子・推論権限を検査。拒否時にコードを交換しない |
| 端末内での資格情報保護（1、2.3） | 対応済 | `PlanVault.java` 15–55 行で Android Keystore、AES-GCM、バックアップ対象外の AtomicFile を使う。`PlanAccount.java` 84–99 行で更新を直列化。認証情報を USB や開発者のサーバーに送らない。会話 DB は別で、アプリ独自の暗号化はない |
| アプリの目的・送信先（2.2、3.1） | 対応済 | `PlanNet.java` 60–110 行は HTTPS の接続先を限定し、転送先変更を許さない。`PlanStream.java` 42–68 行は選択モデルの Responses API に `store=false`、`stream=true` と入力配列を指定。任意の API 転送口、広告スコープ、ChatGPT の既存会話取得はない |
| 処理前の通知・必要な同意（2.3、2.4） | **不足** | [通知](../PRIVACY.md) はソースとキットに同梱。`MainActivity.java` 59–102 行で起動時に会話や共有本文を読み、`PlanHub.java` 40–42、65–95 行で認証記録を読み、サインイン後にモデルを取得。これらの前に通知を提示する画面がない。`PlanPanel.java` 17–21 行の初回案内はプラン利用の説明 |
| 送信範囲の明示と許可（2.4、3.1） | 対応済 | `PlanPanel.java` 52–75 行と `MainActivity.java` 349–353 行。AI は明示的に有効化し、履歴・検索は初期オフ。スマホは毎問確認。USB は `Panels.java` 192–229 行で接続と送信を別々に確認。`DirectClient.java` 45–63 行で回数と無操作時間を制限 |
| 他人による送信の防止（3.1） | **不足** | 他人への提供、プラン・トークンの共用、アカウントの自動切替を認めない。USB は許可後、`core/Protocol.java` 40–55 行から `core/Book.java` 231–267 行へ直接送信要求が届く。機器・操作者を認証せず、他人の操作を技術的に除外できない |
| バックグラウンド利用（3.1） | 未検証 | 定期的な推論処理はなく、`MainActivity.java` 104–122 行で `onStop` 時に切断・停止。`onPause` だけでは停止しない。画面ロックや分割表示時の新規受付を実機で確認する。バックグラウンドでの推論への同意は取得していない |
| 停止・解除（2.4） | 対応済 | `PlanAccount.java` 34–41、100–114 行で更新用トークンの失効を要求し、端末のトークンを削除。登録の対応は保持。`PlanHub.java` 88–90 行で解除未確認時に設定を案内。`Plan.java` 17–19 行の固定値は確認日の [公開 OIDC 設定](https://auth.openai.com/.well-known/openid-configuration) と一致。再確認が必要 |
| 無償利用と利用枠（3.1） | 対応済 | `PlanPanel.java` 34–39、65–77 行から有料版や開発者への支払いを経ずに利用できる。本人の対象プラン・利用枠・クレジットの条件は残る。[利用条件の案内](../NOTICE.md#openai-との接続と商標) |
| 安全管理・利用者支援・権利（2.3–2.5、4、5） | 未検証 | [セキュリティ](../SECURITY.md) に事故時の連絡、[通知](../PRIVACY.md) に利用目的・保存・削除・子どもの個人情報の送信禁止を記載。地域別の通知・同意・最小化、受付体制、最終配布物とブランドの適用条件は配布者が確認する |

### 公式ガイドとの差

| 資料 | 判定 | rc4 の挙動と対応案 |
| --- | --- | --- |
| [登録・再認証](https://developers.openai.com/siwc/token-sharing-open-source/sign-in) ・ [アカウント管理](https://developers.openai.com/siwc/token-sharing-open-source/profiles-and-sessions) | **不足** | `PlanAccount.java` 7–40 行は 1 登録のみ。メールの一部を伏せて表示し、同じ登録を再利用する。複数登録の分離、追加・選択は未実装。保持中の ID トークンを `id_token_hint` に使わない。ヒントなしのアカウント選択も資料に記載がある。単一登録に限定できる条件を確認する |
| [権限不足・障害時の処理](https://developers.openai.com/siwc/token-sharing-open-source/errors-and-recovery) | **不足** | `PlanAccount.java` 43–48 行で推論権限のない新規登録を受け付けず、本人確認のみ成功した状態は保存しない。`Plan.java` 53–95 行でエラーを分類するが、`PlanNet.java` 25–31、100–110 行の診断は要求 ID やエラーの対象項目を保持しない。必要な診断だけを安全に扱う設計を検討する |
| [プラン利用の表示](https://developers.openai.com/siwc/ui-ux-guidelines) | **不足** | `PlanHub.java` 32–39 行の初回案内はモデル取得にも成功したとき。`MainActivity.java` 233–237、467–481 行に利用表示と設定リンクがあるが、USB 中はリンクが無効で、上限到達時の主操作になっていない。設定へ安全に移る案内を優先する |
| [モデルと推論](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference) ・ [制約](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations) | 未検証 | `Plan.java` 231–243 行のモデル選択と HTTP 送信形式はソースで確認。実際に選べるモデル、Web 検索、利用枠、ワークスペースの許可はアカウントに依存する |

### 公開前の判断項目

`./tools/test-direct.sh --loopback` で架空データによる認証・応答 659 項目、検索とセッション 1,129 項目、ローカルの認証コールバック 37 項目、表示と 4 機種の模擬対話を確認しました。この試験の資格情報はメモリー上の代用品です。Android Keystore やブラウザーの画面遷移、通知への同意を検証するものではありません。

- [ ] 起動・共有・更新時を含め、個人データの処理前に利用者が通知を受け、必要な同意を与えるか断れることを確認する。アプリで行うなら会話や共有本文を読む前に通知し、拒否時には該当処理へ進めない。配布文書の同梱だけでは提示の確認はできない。
- [ ] USB の新規質問を Android で本人が一問ずつ承認する方法など、他人の入力で送信されない対策を検討する。ロック・分割画面・切断時の挙動を検証し、許可のないバックグラウンド送信を防ぐ。
- [ ] 公式ガイドとの差を解消するか、提供元に適用範囲を確認する。複数登録を扱うなら、資格情報に加え会話・履歴も登録ごとに分ける。制限回避のための切替は行わない。
- [ ] 公開時の提供者、問い合わせ先、非公開の事故連絡手順、適用法、配布物の出所と使用権を確認する。`tools/direct-deps.sh` と `tools/direct-build.sh` には OpenAI Devkit への依存がない。Devkit 由来のコードや文書が混入していないことは別途出所を確認する。
- [ ] 承認を得た試験環境で、初回の許可・拒否、再認証、利用上限、停止、ログアウト、失効未確認時の案内、端末再起動後の状態を確認する。過去版の実機結果や模擬試験によって rc4 の動作を保証しない。
