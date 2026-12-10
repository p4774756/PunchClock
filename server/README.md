# server

Oki Reef 遠端監控、公開網站與指令中繼（Java + Javalin）。啟動、部署與環境變數見根目錄 [`README.md`](../README.md)。

Worker 走 HTTP 心跳。主控台以 REST 下指令，WebSocket `/ws/dashboard` 只推 `STATUS_UPDATE`。5 分鐘無心跳視為離線（對齊桌面端 SSE 保底心跳 3 分鐘並留緩衝）。

## 路由

實作在 `ServerApp.registerRoutes`，以及 `web` 套件的 `RelayRoutes`、`ChatRoutes`、`GraffitiRoutes` 等。

| 方法與路徑 | 誰可以呼叫 | 用途 |
| ------------ | ------------ | ------ |
| `GET /` | 任何人 | 個人介紹首頁（#1464） |
| `GET /download`、`GET /download/SysHelper.jar`、`GET /download/SysHelper-core.jar` | 任何人 | 下載頁與 jar 導向（#1457 起不再提供 `app.jar`、`SKLbaby.jar`、`XiaoBaobei.jar` 舊路徑） |
| `GET /download/SysHelper-win.exe` | 任何人 | 302 導向最新 Release 的 Windows 安裝檔（內附 Java，#1492）；Release 沒附時回下載頁 |
| `GET /api/client-update/plugins.json`、`GET /api/client-update/plugins/{file}` | 任何人 | 開雲端的桌面端改由伺服器代抓最新 Release 的外掛清單與清單內外掛 jar（驗 sha256，#1488） |
| `GET /login`、`POST /login` | 瀏覽器 | 登入 |
| `GET /logout` | 任何人 | 說明頁（不會清除 session） |
| `POST /logout` | 已登入＋CSRF | 登出 |
| `GET /console` | 瀏覽器 | 導向 `/?open=tasks` |
| `GET /ping` | 任何人；版號僅已登入 | 存活（Render 健康檢查） |
| `GET /api/graffiti`、`POST /api/graffiti` | 任何人 | 簽到本（首頁「簽到本」按鈕）讀取／張貼 |
| `DELETE /api/graffiti/{id}` | 已登入＋CSRF | 刪除塗鴉 |
| `GET /api/status` | 已登入 | 裝置、資源摘要 |
| `WS /ws/dashboard` | 已登入 | 只推 `STATUS_UPDATE` |
| `WS /ws/bbs` | 免登入（暱稱 `admin` 需管理密碼） | 迷你 BBS：80×24 ANSI 文字畫面，資料存 `/var/data/bbs`（`BBS_STORAGE_DIR` 可改） |
| `POST /api/heartbeat` | Bearer | 桌面端心跳 |
| `GET /api/client/events?deviceId=` | Bearer | SSE 即時提示（`peer-message`／`peer-file`／`device-action`／`friend-presence`，每 25 秒 `: ping`）；桌面端收到後立刻跑一次心跳同步，連不上自動退回輪詢 |
| `POST /api/peer/message` | Bearer | 同事訊息 |
| `GET /api/cloud-saves`、`GET`／`PUT`／`DELETE /api/cloud-saves/{slot}` | Bearer | DOS 外掛的遊戲雲端存檔 ZIP（#1661）：存 `/var/data/saves/<帳號>/<槽位>.zip`（`CLOUD_SAVES_DIR` 可改），槽位白名單 `[A-Za-z0-9._-]{1,64}`、單槽 5 MB、每帳號 50 MB；帳號用 `X-Cloud-Save-Account` 標頭，沒帶為 `default` |
| `GET /api/cloud-games/{platform}`、`GET`／`PUT`／`DELETE /api/cloud-games/{platform}/{id}` | Bearer | 私人雲端遊戲庫（#1665，DOS 與 GB／GBC 共用）：平台只收 `dos`、`gb`，代號白名單 `[A-Za-z0-9._-]{1,64}`；串流上傳下載，存 `/var/data/cloud-games/<platform>/<id>.game`＋中繼資料 JSON（`CLOUD_GAMES_DIR` 可改）；單款 50 MB、全部平台合計 500 MB；DOS 須為合法 ZIP，GB 須為 .gb／.gbc 或內含 ROM 的 ZIP（擋 zip-slip）；名稱用 URL 編碼的 `X-Game-Name` 標頭或 `name` 參數 |
| `POST /api/peer/relay` 與 `/api/peer/relay/{id}/...` | Bearer | 直傳（記憶體轉手） |
| `POST /api/clients/{id}/cancel-schedule` | 已登入＋CSRF | 取消全部排程 |
| `POST /api/clients/{id}/cancel-task/{taskId}` | 已登入＋CSRF | 取消單一任務 |
| `DELETE /api/clients/{id}` | 已登入＋CSRF | 刪除裝置紀錄 |

聊天與直傳只在記憶體，重啟後清空。

未登入請求的 body 上限為 2MB（Bearer 心跳／直傳／雲端存檔／雲端遊戲庫／開發機回報除外）；全站上限仍 64MB。

## 桌面端 jar

心跳帶 `appVersion`。伺服器快取 GitHub `releases/latest`；有較新 Release 且客戶端非 `dev` 時，心跳回應可帶 `update`（`version`、`sha256`、`size`、`path` 等；Release 有 `SysHelper-core.jar` 時一律給主程式，#1488）。`GET /download/SysHelper.jar`、`/download/SysHelper-core.jar` 302 導向最新 Release jar。

下載頁預設提供精簡版 `SysHelper-core.jar`，另有完整版 `SysHelper.jar`（需自行安裝 Java 11 或以上）與 Windows 安裝檔 `SysHelper-win.exe`（內附 Java）。

## 環境變數（Render）

`ADMIN_PASSWORD` 在正式環境必須是 bcrypt 雜湊；產生方式見根目錄 `README.md` 的 `AdminPasswordHashCli` 說明。登入鎖定依可信 IP（`CF-Connecting-IP` 或 `punchclock.trustProxy`）與全站上限；鎖定狀態目前僅記憶體，重啟後歸零。

## 測試

```bash
mvn -pl server -am test
```