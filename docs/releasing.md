# 發版方式（#1543）

SysHelper 分成**主程式**和**外掛**兩種發版。外掛可以自己發版，主程式的 `v4.4.x` 版號只在主程式真的有改時才往上跳。

## 外掛發版（只改了外掛）

1. 把外掛 `plugins/<模組>/pom.xml` 的 `syshelper.plugin.version` 往上加（例如 `1.1.0` → `1.2.0`），跟程式一起合併進 `main`。
   - 版號沒加但內容有變，發版會失敗；版號比現有的舊也會失敗。
   - 外掛需要較新的主程式時，記得一併調整 `syshelper.plugin.minCoreVersion`，舊主程式就不會裝到它。
2. 在 `main` 上打 annotated tag，tag 訊息寫繁體中文的更新重點（會顯示在「SysHelper 外掛」Release 說明）：

   ```sh
   git fetch origin && git checkout origin/main
   git tag -a plugin-pdf-tagger-v1.2.0 -m "- 可以多選欄位一次刪除"
   git push origin plugin-pdf-tagger-v1.2.0
   ```

   tag 格式是 `plugin-<外掛 id>-v<版號>`，外掛 id 是 pom 裡的 `syshelper.plugin.id`（例如 `pdf-tagger`、`pixel-aquarium`、`json-sql-formatter`、`schedule`），不一定等於資料夾名稱。
3. `Release plugin` workflow（`.github/workflows/release-plugin.yml`）會：
   - 確認 tag 版號等於 pom 版號，只建那一個外掛；
   - 把 jar 以帶版號的檔名（例如 `syshelper-plugin-pdf-tagger-1.2.0.jar`）上傳到固定的 [`plugins` Release](https://github.com/p4774756/PunchClock/releases/tag/plugins)；
   - 合併更新那裡的 `plugins.json`：其他外掛保留，`core` 區段照抄最新主程式 Release 的清單；
   - tag 訊息寫進 `plugins.json` 這個外掛項目的 `notes` 欄位（#1602）：每個外掛各自保留自己最新版的說明，不會被別的外掛發版蓋掉；
     `plugins` Release 頁面依外掛分段顯示，App 的「設定 → 外掛」按「檢查更新」後，有新版的外掛列下方會顯示該外掛自己的說明。
     主程式發版不動任何外掛說明；舊清單沒有 `notes` 的項目，合併時會依 `plugin-<id>-v<版號>` tag 訊息自動補上；舊版 App 不認得 `notes` 欄位，行為不變；
   - 不會建立或改動 latest Release。
4. 檢查：<https://github.com/p4774756/PunchClock/releases/download/plugins/plugins.json> 出現新版號；開連線的 App 透過網站 `/api/client-update/plugins.json`，約 3 分鐘內就看得到。

也可以在 GitHub Actions 手動執行 `Release plugin`，`plugin` 填外掛 id（用所選分支的 pom 版號發版），或填 `all`：把最新主程式 Release 附的外掛全部同步到 `plugins` Release（第一次建立或修復用）。

## 主程式發版（主程式有改）

1. 推 `v<版號>` tag（例如 `v4.4.32`），`Package desktop installers` workflow 會建 Release（標成 latest），上傳 `SysHelper.jar`、`SysHelper-core.jar`、外掛 jar、`plugins.json` 和 `SysHelper-win.exe`。
2. 接著它會同步 `plugins` Release 的 `plugins.json`：`core` 區段換成這版，外掛只有版號比 `plugins` Release 上的新才換成這版附的 jar，其餘保留。
3. 用繁體中文條列這次的改動，寫進 Release 說明（App 內更新會顯示）：

   ```sh
   gh release edit v4.4.32 --notes-file notes.md
   ```

## App 從哪裡讀外掛清單

- **開連線**：問網站 `/api/client-update/plugins.json`。網站先抓 `plugins` Release 的清單，抓不到才退回最新主程式 Release 附的清單，快取 3 分鐘。
- **關連線**：直接讀 `plugins` Release 的 `plugins.json`，抓不到才退回最新主程式 Release 附的清單。
- 外掛下載一律驗 sha256，網址只收 GitHub Release；`minCoreVersion` 比本機主程式新的外掛不會裝。
- 主程式原始碼摘要（`core.sourceDigest`）跟本機一樣時，不會提示主程式更新。

### 過渡期

4.4.31 以前的 App 關連線時只讀最新主程式 Release 附的清單，所以要等下一次主程式發版才看得到單獨發版的外掛；開連線的 App 不受影響。升到 4.4.32 之後就不用等。
