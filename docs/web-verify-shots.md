# 網頁畫面驗收截圖

改到 `server/` 的網頁（BBS 風格首頁、裝置主控台、`/meridian` 等）之後，可以用 `scripts/web-verify-shots.mjs` 一支指令同時截出桌機（1280x800）與手機（390x844）畫面，也能另外截滑鼠移過或鍵盤焦點停在某個元素上的狀態，方便檢查反白／選中列的對比。

腳本只用 Node 內建模組，並透過 Chrome DevTools Protocol 控制系統上的 Chrome／Chromium（`--headless=new`），不需要安裝 npm 套件。需要 Node 22 以上。

## 用法

```sh
# 正式站首頁與經絡頁，桌機＋手機，輸出到 /tmp/web-verify-shots
node scripts/web-verify-shots.mjs

# 本機伺服器，指定輸出資料夾
node scripts/web-verify-shots.mjs --url http://localhost:8080 --pages /,/meridian --out /tmp/shots

# 滑鼠移到選單項目、鍵盤焦點在連結上，各多截一張
node scripts/web-verify-shots.mjs --pages / --hover 'a[href="/meridian"]' --focus 'a[href="/meridian"]'

# 先點開下載視窗再截圖；截整頁
node scripts/web-verify-shots.mjs --pages / --click '[data-open-download]'
node scripts/web-verify-shots.mjs --pages /meridian --full-page
```

輸出檔名為 `<頁面>-<尺寸>[-hover|-focus].png`，例如 `home-desktop.png`、`meridian-mobile-hover.png`。

## 選項

| 選項 | 說明 |
| --- | --- |
| `--url <網址>` | 網站基底網址，預設正式站 |
| `--pages <清單>` | 要截圖的頁面，逗號分隔，預設 `/,/meridian`；也可寫完整網址 |
| `--out <資料夾>` | 輸出資料夾，預設 `/tmp/web-verify-shots` |
| `--viewports <清單>` | 視窗尺寸，格式 `名稱:寬x高`，預設 `desktop:1280x800,mobile:390x844`；寬度 600 以下會模擬手機 |
| `--hover <選擇器>` | 另外截一張滑鼠移到第一個符合元素上的畫面 |
| `--focus <選擇器>` | 另外截一張鍵盤焦點在符合元素上的畫面 |
| `--click <選擇器>` | 截圖前先點一下第一個符合的元素（例如打開視窗、切換分頁） |
| `--wait <毫秒>` | 頁面載入、字型就緒後再等待的時間，預設 800 |
| `--full-page` | 截整頁 |
| `--timeout <毫秒>` | 單頁載入逾時，預設 60000 |
| `--chrome <路徑>` | 指定 Chrome／Chromium，也可用環境變數 `CHROME_BIN` |

找不到選擇器時會照常截一般畫面，並印出「注意：找不到…」。有頁面開不起來時結束碼為 1，參數錯誤為 2。

## 尋找瀏覽器

依序找：`--chrome`／`CHROME_BIN` → macOS 的 Google Chrome、Chromium → `PATH` 上的 `google-chrome`、`chromium`、`chromium-browser` → Playwright 下載的 Chromium。

## 測試

```sh
node --test server/src/test/js/web-verify-shots.test.mjs
```
