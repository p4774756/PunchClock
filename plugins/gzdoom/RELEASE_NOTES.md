## 1.0.0

- 新增獨立外掛「毀滅戰士」：用 GZDoom 開源引擎玩經典 2.5D 射擊，遊戲開在獨立視窗，預設視窗化、靜音，不跳窗、不搶焦點
- 第一次啟動自動從 GZDoom 官方 GitHub Release（g4.14.2）下載引擎：Windows x64 與 macOS（Universal，Intel Mac 的 macOS 12 也能跑），macOS 自動補執行權限並解除隔離；也可以用「匯入引擎檔…」安裝自己下載的官方 zip
- 遊戲資料可匯入自備的 GOG／Steam 版 DOOM.WAD、DOOM2.WAD、PLUTONIA.WAD、TNT.WAD、HERETIC.WAD、HEXEN.WAD 等（可選檔案或整個遊戲資料夾，多組可從選單切換）；沒有的話可一鍵「下載免費 Freedoom」第一部與第二部
- 下載引擎或 Freedoom 時，狀態列右邊有「取消下載」按鈕，取消後立即停止並清掉下載到一半的檔案
- 雲端存檔槽（存檔一～三）同步每組遊戲資料各自的存檔，選單顯示最後更新時間與檔數，不會上傳大型 WAD 檔；遊戲結束時存檔有變會自動上傳
