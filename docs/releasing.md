# 發版方式（#1543）

SysHelper 分成**主程式**和**外掛**兩種發版。外掛可以自己發版，主程式的 `v4.4.x` 版號只在主程式真的有改時才往上跳。

## 外掛發版（只改了外掛）

### 自動發版（#1601，建議）

1. 在同一個 PR 裡：
   - 把外掛 `plugins/<模組>/pom.xml` 的 `syshelper.plugin.version` 往上加（例如 `1.1.0` → `1.2.0`）。
     版號沒加但內容有變，發版會失敗；版號比現有的舊也會失敗。
     外掛需要較新的主程式時，一併調整 `syshelper.plugin.minCoreVersion`，舊主程式就不會裝到它。
   - 在 `plugins/<模組>/RELEASE_NOTES.md` **最上面**加這個版本的繁體中文條列，一行一條、以 `- ` 開頭：

     ```markdown
     ## 1.2.0

     - 可以多選欄位一次刪除
     - 修正儲存後欄位位置偏移
     ```

     升版但沒寫這段，PR 的 `Java` CI 會失敗並提示怎麼補（`scripts/plugin-auto-release.py check-notes`）。這段會原封不動變成 tag 訊息，
     再進 `plugins.json` 的 `notes`（見下面「Release plugin 做了什麼」）。
2. 合併進 `main`。`Java` CI 通過後，`Auto release plugins` workflow（`.github/workflows/auto-release-plugin.yml`）會自動：
   - 比對 pom 版號與 `plugins` Release 的 `plugins.json`：比清單新，而且 tag `plugin-<id>-v<版號>` 還不存在，就發版；
   - 用 `RELEASE_NOTES.md` 最上面一段當訊息打 annotated tag、推上去，再執行下面的 `Release plugin`；
   - 一次合併多個外掛升版時依序處理，等上一個 `Release plugin` 跑完才發下一個，不會互相覆蓋 `plugins.json`。
3. 不會發的情況（workflow 摘要與 log 會寫原因）：
   - **tag 已存在、但 `plugins.json` 還沒有這個版本**（#1745，代表上次 `Release plugin` 失敗或沒跑完）：不重打 tag，下一次自動發版（任何一次 main 的 `Java` CI 通過）會對既有 tag 重跑 `Release plugin`；那個 tag 已有執行中或排隊中的發版就先跳過。要立刻補發也可以到 Actions 手動執行 `Release plugin`（Run workflow 時 ref 選這個 tag、`plugin` 填外掛 id）。
   - **`plugins.json` 已有這個版本**：什麼都不做（`released`）。
   - **`minCoreVersion` 比最新已發佈的主程式新**：留一則 notice 就結束（外掛會需要新主程式才能裝）。主程式發版完成後，同一個 workflow 會自動再跑一次並補發。
   - **升版沒寫說明**：workflow 失敗並標出是哪個外掛。
4. 想先看會發哪些、不真的發：Actions → `Auto release plugins` → Run workflow → 勾 `dry_run`（可再填 `plugin` 只看一個外掛）。

### 手動發版（照舊可用）

1. 照上面把 `syshelper.plugin.version` 往上加並合併。
2. 在 `main` 上打 annotated tag，tag 訊息寫繁體中文的更新重點（會顯示在「SysHelper 外掛」Release 說明）：

   ```sh
   git fetch origin && git checkout origin/main
   git tag -a plugin-pdf-tagger-v1.2.0 -m "- 可以多選欄位一次刪除"
   git push origin plugin-pdf-tagger-v1.2.0
   ```

   tag 格式是 `plugin-<外掛 id>-v<版號>`，外掛 id 是 pom 裡的 `syshelper.plugin.id`（例如 `pdf-tagger`、`json-sql-formatter`、`schedule`），不一定等於資料夾名稱。
   自動發版也是走這條路，只是由 workflow 代替人打 tag。

### Release plugin 做了什麼

