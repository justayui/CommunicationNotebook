# CommunicationNotebook

> 💡 **デモ環境を公開しています**
> https://d12nypfont1qzd.cloudfront.net/
>
> 以下のデモアカウントですぐにお試しいただけます。新規登録から、ご自身でアカウントを作成してお試しいただくことも可能です。
>
> | 職員ID | パスワード |
> | --- | --- |
> | `E002` | `test123` |
>
> ※ デモ環境のため、登録されているデータはすべて架空のものです。個人情報など実在の情報は入力しないでください。
> ※ デモアカウントは複数の方が共用しています。パスワードの変更はご遠慮ください。
> ※ 手元で動作を確認される場合は、下記のセットアップをご参照ください。

## 概要

小規模の組織内で使用する、連絡ノートアプリ。

エクセルの「誰でも書ける手軽さ」を残しつつ、「情報の埋没・検索性の低さ」というエクセル運用の致命的な欠点をシステムで解決することを目指す。

要件定義は [docs/requirements.md](docs/requirements.md) を参照。

## 技術スタック

### バックエンド

- Java 21
- Spring Boot 4.1.1(Web MVC / Data JPA / Validation / Security)
- Gradle(ビルドツール。Gradle Wrapper同梱のため個別インストール不要)
- Lombok
- PostgreSQL 16
- Flyway(マイグレーション管理)
- springdoc-openapi(API仕様書 / Swagger UI)

認証はSpring Securityによるセッション方式(Cookie)です。無操作30分でセッションが切れます。

### フロントエンド

- React 19
- TypeScript
- Vite
- oxlint(Lint)

### インフラ

- Docker / Docker Compose
  - 開発時: PostgreSQLのみコンテナで起動
  - 全体起動時: フロントエンド(nginx)・バックエンド・PostgreSQLの3コンテナで起動(「コンテナでの起動(全体)」を参照)

## ディレクトリ構成

```
.
├── backend/    # Spring Bootバックエンド(API)
├── frontend/   # React + Viteフロントエンド
├── docs/       # 要件定義などのドキュメント
└── prototype/  # UI/UX検証用の静的プロトタイプ(単体HTML)
```

## 本プロダクトのこだわり・工夫点

### 画面遷移を最小限にするためのAPI設計

手軽さを追求し、閲覧・投稿・コメント・既読・お気に入りを1画面で完結させる設計としました。これをバックエンドで支えるため、以下のように実装しています。

- 一覧API(`GET /api/notes`)は、投稿本文に加えて「お気に入り状態・コメント数・既読状態・既読数」を1つのレスポンスにまとめて返します。画面側が投稿ごとに追加でAPIを呼ぶ必要はありません。
- 投稿件数が増えてもSQLの発行回数が増えない(N+1問題を起こさない)よう、投稿者は `JOIN FETCH` で同時に取得し、コメント数・既読数は `GROUP BY` で一括集計しています。1回の一覧取得で発行するクエリ数は、件数に関係なく一定です。
- キーワード・カテゴリ・お気に入りの絞り込みは、条件の組み合わせによらず1つのAPI（1本の検索クエリ）で処理します。そのため、フロントは入力が変わるたびに同じAPIを呼び直すだけで自動検索を実現できます。

### セキュリティとセッション管理

組織内の連絡事項を扱うため、「許可された人が、許可された操作だけを行える」ことをバックエンド側で保証する設計としました。

- Spring Securityによるセッション認証で、パスワードはBCryptでハッシュ化し、無操作30分でセッションが切れるようにしています。
- ログイン・サインアップ時にセッションIDを新しいものに変更し、セッション固定攻撃を防いでいます。ログイン処理はJSONでやり取りするためControllerで実装しており、標準のログインフィルターが自動で行うこの処理を明示的に呼び出しています。
- CSRFトークンによるCSRF(クロスサイトリクエストフォージェリ)対策を行っています。
  - バックエンドはトークンをCookie(`XSRF-TOKEN`)で発行し、フロントエンドは変更系リクエスト(POST・PUT・DELETE)でその値を `X-XSRF-TOKEN` ヘッダーに付けて送り返します。他のサイトのページからはCookieの値を読めないため、正しいトークンを付けたリクエストを送れません。トークンがない、または一致しないリクエストは403で拒否します。
  - トークンは、ログイン・ログアウト時に破棄して作り直します(ログイン前のトークンをログイン後に使えないようにするため)。フロントエンドは、Cookieにトークンがない場合に発行API(`GET /api/auth/csrf`)を呼んでから送信します。
  - トークンはセッションとは別にCookieで管理しているため、セッション切れの場合は従来どおり401が返ります。
  - 開発時(画面 `localhost:5173`、API `localhost:8080`)もトークンを読み取れるのは、Cookieがポート番号を区別しないためです。画面とAPIを別のドメインに置く構成にする場合は、この方式を見直す必要があります。
