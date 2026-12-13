# acupoints-bake（#1462）

把舊經絡頁（#1400 移除前）的 164 穴轉成「穴位查找」外掛用的平面座標與壓縮人形圖。

```sh
python3 scripts/acupoints-bake/bake.py                      # 重新產生外掛資源
python3 scripts/acupoints-bake/bake.py --debug-dir /tmp/acu  # 另外輸出標好代碼的除錯圖
```

- 需要 Python 3、numpy、Pillow、scipy；舊資料與舊 3D 模特直接用 `git show ff4faf32^:...` 讀。
- `figures/front.jpg`、`back.jpg`：人形圖原檔（AI 產圖定稿，白底、掌心朝前）。
- `regions.py`：講義「陸、基準穴」12 區、背俞口訣順序、經絡順序與短名。
- 輸出到 `server/src/main/resources/public/meridian-data/`：`acupoints.json`、`figure-front.jpg`、`figure-back.jpg`。
- 點位只求大致正確（舊模特正交投影＋身體地標分段對應，最後把貼邊的點往內推），精確位置以取穴文字為準。

## 特寫圖與經絡線（#1490、#1841）

```sh
python3 scripts/acupoints-bake/closeups.py [--debug-dir DIR]   # 特寫圖與穴位標點（在 bake.py 之後）
python3 scripts/acupoints-bake/routes.py   [--debug-dir DIR]   # 經絡線的轉折點、斷點與膀胱經內外線（在 closeups.py 之後）
```

- `routes.py` 會呼叫 `dump-chains.mjs`（直接用網頁的 `buildRoute`）取得每張圖上相鄰穴位的配對；直線全程在身體裡就不加點，否則在身體遮罩上找避開邊緣的路徑存成 `routes[view][經絡].vias`，繞到別面的段落存成 `breaks`。
- 自動結果不貼身或解剖上要繞背的地方，在 `routes.py` 的 `MANUAL` 手動指定（圖片像素座標、只寫畫面左半邊，右側自動鏡射）。
- `--debug-dir` 另外輸出每條經絡的檢查圖，並列出平滑曲線取樣點掉到白底的經絡。
- 網頁端用平滑三次貝茲曲線連起每個穴位與轉折點，不再兩點一直線。
