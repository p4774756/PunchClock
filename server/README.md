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
| `GET /api/aquarium/stream` | 任何人 | App 水族館外掛跨裝置同步（SSE：`viewers` 人數、`action` 互動、`sub` 潛水艇狀態；記憶體、上限 200 連線） |
| `POST /api/aquarium/events` | 任何人 | 送出 `{clientId,type,x,y}`（`feed`／`bubble`／`poke`／`scrub`，x／y 0~1），每 client 每秒 8 次，超過回 429；`feed` 可帶 `foodType`（`flake`／`shrimp`／`algae`，預設 `flake`），會記進全站共養成長 |
| `POST /api/aquarium/sub` | 任何人 | #1360 全站唯一一艘潛水艇的駕駛：`{clientId,action:claim｜pose｜release,nx,u,vx,vy,dir,input}`（相對座標 0~1）；同一時間只有一位駕駛，別人 claim／pose 回 409，駕駛 25 秒沒有 `input:true` 就自動交還；回應與 SSE `sub` 事件帶 `role`（`me`／`other`／`free`），每 client 每秒 12 次 |
| `GET /api/aquarium/state` | 任何人 | 全站共養魚缸狀態（#1235：每隻生物的物種、世代、出生、壽命、餵食次數、花色、階段，與水質）；SSE 另推 `tank`（整缸）與 `notice`（老去／孵化／稀客／放魚提示） |
| `POST /api/aquarium/fish` | 任何人 | 放一隻新幼魚 `{species,clientId?}`：缸上限 14 隻與各物種上限（滿了回 409）；同 IP／分頁 15 秒一次、10 分鐘最多 4 次（回 429）。狀態存 `AQUARIUM_STORAGE_DIR`／`/var/data/aquarium`／`~/.punchclock/aquarium` 的 `state.json` |
| `POST /api/dev-machines/heartbeat` | Bearer（`DEV_STATUS_TOKEN`） | 開發機回報 |
| `GET /api/status` | 已登入 | 裝置、資源摘要 |
| `WS /ws/dashboard` | 已登入 | 只推 `STATUS_UPDATE` |
| `POST /api/heartbeat` | Bearer | 桌面端心跳 |
| `GET /api/client/events?deviceId=` | Bearer | SSE 即時提示（`peer-message`／`peer-file`／`device-action`／`friend-presence`，每 25 秒 `: ping`）；桌面端收到後立刻跑一次心跳同步，連不上自動退回輪詢 |
| `POST /api/peer/message` | Bearer | 同事訊息 |
| `POST /api/peer/relay` 與 `/api/peer/relay/{id}/...` | Bearer | 直傳（記憶體轉手） |
| `POST /api/clients/{id}/cancel-schedule` | 已登入＋CSRF | 取消全部排程 |
| `POST /api/clients/{id}/cancel-task/{taskId}` | 已登入＋CSRF | 取消單一任務 |
| `DELETE /api/clients/{id}` | 已登入＋CSRF | 刪除裝置紀錄 |

聊天與直傳只在記憶體，重啟後清空。

未登入請求的 body 上限為 2MB（Bearer 心跳／直傳／開發機回報除外）；全站上限仍 64MB。

## 桌面端 jar

心跳帶 `appVersion`。伺服器快取 GitHub `releases/latest`；有較新 Release 且客戶端非 `dev` 時，心跳回應可帶 `update`（`version`、`sha256`、`size`、`path` 等；Release 有 `SysHelper-core.jar` 時一律給主程式，#1488）。`GET /download/SysHelper.jar`、`/download/SysHelper-core.jar` 302 導向最新 Release jar。

下載頁預設提供精簡版 `SysHelper-core.jar`，另有完整版 `SysHelper.jar`（需自行安裝 Java 11 或以上）與 Windows 安裝檔 `SysHelper-win.exe`（內附 Java）。

## 環境變數（Render）

`ADMIN_PASSWORD` 在正式環境必須是 bcrypt 雜湊；產生方式見根目錄 `README.md` 的 `AdminPasswordHashCli` 說明。登入鎖定依可信 IP（`CF-Connecting-IP` 或 `punchclock.trustProxy`）與全站上限；鎖定狀態目前僅記憶體，重啟後歸零。

## 測試

```bash
mvn -pl server -am test
```