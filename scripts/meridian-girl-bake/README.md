# 經絡模特離線烘焙（OKI-236／#968／#974／#977／#982）

二樓 `meridian-girl-v5.glb` 與 `private-team-2f-acupoints.js` 的產生器，只在本機跑，網站不會用到。

1. 從 git 歷史取回 `c5e41f9^:atlas-src/tcm-3d/`（模型、`anime-points.json`、`teaching.ts`）放到 `../old/`。模型也可只放 `anime-assistant.glb`（不要提交這份來源檔）。
2. `python3 bake.py && python3 write.py`：手臂放下、拿掉制服，把繞身一圈的平口抹胸與完整覆蓋的泳褲畫進皮膚貼圖，貼圖外部化（CSP 不允許 blob:）。輸出複製到 `server/src/main/resources/public/assets/private-team/2f/meridian-girl-v5.glb` 與 `meridian-girl-v5/`。
3. 若只改服裝貼圖、沒動網格，不必重跑穴位投影。若有改比例或姿勢，再跑下面兩步。
4. `python3 points.py`／`points2.py`／`genjs.py`：重投影穴位（本輪不需要）。

需要 numpy、Pillow、pypinyin（只拿來查注音，輸出不含拼音；破音字在 points2.py 的 ZY 表手動校正）。

## 泳裝款式遮罩（#1003）

皮膚底圖與款式遮罩用 `python3 swim_masks.py` 產出（需本機的 `anime-assistant.glb`）。
- `body_skin.webp`：只有皮膚，沒有泳裝（write.py 打進身體貼圖）。
- `swim-masks/mask-a.webp` …：R＝布料、G＝同色略深的邊緣、B＝深淺。不要畫白邊。
加新款時在 `swim_masks.py` 的 `STYLES` 加占用函式，並在 `private-team-2f-swim.js` 的 `SWIM_STYLES` 加一筆；遮罩放到 `assets/private-team/2f/swim/`。不必重投影穴位。