- リクエストごとにユーザー情報をDBから読み直すフィルターを追加し、ユーザーの削除や権限の変更が、セッションが切れるのを待たずにすぐ反映されるようにしています。
- 投稿の編集・削除やユーザー管理の権限チェックはService層で行い、APIを直接呼ばれた場合も403を返します。また、最後の管理者は削除できないようにしています。

### CI環境（GitHub Actions）の構築

mainに壊れたコードが入らないよう、PRの作成・更新時にテストとビルドを自動で実行するようにしました。

- バックエンドは `./gradlew test`、フロントエンドはLint・型チェック・ビルドを実行します。
- テストはインメモリDBではなく本番と同じPostgreSQL 16で行い、CIでもサービスコンテナとして起動しています。
- パスワードなどの環境変数はCI専用のダミー値を使用し、ローカルや本番の値とは切り離しています。

## セットアップ

```bash
git clone git@github.com:justayui/CommunicationNotebook.git
cd CommunicationNotebook
```

### DB(PostgreSQL / Docker)

前提: Docker / Docker Compose

```bash
cp .env.example .env   # 初回のみ
docker compose up -d postgres
```

開発時はサービス名 `postgres` を指定してDBのみ起動します。サービス名を省略して `docker compose up -d` とすると、バックエンド・フロントエンドのコンテナも起動します(「コンテナでの起動(全体)」を参照)。

`.env` の `DB_PASSWORD` と `ADMIN_PASSWORD` には、任意のパスワードを設定してください(未設定の場合、DBとバックエンドは起動しません)。`.env` はGit管理外です。

#### 環境変数一覧(リポジトリ直下の `.env`)

`.env` はDocker Composeとバックエンドの両方が参照します。


| 変数名                    | 必須  | 既定値                      | 用途                                                                        |
| ---------------------- | --- | ------------------------ | ------------------------------------------------------------------------- |
| `DB_HOST`              |     | `localhost`              | DBのホスト名(全体起動時はDocker Composeが `postgres` を設定)                             |
| `DB_PORT`              |     | `5432`                   | DBのポート番号                                                                  |
| `DB_NAME`              |     | `communication_notebook` | DB名                                                                       |
| `DB_USER`              |     | `postgres`               | DBのユーザー名                                                                  |
| `DB_PASSWORD`          | ○   | なし                       | DBのパスワード                                                                  |
| `ADMIN_EMPLOYEE_ID`    |     | `E001`                   | 初期管理者の職員ID                                                                |
| `ADMIN_NAME`           |     | `Admin`                  | 初期管理者の氏名                                                                  |
| `ADMIN_PASSWORD`       | ○   | なし                       | 初期管理者のパスワード                                                               |
| `LOG_PATH`             |     | `logs`                   | ログファイルの出力先ディレクトリ(「ログ」を参照)                                                 |
| `CORS_ALLOWED_ORIGINS` |     | `http://localhost:5173`  | CORSで許可するオリジン(カンマ区切りで複数指定可)。空にするとCORSの許可を登録しない(全体起動時はDocker Composeが空を設定) |


`DB_HOST`・`DB_PORT`・`CORS_ALLOWED_ORIGINS` は通常のローカル開発では指定不要です(既定値で動作します)。

#### 初期管理者の作成条件

バックエンド起動時に、以下の条件で初期管理者が自動作成されます。

