# 主要頁面基準截圖（#1618）

CI 的 `ui checks (visual + plugin compat)` job（ubuntu-24.04＋fonts-noto-cjk）會跑各模組的 `*VisualShotsTest`，
把截圖跟這個資料夾的 PNG 逐像素比對（`scripts/visual-baseline.py compare`）。超過門檻就失敗，
並上傳 `visual-diff` 成品（左：基準、中：這次、右：紅色標出差異）。

畫面是刻意改的時候：

1. 下載該次 CI 的 `visual-actual` 成品並解壓到例如 `/tmp/visual-actual`
2. `python3 scripts/visual-baseline.py update --actual /tmp/visual-actual`
3. 把更新後的 PNG 跟 PR 一起提交

本機也能產生截圖（`-Dvisual.out=<資料夾>`），但字型渲染跟 CI 不同，基準圖請以 CI 成品為準。

`thresholds.json` 可以替單張圖放寬門檻（例如共養缸魚的位置每次隨機，放寬到 3%）。
