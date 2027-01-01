# Oki Reef（桌面端：SysHelper）

SysHelper 是 Oki Reef 的 Java 桌面程式（Swing）。排程在本機執行，**一般使用不必自行編譯，也不用在本機啟動伺服器**。

同倉庫另有選用的 Javalin 伺服器，提供公開網站（個人介紹首頁）、裝置管理主控台、雲端狀態回報與好友傳檔中繼。

## 一般使用（不用架 server）

1. 安裝 [Java 11 或以上](https://adoptium.net/)。
2. 下載桌面端 `SysHelper-core.jar`（擇一即可）：
   - [GitHub Releases 最新版](https://github.com/p4774756/PunchClock/releases/latest)（也可直接下載 [SysHelper-core.jar](https://github.com/p4774756/PunchClock/releases/latest/download/SysHelper-core.jar)）
   - 網站下載頁：<https://ping-pong-server-jbot.onrender.com/download>（提供 `SysHelper-core.jar`，約 1.5 MB，只有主程式；啟動後到「工具 → 工具管理」下載需要的工具）
3. 執行：

```bash
java -jar SysHelper-core.jar
```

macOS 的選單列與 Dock 會自動顯示名稱「SysHelper」。第一次開啟若被系統擋下，請在檔案上「右鍵 → 打開」。啟動後到「工具 → 工具管理」，按各工具的「下載安裝」（或「全部安裝」）；不下載也能正常使用連線、設定與更新。

設定了裝置 ID 時，視窗標題為 `SysHelper · <裝置 ID>  v…`；未設定時為 `SysHelper  v…`。預設底部分頁：**首頁、工具、日誌、設定**。已安裝的工具都在「工具 → 我的工具」，可按卡片右上角的小圖釘釘到底部列；例如釘選好友傳檔與 Git 後，底部列為 **首頁、好友傳檔、Git、工具、日誌、設定**。

排程與任務都在本機運作並存於 `~/.punchclock/`，沒有連上伺服器也能新增、啟用與執行。首次使用瀏覽器自動化功能時，Playwright 會另外下載驅動程式。

### 選用：連上雲端（狀態回報／好友傳檔）

雲端連線預設關閉。若要回報狀態或使用好友傳檔，到「設定 → 進階連線」：

1. 填入「裝置 ID」（預設空白，自行替這台電腦取名字）
2. 填入「Server 雲端網址」。目前公開網站為 <https://ping-pong-server-jbot.onrender.com>（桌面端不會自動填入，預設值是本機開發用的 `http://localhost:3000`）
3. 填入管理員提供的「心跳 Token」：管理員的裝置使用與伺服器 `HEARTBEAT_SECRET` 相同的值；一般帳號使用建立帳號時產生的專屬 Token
4. 勾選「啟用連線（選用）」，查看下方狀態列確認連線狀態

裝置 ID 也在「好友傳檔」頁顯示，但要修改請到「設定 → 進階連線」。

## 功能

### 桌面端

- 「工具 → 我的工具 → 定時」：定時開啟指定網址並操作頁面，支援每日排程（可選星期、跳過指定日期）、單次排程、±5 分鐘隨機浮動與立即執行
- 本機持久化（`~/.punchclock/config.json`、`tasks.json`、`schedule-once.json` 等）
- 外觀：可切換外觀主題、選擇首頁插圖（「設定 → 外觀」）
- 好友傳檔（含資料夾 ZIP）、直傳、一對一聊天（需啟用雲端；也可使用好友傳檔頁的內網傳檔）
- 中繼 Proxy 轉發雲端請求（「設定 → 進階連線」）
- 程式更新：到「設定 → 版本」按「檢查更新」（開啟雲端時透過伺服器檢查，未開啟時直接查 GitHub Releases）。有新版本時按「現在更新」，下載到 `~/.punchclock/updates/`，校驗後替換 jar 並重啟；忙碌或即將執行任務時會延後。以 `java -jar` 啟動才會覆寫目前這個 jar。Windows 安裝版（`SysHelper-win.exe`）則寫入 `~/.punchclock/app/SysHelper.jar`，下次開啟時自動選用較新的版本

### 伺服器（選用）

- 公開網站首頁為 BBS 風格的 Oki Reef 個人站台：功能選單加「關於我」卡片；下載頁在 `/download`
- 經絡穴位頁 `/meridian`：十二經絡、任督脈標準 361 穴與經外奇穴共 364 穴，可在 3D 人體模型上瀏覽，另有「經絡規則」「養生功法」（易筋經、八式太極拳）分頁；做成 PWA，加到手機主畫面後可離線查詢
- 裝置狀態顯示、遠端取消全部或單一任務（排程仍須在桌面端本機建立）
- 傳檔暫存約 6 小時
- 5 分鐘無心跳視為離線（SSE 連線正常時桌面端保底心跳為 3 分鐘；SSE 不通則仍為 30 秒輪詢）
- 登入失敗 5 次鎖定 15 分鐘
- 裝置管理主控台：在 `/login` 或 `/console` 輸入帳號和密碼登入。站長帳號 `admin` 使用 `ADMIN_PASSWORD`，可見「裝置」「關於我」「圖庫」「帳號」分頁；站長建立的一般帳號只能看自己的「裝置」

## 架構

```text
┌─────────────────┐   HTTP 心跳 + Bearer    ┌──────────────────┐   REST 取消指令   ┌─────────────┐
│  桌面端          │ ─────────────────────► │  server          │ ◄─────────────── │  管理主控台   │
│  SysHelper      │ ◄── action / actions ── │  (Javalin)       │ ── WS 狀態推送 ─► │  /console   │
└─────────────────┘                        └──────────────────┘                   └─────────────┘
         │                                           │
         │                                           ├── GET /         Oki Reef 首頁
         │                                           ├── /download     SysHelper-core.jar
         │                                           └── /meridian     經絡穴位頁
```

心跳與雲端功能是選用的；未勾選「啟用連線（選用）」時，桌面端可完全單機使用。

**通訊協定：** 桌面端走 HTTP 心跳；主控台用 REST 下指令、WebSocket 只推狀態。路由見 [`server/README.md`](server/README.md)。

| 模組 | 說明 | 技術 |
| ------ | ------ | ------ |
| [`client/`](client/) | 桌面端：排程、好友傳檔、連線與外觀 | Java 11、Swing、Playwright |
| [`server/`](server/) | 伺服器：心跳、網站、主控台 | Java 11、Javalin、WebSocket |
| [`shared/`](shared/) | 共用程式（`PeerFileRules` 等） | Java 11 |

## 操作畫面

### 桌面端

| 首頁 | 工具：定時 |
| ------ | ------ |
| ![首頁](docs/screenshots/home.jpg) | ![工具：定時](docs/screenshots/schedule.jpg) |
| 工具：好友傳檔 | 設定（外觀） |
| ![工具：好友傳檔](docs/screenshots/friends.jpg) | ![設定](docs/screenshots/settings.jpg) |
| 日誌 | |
| ![日誌](docs/screenshots/log.jpg) | |

### 網站

目前首頁是 BBS 風格的 Oki Reef 個人站台：左邊是功能選單（App 下載、裝置主控台），右邊是「關於我」卡片（原本的水族箱與簽到本已移除）；下載頁在 `/download`。

經絡穴位頁 <https://ping-pong-server-jbot.onrender.com/meridian> 收錄十二經絡、任督脈標準 361 穴與經外奇穴共 364 穴，分頁為「3D」「經絡規則」「養生功法」：

- **3D**：預設進入互動 3D 人體模型，可選經絡或用搜尋找穴位；點穴位會顯示詳情（定位、主治、注音、解剖），經絡名旁以講義寫法標出循行方向（胸走手、手走頭、頭走足、足走胸）。右上的「視角」「圖層」「姿勢」「服裝」可切換觀察角度、顯示肌肉／骨骼等圖層、調整姿勢與服裝。
- **養生功法**：「易筋經」與「八式太極拳」由上往下接在同一頁長捲動，頂端兩顆快速跳轉按鈕可捲到各套功法；每一式列出對應經絡、功效、動作要領與呼吸配合，並附 YouTube 示範影片，八式太極拳各式另附影片段落連結。
- **離線使用**：做成 PWA，第一次開啟後會快取頁面、穴位資料與 3D 模型，加到手機主畫面後離線也能查。

| 網站首頁（桌機） | 網站首頁（手機） |
| ------ | ------ |
| ![網站首頁桌機](docs/screenshots/web/home-desktop.jpg) | ![網站首頁手機](docs/screenshots/web/home-mobile.jpg) |

| 下載頁 | 登入 |
| ------ | ------ |
| ![下載桌機](docs/screenshots/web/download-desktop.jpg) | ![登入桌機](docs/screenshots/web/login-desktop.jpg) |
| 主控台 | |
| ![主控台](docs/screenshots/web/console-tasks-desktop.jpg) | |

經絡穴位頁（手機）：

| 3D 穴位詳情 | 養生功法 |
| ------ | ------ |
| ![經絡穴位：3D 穴位詳情](docs/screenshots/web/meridian-detail-mobile.jpg) | ![經絡穴位：養生功法](docs/screenshots/web/meridian-region-mobile.jpg) |

## 自架伺服器／開發者

### 啟動伺服器

前置：JDK 11+、Maven。

```bash
mvn -pl server -am package -DskipTests
java -jar server/target/punchclock-server.jar
```

預設 `http://localhost:3000`。首頁 `/` 是 Oki Reef 個人站台；下載頁在 `/download`；經絡穴位頁在 `/meridian`；管理主控台在 `/console`（或先開 `/login`）。

下載頁目前只提供 `SysHelper-core.jar`；直接開啟 `/download/SysHelper-core.jar`、`/download/SysHelper.jar`、`/download/SysHelper-win.exe` 仍會導向 GitHub 最新 Release。正式發版不再附 `SKLbaby.jar`（#1457）；很舊、只會找 `SKLbaby.jar` 的版本需手動下載一次新版。

### 從原始碼啟動桌面端

只建主程式（與網站下載的版本相同）：

```bash
mvn -pl client -am package -DskipTests
java -jar client/target/SysHelper-core.jar
```

或建含預設外掛的完整版：

```bash
mvn -pl client-dist -am package -DskipTests
java -jar client/target/SysHelper.jar
```

### 外掛（#1361）

身分證產生器、PDF 標籤、Git 快捷與 Patch、定時工作、好友與傳檔這些工具都是獨立的外掛 jar，放在 `~/.punchclock/plugins/`，從「工具 → 我的工具」開啟。經絡穴位不在桌面端，改由網站的 `/meridian` 提供。

| 模組 | 產出 |
| --- | --- |
| `plugin-api/` | 外掛 API（`SysHelperPlugin`、`PluginContext`、`TabOrder`、`PluginSettings`、`PluginTheme`…），會打進主程式 |
| `client/` | `client/target/SysHelper-core.jar`：不含外掛的主程式 |
| `plugins/<名稱>/` | `plugins/<名稱>/target/syshelper-plugin-<id>.jar`，每個外掛一顆；PDFBox 只在 PDF 標籤外掛裡 |
| `client-dist/` | `client/target/SysHelper.jar`：主程式加上 `seed-plugins/` 裡的外掛種子 |

- **載入**：啟動時先套用已下載的外掛更新（`*.jar.new`），再把還沒裝過的種子外掛解出來，最後載入資料夾裡每顆 jar。每顆 jar 都要附 `META-INF/syshelper-plugin.properties`，寫明 id、name、version、minCoreVersion、apiVersion。不相容或壞掉的 jar 會被略過，只在日誌和「工具 → 工具管理」留一行提示，不會跳視窗。
- **刪除**：手動刪掉的外掛不會再被自動裝回來。也可以在「工具 → 工具管理」按該外掛的「移除」，重新啟動後生效；官方外掛之後可再「下載安裝」裝回。
- **更新**：Release 會附上 `SysHelper-core.jar`、完整版 `SysHelper.jar`、各個外掛 jar 和 `plugins.json`。「版本」分頁的「檢查更新」只檢查並更新主程式。外掛到「工具 → 工具管理」按「檢查更新」：會重讀本機外掛資料夾並檢查線上清單（開「啟用連線」走雲端，關閉走 GitHub），有新版的外掛標示「有新版」，由你按「更新」（2 個以上有「全部更新」）才下載並驗證 sha256，通常免重新啟動即可生效；無法直接套用時會提示重新啟動。如果主程式的原始碼摘要跟本機一樣，就不會再下載主程式。
  - 外掛 jar 是可重現建置，原始碼沒改的外掛，sha256 每次發版都不會變。
  - 外掛可以單獨發版（#1543）：清單改讀固定的 [`plugins` Release](https://github.com/p4774756/PunchClock/releases/tag/plugins)，外掛升版不必跟著發主程式。發版方式見 [`docs/releasing.md`](docs/releasing.md)。
  - 改了外掛內容時，記得調高該模組的 `syshelper.plugin.version`。
- **外掛 API v5**（#1581）：`PluginContext` 多了外掛專屬資料夾 `dataDir()`（`~/.punchclock/plugins-data/<id>/`）與簡單設定 `settings()`（原子寫入）、背景工作 `runInBackground(...)`（結果回到畫面執行緒、外掛停止或 App 關閉時自動取消、錯誤只寫日誌）、目前主題 `theme()`／`addThemeListener(...)`。舊位置的資料用 `PluginFiles.adoptLegacy`／`PluginSettings.adoptOnce` 第一次啟動複製過來，舊檔保留。用到的外掛把 `syshelper.plugin.apiVersion` 設 5、`minCoreVersion` 設成含 v5 的主程式版本；舊主程式不會下載這些新版（目前版本照常使用），新版主程式的「工具 → 工具管理」會提示「需先更新主程式」。覆寫 `apiVersion()` 時回傳固定數字，不要回傳 `PluginApi.VERSION`。
- **開發**：本機建出來的主程式版號是 4.0.0。要測試需要較新主程式的外掛時，啟動時加 `-Dsyshelper.plugins.ignoreMinCore=true`。用 `-Dsyshelper.plugins.dir=<路徑>` 可以換外掛資料夾。

本機連線時，在「設定 → 進階連線」填入裝置 ID、Server 雲端網址填 `http://localhost:3000`，心跳 Token 與伺服器 `HEARTBEAT_SECRET` 一致（本機預設 `punchclock-dev-secret`），再勾選「啟用連線（選用）」。

### 受限網路

- **SSL 攔截：** 勾選「信任所有 SSL（僅本機除錯用）」可略過憑證驗證（心跳與中繼共用；啟用雲端時會鎖定）。僅建議在已知有 SSL 攔截的環境使用。
- **Proxy：** 加 `-Djava.net.useSystemProxies=true`，或 `-Dhttps.proxyHost=… -Dhttps.proxyPort=…`。
- **中繼 Proxy：** 先啟用雲端連線，再在「設定 → 進階連線」勾選「分享這台的雲端連線給同事（中繼 Proxy）」（預設埠 `8888`），同一區網的其他裝置把 Server 雲端網址改成 `http://你的IP:8888` 即可轉發。
- **建置抓不到 git-commit plugin：** 命令列加 `-P '!git-commit-time'`，或在網路正常的環境打包 jar 再帶過去。

### 部署

雲端部署 server 後，桌面端在「設定 → 進階連線」填入 HTTPS 網址即可。

**Render（Docker）：** Runtime 選 Docker，`server/Dockerfile`；或使用根目錄 [`render.yaml`](render.yaml)。

| 變數 | 說明 | 預設值 |
| ------ | ------ | -------- |
| `PORT` | 監聽埠 | `3000` |
| `HEARTBEAT_SECRET` | 心跳 Bearer | `punchclock-dev-secret` |
| `ADMIN_PASSWORD` | 主控台站長帳號 `admin` 的密碼（本機可明文；Render 須為 bcrypt 雜湊） | `secret` |
| `PUNCHCLOCK_GITHUB_TOKEN` | 選填；Release 查詢 | （空） |

生產環境請修改 `HEARTBEAT_SECRET` 與 `ADMIN_PASSWORD`。Render 上 `ADMIN_PASSWORD` 不可為明文或開發預設值，須先在本機產生 bcrypt 雜湊後寫入 Render（`render.yaml` 維持 `sync: false`，雜湊勿 commit）：

```bash
mvn -q -pl server -DskipTests test-compile org.codehaus.mojo:exec-maven-plugin:3.5.0:java \
  -Dexec.classpathScope=test -Dexec.mainClass=com.example.server.auth.AdminPasswordHashCli \
  -Dexec.args='你的密碼'
```

`HEARTBEAT_SECRET` 仍為裝置用 Bearer token（明文），格式本次不變。部署後站長須重新登入（舊固定 cookie 會失效）。

正式發版需推 `v*` tag 建立 GitHub Release（見 [`.github/workflows/package-desktop.yml`](.github/workflows/package-desktop.yml)）。只改外掛時改推 `plugin-<id>-v<版號>` tag（見 [`docs/releasing.md`](docs/releasing.md)）。

### 開發測試

```bash
mvn test
mvn -pl client -am test
mvn -pl plugins/pdf-tagger -am test
mvn -pl server -am test
```

**開發狀態回報：** 桌面端勾選「啟用連線（選用）」後，週期性 `POST /api/heartbeat` 會把任務與連線狀態送到伺服器（供主控台顯示）。