- 有効な(削除されていない)管理者が1人も存在しない場合のみ、`ADMIN_EMPLOYEE_ID` / `ADMIN_NAME` / `ADMIN_PASSWORD` の値で作成されます。
- 管理者が既に存在する場合は作成されません。そのため、`ADMIN_PASSWORD` を後から変更しても、既存の管理者のパスワードには反映されません。パスワードの変更は画面の「パスワード変更」から行ってください。
- `ADMIN_EMPLOYEE_ID` と同じ職員IDのユーザーが既に存在する場合(一般ユーザー・削除済みユーザーを含む)は、安全のため作成も管理者への昇格も行わず、警告ログを出力します。

DBのパスワードはDBの初回起動時にのみ設定されます。あとから `DB_PASSWORD` を変更する場合は、`docker compose down -v` でデータを削除してから再起動してください(DB内のデータはすべて消えます)。

### バックエンド(Spring Boot)

前提: Java 21、上記PostgreSQLコンテナが起動済みであること

```bash
cd backend
./gradlew bootRun   # Windowsの場合は gradlew.bat bootRun
```

起動後、以下にアクセスして正常起動を確認できます。

[http://localhost:8080/actuator/health](http://localhost:8080/actuator/health)

`{"status":"UP"}` が返れば起動成功です。

API仕様書(Swagger UI)は以下で確認できます。

[http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)

### フロントエンド(React / Vite)

前提: Node.js 20.19以上または22.12以上、上記バックエンドが起動済みであること

```bash
cd frontend
npm install
cp .env.example .env.local   # 任意、既定値で動作します
npm run dev
```

フロントエンドの環境変数(`frontend/.env.local`)は以下のとおりです。


| 変数名                 | 既定値                     | 用途            |
| ------------------- | ----------------------- | ------------- |
| `VITE_API_BASE_URL` | `http://localhost:8080` | バックエンドAPIのURL |


起動後、以下にアクセスするとログイン画面が表示されます。

[http://localhost:5173](http://localhost:5173)

初期管理者アカウントでログインできます。

- 職員ID: `.env` の `ADMIN_EMPLOYEE_ID`(既定値 `E001`)
- パスワード: `.env` の `ADMIN_PASSWORD`

一般ユーザーは、ログイン画面の新規登録から作成してください。

### コンテナでの起動(全体)

デプロイと同じ構成(3コンテナ)で、アプリ全体をDocker Composeで起動できます。Java・Node.jsのインストールは不要です。

```
ブラウザ ──→ frontend(nginx :80) ──/api/・/swagger-ui・/v3/api-docs──→ backend(Spring Boot :8080) ──→ postgres(:5432)
                  └─ それ以外: 画面(ビルド成果物)を返す
```

- 外部に公開するのはfrontend(nginx)の80番ポートのみです。backendはnginx経由でのみアクセスできます。
- 画面とAPIが同じオリジンから配信されるため、CORSは使用しません(`CORS_ALLOWED_ORIGINS` は空が設定されます)。
- 開発時の利便性のため、postgresの5432番ポートは引き続き公開しています(`docker-compose.override.yml` で設定。本番では公開しません。「本番環境での起動」を参照)。
- 投稿日時などはタイムゾーン情報を持たない形式で保存しているため、コンテナの既定(UTC)のままだと時刻が9時間ずれます。そのため、backendのコンテナを日本時間(`TZ=Asia/Tokyo`)で動作するようDockerfileに設定を追加しています。ログの時刻も日本時間になります。

前提: Docker / Docker Compose、`.env` を作成済みであること(「DB(PostgreSQL / Docker)」を参照)

```bash
docker compose up -d --build
```

`--build` を付けると、ソースコードの変更を反映してイメージを作り直します。起動後、以下にアクセスします。


| 用途                 | URL                                                                  |
| ------------------ | -------------------------------------------------------------------- |
| 画面                 | [http://localhost](http://localhost)                                 |
| API仕様書(Swagger UI) | [http://localhost/swagger-ui.html](http://localhost/swagger-ui.html) |


ログイン方法はローカル開発時と同じです(初期管理者アカウント、または新規登録)。DBは開発時と同じ `postgres` コンテナ(同じデータ)を使用します。

```bash
docker compose logs -f backend   # バックエンドのログを表示(Ctrl + Cで終了)
docker compose down              # 停止(DBのデータは残る)
```

- PC側の80番ポートが他のアプリで使用中の場合は、`docker-compose.yml` の `frontend` の `ports` を `"8080:80"` のように変更し、`http://localhost:8080` でアクセスしてください。
- コンテナ内のログファイル(`/app/logs/app.log`)はコンテナを削除すると消えます。確認には `docker compose logs` を使用してください(本番用の設定ではボリュームに保存され、残ります)。
- 開発時(DBのみコンテナ)に戻す場合は、`docker compose down` で停止してから `docker compose up -d postgres` で起動してください。

各コンテナのイメージ定義は以下のとおりです。


| サービス     | 定義ファイル                                                                                | 内容                                              |
| -------- | ------------------------------------------------------------------------------------- | ----------------------------------------------- |
| frontend | [frontend/Dockerfile](frontend/Dockerfile)、[frontend/nginx.conf](frontend/nginx.conf) | Node.jsでビルドし、成果物をnginxで配信。`/api/` などをbackendへ中継 |
| backend  | [backend/Dockerfile](backend/Dockerfile)                                              | JDKで実行可能jarをビルドし、JREのみのイメージで起動                  |
| postgres | (公式イメージ `postgres:16-alpine`)                                                         | DB                                              |

### 本番環境での起動

本番環境(EC2)では、本番用の設定ファイルを重ねて起動します。

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build
```

Composeの設定は以下の3ファイルに分かれています。`docker compose` をファイル指定なしで実行すると `docker-compose.override.yml` が自動で読み込まれ、`-f` でファイルを指定した場合は読み込まれません。

| ファイル | 用途 | 読み込まれるとき |
| --- | --- | --- |
| [docker-compose.yml](docker-compose.yml) | 共通の設定(3コンテナの定義) | 常に |
| [docker-compose.override.yml](docker-compose.override.yml) | 開発用。postgresの5432番ポートを公開 | ファイル指定なしで実行したとき(自動) |
| [docker-compose.prod.yml](docker-compose.prod.yml) | 本番用。下記の設定を追加 | `-f` で指定したとき |

本番用の設定で、開発時から変わる点は以下のとおりです。

- postgresの5432番ポートを公開しません(外部に公開するのはfrontendの80番ポートのみ)。
- 全コンテナに `restart: unless-stopped` を設定しています。手動で停止した場合を除き、サーバーの再起動時や異常終了時に自動で起動し直します。
- Dockerのログ(`docker compose logs` で見られるもの)は、コンテナごとに10MB×3ファイルまでに制限しています。
- backendのログファイル(`/app/logs/app.log`)を名前付きボリューム `backend_logs` に保存し、コンテナを作り直しても残るようにしています。
- メモリ1GBのインスタンス(t3.micro)で動かすため、backendのJVMのヒープ上限を256MB(`JAVA_TOOL_OPTIONS=-Xmx256m`)に制限しています。

停止・ログの確認なども、同じく `-f` を付けて実行します。

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml logs -f backend
docker compose -f docker-compose.yml -f docker-compose.prod.yml down
```

`.env` は本番環境のサーバー上で作成し、`DB_PASSWORD`・`ADMIN_PASSWORD` には開発時とは別の推測されにくい値を設定してください。

#### HTTPS化(CloudFront)

本番環境では、EC2の前段にCloudFrontを置き、HTTPSで公開しています(独自ドメインは使用せず、CloudFrontのドメイン `*.cloudfront.net` の証明書を使用)。

```
ブラウザ ─HTTPS→ CloudFront ─HTTP→ frontend(nginx :80) ─HTTP→ backend(Spring Boot :8080)
```

- EC2のセキュリティグループでは、80番ポートへの接続をCloudFrontからのみに制限しています(AWS管理のプレフィックスリスト `com.amazonaws.global.cloudfront.origin-facing`)。
- CloudFrontからnginxへはHTTPで接続するため、元の通信がHTTPSであることは、CloudFrontが付与する `CloudFront-Forwarded-Proto` ヘッダーで受け取ります。nginxはこれを `X-Forwarded-Proto` としてバックエンドへ渡し([frontend/nginx.conf](frontend/nginx.conf))、バックエンドは `server.forward-headers-strategy=native` で解釈します。これにより、HTTPS経由の通信では以下のようになります。
  - Swagger UIの送信先URLが `https://` になる
  - セッションCookieに `Secure` 属性が付く
- ヘッダーがない場合(ローカルでのコンテナ起動など)は、従来どおりHTTPとして扱います。
- セッションCookieには、環境によらず `SameSite=Lax` を付けています。CSRF対策の主な手段はCSRFトークンですが、補助的な対策として、他のサイトから送られる変更リクエスト(POST・PUT・DELETEなど)にCookieが付かないようにしています。
- CSRFトークン用のCookie(`XSRF-TOKEN`)にも、HTTPS経由の通信では `Secure` 属性が付きます。フロントエンドが値を読み取る必要があるため、`HttpOnly` 属性は付けていません。
- CloudFrontの主な設定: キャッシュポリシー `CachingDisabled`、オリジンリクエストポリシー `AllViewerAndCloudFrontHeaders-2022-06`、レスポンスヘッダーポリシー `SecurityHeadersPolicy`、HTTPからHTTPSへのリダイレクト。


## テスト

### CI(GitHub Actions)

Pull Requestの作成・更新時、およびmainへのpush時に、以下のワークフローが自動実行されます。結果はPull Requestの画面で確認できます。


| ワークフロー                 | 定義ファイル                                                                 | 実行内容                                        |
| ---------------------- | ---------------------------------------------------------------------- | ------------------------------------------- |
| Backend CI with Gradle | [.github/workflows/backend-ci.yml](.github/workflows/backend-ci.yml)   | `./gradlew test`                            |
| Frontend CI            | [.github/workflows/frontend-ci.yml](.github/workflows/frontend-ci.yml) | `npm ci` → `npm run lint` → `npm run build` |


- バックエンドのテストは実際のPostgreSQLに接続するため、ワークフロー内でPostgreSQL 16をサービスコンテナとして起動しています。`DB_PASSWORD`・`ADMIN_PASSWORD` はCI専用のダミー値をワークフロー内で設定しています(ローカルの `.env` や本番環境の値とは無関係です)。
- 変更箇所に関わらず、両方のワークフローが毎回実行されます。

### バックエンド

```bash
cd backend
./gradlew test   # Windowsの場合は gradlew.bat test
```

ローカルで実行する場合は、上記PostgreSQLコンテナが起動済みである必要があります。

### フロントエンド

現時点では自動テスト未整備(主要ユースケースに基づく手動結合テストで確認)。

Lint・ビルドはCIで自動実行されます。ローカルで実行する場合は以下のとおりです。

```bash
cd frontend
npm run lint    # oxlintによる静的解析
npm run build   # 型チェック(tsc)+本番用ビルド(dist/に出力)
```

## ログ

バックエンドのログは、コンソールに加えてファイルにも出力されます(設定: [backend/src/main/resources/logback-spring.xml](backend/src/main/resources/logback-spring.xml))。

- 出力先: `${LOG_PATH}/app.log`(`LOG_PATH` の既定値は `logs` で、起動時のカレントディレクトリからの相対パス。`backend/` で `bootRun` した場合は `backend/logs/app.log`)
- ローテーション: 日付ごと、または1ファイル50MBを超えた時点で `app.yyyy-MM-dd.N.log.gz` に圧縮して切り替え
- 保持期間: 30日分(合計1GBを超えた場合は古いものから削除)
- 出力先を変更する場合は、`.env` または環境変数で `LOG_PATH` を指定してください

エラー発生時は、ステータス・リクエストパス・原因がWARN/ERRORレベルで出力されます。

## 運用メモ

### カテゴリの追加・変更

カテゴリの選択肢は `categories` テーブルで管理しています。管理画面は未実装(将来の拡張候補)のため、追加・変更する場合はFlywayのマイグレーションファイルを新規作成してください。既存のマイグレーションファイルは変更しないでください。

```sql
-- 例: backend/src/main/resources/db/migration/V8__add_category_meeting.sql
INSERT INTO categories (name) VALUES ('会議');
```

バックエンドの次回起動時に自動で適用されます。なお、既存の投稿の `category` は文字列で保持しているため、カテゴリ名を変更・削除しても既存の投稿の表示は変わりません。

## 開発フロー

- 作業はタスクごとにブランチを切って行い、mainへの直接pushはしない。
- 変更はPull Requestを作成し、GitHub上でレビュー・マージする。
- 詳細な運用ルールはチーム内の取り決めに従う。

## ライセンス

社内利用のみ想定(TBD)