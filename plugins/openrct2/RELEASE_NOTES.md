## 1.0.1

- 執行檔檢查改為依作業系統判斷：macOS 選到 Windows `.exe` 或安裝／壓縮檔時顯示「不可用」並說明原因，可直接選擇 `OpenRCT2.app`；Linux 拒絕 `.exe`，Windows 接受 `.exe`／`.com`
- macOS 選擇執行檔時，檔案與資料夾都會列出，方便選到 `.app`

## 1.0.0

- 新增選用外掛「OpenRCT2 管理器」（需要主程式 4.4.36 以上），純選用延伸模組、不打包任何遊戲素材或執行檔
- 環境與路徑：自動偵測本機 OpenRCT2 執行檔（macOS／Linux／Windows），支援自訂執行檔、使用者資料目錄與 RCT2 原版素材路徑（並可套用到 `config.ini`）
- GOG 素材輔助解檔：內建呼叫本機 `innoextract` 從 GOG 安裝檔解出 RCT2 素材（未安裝時顯示友善提示）
- 樂園存檔管理：掃描 `.park` 與 `.sv6` 存檔、一鍵直接啟動指定樂園或主選單，並支援帶時間戳記備份至 `backups/`
- JS 插件管理：掃描 OpenRCT2 `plugin` 目錄，安全切換 `.js` 腳本啟用／停用狀態，不遺失檔案
