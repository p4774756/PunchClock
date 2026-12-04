# PunchClock（桌面端：SysHelper）

SysHelper 是 PunchClock 的 Java 桌面程式（Swing）。排程在本機執行，**一般使用不必自行編譯，也不用在本機啟動伺服器**。

同倉庫另有選用的 Javalin 伺服器，提供公開網站（復古像素風水族箱）、裝置管理主控台、雲端狀態回報與好友傳檔中繼。

## 一般使用（不用架 server）

1. 安裝 [Java 11 或以上](https://adoptium.net/)。
2. 下載桌面端 `SysHelper.jar`（擇一即可）：
   - [GitHub Releases 最新版](https://github.com/p4774756/PunchClock/releases/latest)（也可直接下載 [SysHelper.jar](https://github.com/p4774756/PunchClock/releases/latest/download/SysHelper.jar)）
   - 網站下載頁：<https://ping-pong-server-jbot.onrender.com/download>
3. 執行：

```bash
java -jar SysHelper.jar
```

macOS 若要在 Dock 顯示名稱「SysHelper」，可用 `java -Xdock:name=SysHelper -jar SysHelper.jar`。第一次開啟若被系統擋下，請在檔案上「右鍵 → 打開」。

視窗標題為 `SysHelper · <裝置 ID>  v…`。側欄分頁：**首頁、排程、好友傳檔、日誌、設定**。

排程與任務都在本機運作並存於 `~/.punchclock/tasks.json`，沒有連上伺服器也能新增、啟用與執行。首次使用瀏覽器自動化功能時，Playwright 會另外下載驅動程式。

### 選用：連上雲端（狀態回報／好友傳檔）

雲端連線預設關閉。若要回報狀態、使用好友傳檔，或從設定頁檢查更新，到「設定 → 連線」：

1. 勾選「啟用雲端單向狀態回報」
2. 填入伺服器網址。目前公開網站為 <https://ping-pong-server-jbot.onrender.com>（桌面端不會自動填入，預設值是本機開發用的 `http://localhost:3000`）
3. 填入管理員提供的心跳 Token（需與伺服器的 `HEARTBEAT_SECRET` 相同）
4. 按「測試連線」確認成功

裝置 ID 在「好友傳檔」分頁設定（預設 `company-worker`）。

## 功能

### 桌面端

- 多任務排程（單次／批量週一至週五）、±5 分鐘隨機浮動、編輯與立即執行
- 本機持久化（`~/.punchclock/tasks.json`）
- 外觀：迷你模式、Dock 圖示、私房相簿
- 同事傳檔（含資料夾 ZIP）、直傳、一對一聊天（需啟用雲端）
- 中繼 Proxy 轉發雲端請求（「設定 → 連線」）
- 程式更新：到「設定 → 關於」按「檢查更新」（需先啟用雲端）。有新版本時按「現在更新」，下載到 `~/.punchclock/updates/`，校驗後替換 jar 並重啟；忙碌或即將執行任務時會延後。以 `java -jar` 啟動才會覆寫目前這個 jar。舊的安裝版（`.dmg`／`.exe`，目前正式發行已不再打包）則寫入 `~/.sklbaby/app/SKLbaby.jar`

### 伺服器（選用）

- 公開網站首頁為復古像素風「像素水族箱」；下載頁在 `/download`
- 裝置狀態顯示、遠端取消全部或單一任務（排程仍須在桌面端本機建立）
- 傳檔暫存約 6 小時
- 5 分鐘無心跳視為離線（SSE 連線正常時桌面端保底心跳為 3 分鐘；SSE 不通則仍為 30 秒輪詢）
- 登入失敗 5 次鎖定 15 分鐘
- 裝置管理主控台：`/login` 登入後進 `/console`（分頁為「裝置」「施工進度」；登入後另有 PDF 標籤工具）。仍為共用管理員密碼（`ADMIN_PASSWORD`）

## 架構

```text
┌─────────────────┐   HTTP 心跳 + Bearer    ┌──────────────────┐   REST 取消指令   ┌─────────────┐
│  桌面端          │ ─────────────────────► │  server          │ ◄─────────────── │  管理主控台   │
│  SysHelper.jar  │ ◄── action / actions ── │  (Javalin)       │ ── WS 狀態推送 ─► │  /console   │
└─────────────────┘                        └──────────────────┘                   └─────────────┘
         │                                           │
         │                                           ├── GET /         像素水族箱
         │                                           └── /download     SysHelper.jar
```

心跳與雲端功能是選用的；未勾選「啟用雲端單向狀態回報」時，桌面端可完全單機使用。

**通訊協定：** 桌面端走 HTTP 心跳；主控台用 REST 下指令、WebSocket 只推狀態。路由見 [`server/README.md`](server/README.md)。

| 模組 | 說明 | 技術 |
| ------ | ------ | ------ |
| [`client/`](client/) | 桌面端：排程、好友傳檔、連線與外觀 | Java 11、Swing、Playwright |
| [`server/`](server/) | 伺服器：心跳、網站、主控台 | Java 11、Javalin、WebSocket |
| [`shared/`](shared/) | 共用程式（`PeerFileRules` 等） | Java 11 |

## 操作畫面

### 桌面端

| 首頁 | 排程 |
| ------ | ------ |
| ![首頁](docs/screenshots/home.jpg) | ![排程](docs/screenshots/schedule.jpg) |
| 好友傳檔 | 設定（外觀） |
| ![好友傳檔](docs/screenshots/friends.jpg) | ![設定](docs/screenshots/settings.jpg) |
| 日誌 | 迷你模式 |
| ![日誌](docs/screenshots/log.jpg) | ![迷你模式](docs/screenshots/mini.jpg) |

### 網站

目前首頁是像素水族箱，下載頁在 `/download`。下列截圖可能尚未更新到現況，僅供參考。

| 網站（舊畫面） | 下載頁 |
| ------ | ------ |
| ![網站桌機](docs/screenshots/web/office-desktop.jpg) | ![下載桌機](docs/screenshots/web/download-desktop.jpg) |
| 登入 | 主控台 |
| ![登入桌機](docs/screenshots/web/login-desktop.jpg) | ![主控台](docs/screenshots/web/console-tasks-desktop.jpg) |

手機版範例：![網站手機](docs/screenshots/web/office-mobile.jpg)

## 自架伺服器／開發者

### 啟動伺服器

前置：JDK 11+、Maven。

```bash
mvn -pl server -am package -DskipTests
java -jar server/target/punchclock-server.jar
```

預設 `http://localhost:3000`。首頁 `/` 是像素水族箱；下載頁在 `/download`；管理主控台在 `/console`（或先開 `/login`）。

網站下載頁與 `/download/SysHelper.jar`（以及相容舊路徑 `/download/app.jar`、`/download/SKLbaby.jar`、`/download/XiaoBaobei.jar`）會導向 GitHub 最新 Release。正式發版會同時上傳 `SysHelper.jar` 與內容相同的 `SKLbaby.jar`，讓舊版更新器仍能升級。

### 從原始碼啟動桌面端

```bash
mvn -pl client -am package -DskipTests
java -jar client/target/SysHelper.jar
```

本機連線時，在「設定 → 連線」勾選雲端、Server 網址填 `http://localhost:3000`，心跳 Token 與伺服器 `HEARTBEAT_SECRET` 一致（本機預設 `punchclock-dev-secret`）。

### 公司受限網路

- **SSL 攔截：** 勾選「信任所有 SSL（除錯）」可略過憑證驗證（心跳與中繼共用；啟用雲端時會鎖定）。僅建議在已知有 SSL 攔截的環境使用。
- **Proxy：** 加 `-Djava.net.useSystemProxies=true`，或 `-Dhttps.proxyHost=… -Dhttps.proxyPort=…`。
- **中繼 Proxy：** 「設定 → 連線」勾選後（預設埠 `8888`），同事把 Server 網址改成 `http://你的IP:8888` 即可轉發。
- **建置抓不到 git-commit plugin：** 命令列加 `-P '!git-commit-time'`，或在網路正常的環境打包 jar 再帶過去。

### 部署

雲端部署 server 後，桌面端在「設定 → 連線」填入 HTTPS 網址即可。

**Render（Docker）：** Runtime 選 Docker，`server/Dockerfile`；或使用根目錄 [`render.yaml`](render.yaml)。

| 變數 | 說明 | 預設值 |
| ------ | ------ | -------- |
| `PORT` | 監聽埠 | `3000` |
| `HEARTBEAT_SECRET` | 心跳 Bearer | `punchclock-dev-secret` |
| `ADMIN_PASSWORD` | 主控台密碼（本機可明文；Render 須為 bcrypt 雜湊） | `secret` |
| `PUNCHCLOCK_GITHUB_TOKEN` | 選填；Release 查詢與路線圖 API | （空） |

生產環境請修改 `HEARTBEAT_SECRET` 與 `ADMIN_PASSWORD`。Render 上 `ADMIN_PASSWORD` 不可為明文或開發預設值，須先在本機產生 bcrypt 雜湊後寫入 Render（`render.yaml` 維持 `sync: false`，雜湊勿 commit）：

```bash
mvn -q -pl server -DskipTests test-compile org.codehaus.mojo:exec-maven-plugin:3.5.0:java \
  -Dexec.classpathScope=test -Dexec.mainClass=com.example.server.auth.AdminPasswordHashCli \
  -Dexec.args='你的密碼'
```

`HEARTBEAT_SECRET` 仍為裝置用 Bearer token（明文），格式本次不變。部署後站長須重新登入（舊固定 cookie 會失效）。

正式發版需推 `v*` tag 建立 GitHub Release（見 [`.github/workflows/package-desktop.yml`](.github/workflows/package-desktop.yml)）。

### 開發測試

```bash
mvn test
mvn -pl client -am test
mvn -pl server -am test
```

**開發狀態回報：** 桌面端啟用「雲端單向狀態回報」後，週期性 `POST /api/heartbeat` 會把任務與連線狀態送到伺服器（供主控台顯示）。開發筆電另可用 [`scripts/dev-heartbeat.sh`](scripts/dev-heartbeat.sh)（設定 `~/.punchclock/dev-status.env`）向遠端 dev-machines API 回報目前 issue／分支與 agent 是否在跑。
