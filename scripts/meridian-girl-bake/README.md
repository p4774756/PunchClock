# 經絡少女離線烘焙（OKI-236）

二樓 `meridian-girl-v1.glb` 與 `private-team-2f-acupoints.js` 的產生器，只在本機跑，網站不會用到。

1. 從 git 歷史取回 `c5e41f9^:atlas-src/tcm-3d/`（模型、`anime-points.json`、`teaching.ts`）放到 `../old/`。
2. `python3 bake.py && python3 write.py`：手臂放下、拿掉制服、練習裝畫進皮膚貼圖、貼圖外部化（CSP 不允許 blob:）。
3. `python3 points.py`：舊 83 穴＋膝踝任脈 20 穴 pose 到烘焙後網格（`girl-points.json`）。
4. `python3 points2.py && python3 genjs.py`：以 `meridians.json`（講義轉錄，十二經絡＋任督 151 穴）為準合併、補新穴位置與台灣注音，輸出 `private-team-2f-acupoints.js`。

需要 numpy、Pillow、pypinyin（只拿來查注音，輸出不含拼音；破音字在 points2.py 的 ZY 表手動校正）。