`Release plugin` workflow（`.github/workflows/release-plugin.yml`）會：
   - 確認 tag 版號等於 pom 版號，只建那一個外掛；
   - Build 不用 `mvn -q`，失敗時有完整的 Maven log，並自動重試一次；
   - 把 jar 以帶版號的檔名（例如 `syshelper-plugin-pdf-tagger-1.2.0.jar`）上傳到固定的 [`plugins` Release](https://github.com/p4774756/PunchClock/releases/tag/plugins)；
   - 合併更新那裡的 `plugins.json`：其他外掛保留，`core` 區段照抄最新主程式 Release 的清單；
   - tag 訊息寫進 `plugins.json` 這個外掛項目的 `notes` 欄位（#1602）：每個外掛各自保留自己最新版的說明，不會被別的外掛發版蓋掉；
     `plugins` Release 頁面依外掛分段顯示，App 的「設定 → 外掛」按「檢查更新」後，有新版的外掛列下方會顯示該外掛自己的說明。
     主程式發版不動任何外掛說明；舊清單沒有 `notes` 的項目，合併時會依 `plugin-<id>-v<版號>` tag 訊息自動補上；舊版 App 不認得 `notes` 欄位，行為不變；
   - 不會建立或改動 latest Release。

發版後會跑 `scripts/plugins-release-prune.sh assets --keep 3`（#1745）：每個活躍外掛只保留最近 3 版 jar，`plugins.json` 目前引用的檔案絕不刪；檔名的外掛名稱不在清單裡（已退役或舊命名，例如 `timer`）的 jar 只留清單引用的那幾個。
外掛下架後，可手動執行 `scripts/plugins-release-prune.sh tags`（先加 `--dry-run` 看）刪掉遠端上外掛 id 已不在 `plugins/*/pom.xml` 的 `plugin-<id>-v<版號>` tag；`scripts/plugins-release-prune.sh assets --dry-run <plugins.json>` 可預覽附件清理。

### 下架外掛

外掛從 repo 拿掉模組後，線上 `plugins.json` 不會自己少一項（合併只會保留舊項目）。要把它從清單移除，在 `scripts/plugins-retired.txt` 加一行外掛 id：
`Release plugin` 與主程式發版的 `plugins-release-merge.sh` 合併時都會把這些 id 從清單拿掉，之後的發版也不會再加回來。
已安裝的使用者不受影響：更新流程只看清單裡有的外掛，所以只是不再有更新，已裝的 jar 原樣保留（不會被刪、也不報錯）。
清單少掉的外掛 jar 會在下一次外掛發版的清理步驟（`plugins-release-prune.sh assets`）被刪掉。

檢查：<https://github.com/p4774756/PunchClock/releases/download/plugins/plugins.json> 出現新版號；開連線的 App 透過網站 `/api/client-update/plugins.json`，約 3 分鐘內就看得到。

也可以在 GitHub Actions 手動執行 `Release plugin`，`plugin` 填外掛 id（用所選分支的 pom 版號發版），或填 `all`：把最新主程式 Release 附的外掛全部同步到 `plugins` Release（第一次建立或修復用）。

## 主程式發版（主程式有改）

1. **先寫發版說明（#1746）**：在 `client/RELEASE_NOTES.md` **最上面**加這個版本的繁體中文條列（比照外掛的 `RELEASE_NOTES.md`），一行一條、以 `- ` 開頭，只寫**主程式核心**的變動，**不要**寫外掛專屬變動（外掛在「設定 → 外掛」獨立更新）。用詞保持中性，不能出現「打卡」：

   ```markdown
   ## 4.4.46

   - 「設定 → 外掛」新增某某功能（#1234）
   - 修正某某情況下的當機（#1235）
   ```

   這份說明隨功能 PR 一起寫最順；PR 的 `Java` CI 會檢查檔案最上面一段格式正確（`scripts/core-release-notes.py top`）。
   推 tag 之前可以先自己確認：`python3 scripts/core-release-notes.py check v4.4.46`，並用 `notes v4.4.46` 預覽 Release 會長什麼樣。
2. 推 `v<版號>` tag（例如 `v4.4.46`），`Package desktop installers` workflow 會建 Release（標成 latest），上傳 `SysHelper.jar`、`SysHelper-core.jar`、外掛 jar、`plugins.json` 和 `SysHelper-win.exe`。
   - Release 說明**自動**取自 `client/RELEASE_NOTES.md` 這個版本的段落（App 內更新器顯示的就是它），不再用固定樣板。
   - **找不到該版本段落（或沒有條列、用詞不合規）時，workflow 在建置前就失敗**並提示怎麼補，不會發出樣板說明。補法：在 main 補上段落，再刪掉並重推 tag（`git push origin :refs/tags/v4.4.46`、`git tag -f v4.4.46 <新的 commit>`、`git push origin v4.4.46`）。
   - 如果 Release 已經存在（例如手動先建好），workflow 不會動它的說明；要改就用 `gh release edit v4.4.46 --notes-file notes.md`。
3. 接著它會同步 `plugins` Release 的 `plugins.json`：`core` 區段換成這版，外掛只有版號比 `plugins` Release 上的新才換成這版附的 jar，其餘保留。

## App 從哪裡讀外掛清單

- **開連線**：問網站 `/api/client-update/plugins.json`。網站先抓 `plugins` Release 的清單，抓不到才退回最新主程式 Release 附的清單，快取 3 分鐘。
- **關連線**：直接讀 `plugins` Release 的 `plugins.json`，抓不到才退回最新主程式 Release 附的清單。
- 外掛下載一律驗 sha256，網址只收 GitHub Release；`minCoreVersion` 比本機主程式新的外掛不會裝。
- 發版防呆（#1642，`scripts/plugins-release-check.sh`）：上傳前只選清單 url 與 sha256 都對得上的 jar（keep 模式保留舊條目時絕不 `--clobber` 蓋掉同名舊檔）；發完 `Verify` 逐一下載清單裡每個外掛，實測 sha256 與 size 跟 `plugins.json` 一致，否則 workflow 失敗。
- 主程式原始碼摘要（`core.sourceDigest`）跟本機一樣時，不會提示主程式更新。

### 過渡期

4.4.31 以前的 App 關連線時只讀最新主程式 Release 附的清單，所以要等下一次主程式發版才看得到單獨發版的外掛；開連線的 App 不受影響。升到 4.4.32 之後就不用等。
