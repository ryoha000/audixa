# FEATURES

Audixa は音楽専用ではなく、所有している音声 Work を取り込み、補正し、同期し、検索・再生するための個人ライブラリです。

## 凡例

- [x] 現状の実装または contract で確認済み
- [ ] 未実装、または仕様・実装の議論が必要

## Desktop: Ingest and Library Management

- [x] オーディオ CD ドライブ検出と CD-DA トラック取り込み
- [x] CD 取り込み時の Work / Release / Creator / Track 手入力
- [x] MusicBrainz Disc ID によるメタデータ候補取得
- [x] キーワード検索による外部メタデータ候補取得（Bangumi / VGMdb）
- [x] 取り込み前の Track プレビュー再生
- [x] カバー候補の取得・選択・保存
- [x] ローカルライブラリ表示、Release 選択、Track 一覧表示
- [x] ローカル Track 再生、Release 再生、シャッフル再生
- [x] Release 削除、ローカル Asset 削除オプション、削除 Undo
- [x] CD 取り込みのキャンセル、一時停止、失敗 Track の再試行
- [x] WAV 取り込み後の FLAC / Opus など長期保存向けエンコード
- [x] AccurateRip / CTDB などを使ったリッピング品質検証
- [x] ローカル音声ファイル・フォルダ取り込み
- [x] CUE sheet、booklet、歌詞、台本、同梱画像など audio 以外の Asset 取り込み
- [ ] 複数 Disc Release の明示的な統合・分割
- [ ] Work と Release の統合・分離・重複解消
- [x] Creator の役割管理（circle、label、narrator、voice_actor、composer、publisher など）
- [x] Tag の手動編集
- [ ] 機械生成 Tag の承認・却下
- [ ] ローカルライブラリの SQLite 化、検索インデックス化、バックアップ

## Metadata and AI Enrichment

- [x] Work / Release / Track / Creator を前提にした domain model
- [x] OpenAPI と JSON Schema による共有 contract
- [x] contract schema とデスクトップ内部モデルの完全整合
- [ ] メタデータ候補の差分比較、信頼度、採用理由の UI 表示
- [ ] LLM によるタイトル正規化、Creator 役割推定、Tag 提案
- [ ] 日本語・英語・ローマ字・別名の管理
- [x] ASMR、drama、audiobook、spoken_word など Work kind の編集
- [ ] 年齢制限、視聴済み、購入元、品番、レーベル、シリーズ情報の管理
- [ ] DMM / DLsite 購入情報・作品ページ由来メタデータの取り込み
- [ ] 重複 Work / Release の検出とマージ候補提示

## Contracts and Storage

- [x] Worker HTTP API の OpenAPI 初期 contract
- [x] R2 catalog / sync 用 JSON Schema 初期 contract
- [x] contract validation script
- [x] asset ID、storage key、hash、mime type、byte length の生成規則
- [x] Desktop から contract 形式の Work JSON と sync manifest を出力
- [ ] R2 への Work catalog、manifest、audio、cover、booklet のアップロード
- [ ] manifest の差分更新、世代管理、rollback
- [ ] schema migration と後方互換性ポリシー
- [ ] catalog とローカル DB の整合性チェック・修復

## Worker and Cloud Boundary

- [x] `/health` endpoint
- [x] `/v1/library/manifest` の読み取り
- [x] device registration の実装
- [x] 認証・認可、device token、token rotation
- [x] signed upload URL の実装
- [x] signed download URL の実装
- [x] R2 secrets を Android に置かないアクセス設計
- [ ] upload 完了確認、hash 検証、manifest publish
- [ ] rate limit、監査ログ、エラー形式の contract 化

## Android: Sync, Playback, Search

- [x] Android app scaffold と基本画面
- [x] device registration と初期同期
- [x] manifest 取得、Work JSON 取得、ローカル Room cache
- [x] audio / cover / metadata Asset のオンデマンド取得
- [x] オフライン保存、容量上限、削除ポリシー
- [x] Media3 による実再生、queue、resume、sleep timer
- [x] Work / Release / Track / Creator / Tag の検索・絞り込み
- [x] spoken audio 向けの章・長尺 Track UX
- [x] バックグラウンド同期、失敗再試行、通信量制御
- [ ] Android Auto / Bluetooth / lock screen controls

## Search and Playback Experience

- [ ] 全文検索（title、creator、tag、description、track title）
- [ ] kana / romanization / alias を考慮した検索
- [ ] 最近追加、未再生、途中まで再生、よく聴く Work
- [ ] 再生位置、再生履歴、お気に入り、スキップ履歴
- [ ] 長尺音声向け bookmark / memo
- [ ] playlist または smart collection
- [ ] Track 単位と Work 単位の両方の再生キュー

## Import Sources Beyond CD

- [ ] DLsite 購入作品の metadata / asset 取り込み
- [ ] DMM 購入作品の metadata / asset 取り込み
- [x] ZIP / folder 形式の同人音声・ASMR 取り込み
- [ ] audiobook provider 由来ファイルの取り込み
- [ ] 手動 Work 作成と後からの Asset 追加
- [ ] 既存タグ付き音声ファイルの embedded metadata 読み取り

## Operations and QA

- [x] desktop screenshot capture / flow generation scripts
- [x] android screenshot capture / flow generation scripts
- [x] desktop build script
- [ ] UI 変更時に affected screenshots / flows のみ再生成する運用
- [ ] Desktop の ingest workflow regression tests
- [ ] Worker API tests と OpenAPI contract tests
- [ ] Android sync / playback tests
- [ ] 大容量ライブラリでの性能確認
- [ ] 破損 catalog、欠損 asset、途中 upload への復旧テスト

## 初期優先度案

- [x] P0: Desktop の内部モデルを `contracts/` の Work / Release / Track / Creator / Asset に寄せる
- [x] P0: Desktop から sync manifest と Work JSON を生成する
- [x] P0: Worker の device registration、signed upload、signed download を実装する
- [x] P0: Android で manifest 同期、一覧表示、基本再生まで通す
- [x] P1: CD 取り込みの品質検証、FLAC 化、失敗復旧を入れる
- [x] P1: local folder / ZIP import を入れる
- [x] P1: Tag / Creator role / Work kind の編集 UI を入れる
- [ ] P2: DMM / DLsite import を追加する
- [ ] P2: LLM enrichment と重複解消を入れる
