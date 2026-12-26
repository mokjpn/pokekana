# 公開前チェック　0.4.3-rc5

[変更点・実機の範囲](../CHANGELOG.md) ・ [作成手順](PACKAGE.md) ・ [試験手順](TESTING.md) ・ [再配布条件](../NOTICE.md)

**[0.4.3-rc5 公開版](https://github.com/mokjpn/pokekana/releases/tag/v0.4.3-rc5)**　タグ `v0.4.3-rc5`。アプリと BASIC の基準コミットは [d88323c](https://github.com/mokjpn/pokekana/commit/d88323cd0959d15157f1386b46cefe1978361a14) です。公開用の追記は文書だけです。署名済み APK、BASIC キット、SHA256SUMS.txt を配布します。ソースにはタグのアーカイブを使えます。

下記は検証を再現するためのチェックリストです。[実機・模擬試験の記録](TESTING.md)、[APK と署名証明書の照合](BUILD.md)、[SIWC の確認](RELEASE.md#siwc-の確認) を参照してください。

| 対象 | 含めるもの | 確認するもの |
| --- | --- | --- |
| ソース | Android、4 機種の BASIC、PC 転送ツールのソース、資料、テスト、ライセンス | 対象コミットと一致。ビルド出力と署名材料なし |
| 標準キット | `LOAD/` の 5 本、`terminal/` の 4 本、操作案内、データの扱い、許諾文、検査値 | 18 ファイル。機種別の CRLF・終端と SHA-256。APK なし |
| 署名済み APK | 端末に導入したものと同じ APK 1 本をキットと別に配布 | 同じ版のソース、配布用署名、内容、端末での導入・起動を照合 |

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
NAME=pokekana-0.4.3-rc5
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
| 整列済み **未署名** APK　照合用、インストール不可 | `cfe1db9a9a56f1d88717b9987affbb57f352c777996698ac7e8e7b33e78c890b` |

照合環境は Linux x86_64、Temurin 21.0.13.1、Android SDK Platform 35 revision 2、Build-Tools 35.0.0、Python 3.13.5、zlib 1.3.1 です。ツールチェーン差で値が変わる場合は、入力と APK 各エントリーを照合して差異を解明するまで署名を保留します。

- [ ] [仮想シリアル試験](TESTING.md) も実施します。署名を用意していない場合、配布キット 4 テストのうち APK の 1 件はスキップされます。個人の署名材料を含めず、隔離したテスト環境で署名ありの組み合わせも確認します。
- [ ] [Android 画面試験](TESTING.md) もソース ZIP から実施します。標準のホスト試験と区別し、実機や実サービスの結果として扱いません。

## 4　署名済み APK を別に配布する場合

- [ ] 配布者の署名環境で、[署名とキット作成](PACKAGE.md) に従い、承認済み未署名版と内容を照合します。公開する証明書の名義に個人情報が含まれないか確認します。APK 内の MIT 2 件、USB クレジット、Apache-2.0 を開き、外部依存物の許諾文も点検します。
- [ ] [セキュリティ](../SECURITY.md)・[データの扱い](../PRIVACY.md) とアプリの表示を照合します。公式の認証先、初回プラン案内、使用状況リンク、初期の履歴・検索オフ、ログアウト、申請や利用条件の変更を再確認します。
- [ ] 同じ署名での更新、既存会話の保持、4 機種だけの選択、AI オフでの `RUN` → `3`、カナ・ページ・履歴・終了を点検します。[機種別の残る確認](../CHANGELOG.md) を記録します。実際の AI 送信は利用者が同意した範囲に限ります。
- [ ] 公表するのは対象コミット、版、アプリ ID、版コード、**配布する各 ZIP と署名済み APK 自体の SHA-256**、**公開署名証明書の SHA-256 フィンガープリント**、確認範囲と制約です。鍵、パスワード、未署名 APK、ローカル試験用 APK、個人の記録を含めません。署名の異なる既存版を削除しないよう案内します。

各段階で問題があればその配布を保留します。ライセンス、サービス利用条件、商標の適用に疑義がある場合は提供元に確認します。

## SIWC の確認

2026 年 12 月 26 日に、[Sign in with ChatGPT 利用条件](https://openai.com/policies/sign-in-with-chatgpt-terms/)（2026 年 11 月 4 日発効）、[クイックスタート](https://developers.openai.com/siwc/quickstart)、[ローカル OSS 向けのプラン利用](https://developers.openai.com/siwc/token-sharing-open-source) を rc5 のソースと照合しました。採用したのは OSS の動的登録と端末内へのコールバックです。[一般のモバイル連携](https://developers.openai.com/siwc/native-mobile) の登録済み HTTPS リンクやパートナー審査を経たという主張はしません。

監査の起点は `f474a1e` の rc4 です。**対応済**は rc5 のソースと模擬試験で下記の範囲を確認したものです。**未検証**は実端末・本番サービス・配布条件などの確認を要します。法的適合や OpenAI の承認を保証するものではありません。

### rc4 で不足していた 5 項目

| 確認項目 | 判定と変更箇所 | 残る確認 |
| --- | --- | --- |
| 事前通知と同意（利用条件 2.3、2.4） | 対応済。`PrivacyNotice` が版付きの[通知](../PRIVACY.md)を表示。`MainActivity` と `KanaApp` は同意前に共有文、履歴、認証情報を開かず、同意しなければ終了。後から取り消せる | 実際の提供者・問い合わせ先、対象者の年齢、提供地域ごとの法令と同意要件 |
| USB 経由の本人操作（3.1） | 対応済。`Panels` で機器・範囲を明示し `UsbApproval` で Android の本人確認。60 秒未満の結果だけを同じ接続候補、会話、登録、機種、セッションに使用。`UsbLink`、`DirectClient`、`PlanNet` は切断・非アクティブ・送信直前の権限も確認 | 本人確認画面、実機ロック・USB 取り外し時の通知順。確認後に別人がキーを押したかは識別できない。本人が両機器と配線を管理し、離れる前に切断する |
| [登録](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)と[アカウント管理](https://developers.openai.com/siwc/token-sharing-open-source/profiles-and-sessions) | 対応済。`PlanHub` の端末用 ID と `PlanAccount` の登録別 ID を再利用。新規追加だけ動的登録。再認証は保存している ID トークンを認可先へのヒントに使用。本人確認後だけ選択を変更。最大 8 登録。`Shelf`、設定、下書きは登録ごと、旧版は登録 1 | 実際の別ワークスペース・同一メール表示、旧 APK からの更新と再ログイン。選択済み登録への誤送信を避けるため、切替前に会話を確認する |
| [推論権限とエラーの扱い](https://developers.openai.com/siwc/token-sharing-open-source/errors-and-recovery) | 対応済。`Plan`、`PlanAccount`、`PlanNet` で有効な本人確認と `chatgpt.tokens.use.direct` の付与を分離。設定で希望した場合だけ `prompt=consent`。HTTP 状態、応答形式、限定したエラーコード・項目名と要求 ID をメモリーで区別 | 実プロバイダーの応答、認可取消、権限変更、失効通知と利用可能モデル。認証・推論を自動でやり直さない |
| [利用中の表示と上限到達](https://developers.openai.com/siwc/ui-ux-guidelines) | 対応済。`PlanPanel` はプラン利用を許可した登録の初回だけ、モデル取得失敗時にも案内。`MainActivity` にプラン使用中と利用状況へのリンク。上限時は送信を止め［ChatGPT の利用状況を管理］を主操作にする。USB 中も停止して移動できる | 実際の使用状況ページ、初回案内、表示サイズ、ブラウザーからの復帰 |

`subscription_sharing_user_not_eligible`（403）は選択した利用者・ワークスペース・ポリシーを確認します。`subscription_sharing_usage_limit_exceeded`（429）は[利用状況](https://chatgpt.com/settings/usage)を確認します。アプリ単位の上限もあり、プランの残量や回復時刻は推定しません。`detail` の自由文からエラーコードを推測しません。更新用トークンの失効が確認できた場合だけ、使用できないトークンを除いて同じ登録でのログインを促します。制限回避のためのアカウント・課金手段の自動切替はありません。

### 引き続き確認する項目

| 項目 | 判定と根拠 |
| --- | --- |
| 独自名、利用目的、無償利用（1、2.2、3.1、5） | 対応済。マニフェストの「ポケかな 接続」と初回登録名が一致。[README](../README.md) に非公式・無償と明記。機器の所有者が自分のプランで質問するためのアプリ。他者へのサービスや汎用 API 中継、既存の ChatGPT スレッドへの接続は提供しない |
| 本人確認と秘密の管理（1、2.3） | 対応済。`PlanCallback` と `Plan` はシステムブラウザー、ループバック、毎回新しい state・nonce・PKCE、署名・発行元・対象者・期限・登録の検証。`PlanVault` は Android Keystore と AES-GCM を使用。`PlanNet` は HTTPS の宛先を限定、転送を禁止。アプリのバックアップは無効 |
| 明示範囲、バックグラウンド処理と解除（2.4、3.1） | 対応済。初期値は 1 問、履歴・検索オフ。自動推論の定期実行なし。新しい質問が 15 分ないと停止。`PlanAccount.logout` は選択した更新用トークンの失効を試み、一時障害時のみ待機後に 1 回再試行。端末のトークンを消去し、遠隔解除の未確認を案内。会話削除とログアウトは別操作 |
| [モデル・推論](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference)と[利用条件の差](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations) | 未検証。返された表示対象のモデル、付与された権限と利用枠に従う。[公式ヘルプ](https://help.openai.com/en/articles/20001542-using-your-chatgpt-plan-in-other-apps-and-sites)の対応 OSS の説明は個別の利用保証ではない。従来版で確認したプランは Pro。rc5 は Jelly Star と VX-4 で AI 応答を確認。Free を含む他プランでの利用可否は未検証 |
| 安全管理・利用者支援・権利（2.3–2.5、4、5） | 未検証。[運用上の注意](../SECURITY.md)と[ライセンス](../NOTICE.md)を配布条件に照らして再点検。アプリ内の本人確認・同意だけで物理的な共用やインシデントを防ぎ切ることはできない |

### 公開判断の前に

- [ ] 展開したソースから [試験](TESTING.md) を再現し、署名対象の APK と同じ通知・ライセンス・4 機種・設定であることを確認する。
- [ ] 提供者、問い合わせ先、事故時の非公開連絡手段、適用法、年齢要件、配布する内容と商標・利用条件を確認する。提供形態を変える場合は適用される認証手順も再確認する。
- [ ] 本人の許可がある環境で端末更新、拒否・取消・再認可・登録切替、停止と解除・再起動を確認する。未確認の実機動作や各プランを保証しない。
- [ ] 配布、署名、認証や実際の AI 試験について、それぞれ必要な判断を受けてから行う。
