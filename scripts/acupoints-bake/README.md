# acupoints-bake（#1462）

把舊經絡頁（#1400 移除前）的 164 穴轉成「穴位查找」外掛用的平面座標與壓縮人形圖。

```sh
python3 scripts/acupoints-bake/bake.py                      # 重新產生外掛資源
python3 scripts/acupoints-bake/bake.py --debug-dir /tmp/acu  # 另外輸出標好代碼的除錯圖
```

- 需要 Python 3、numpy、Pillow、scipy；舊資料與舊 3D 模特直接用 `git show ff4faf32^:...` 讀。
- `figures/front.jpg`、`back.jpg`：人形圖原檔（AI 產圖定稿，白底、掌心朝前）。
- `regions.py`：講義「陸、基準穴」12 區、背俞口訣順序、經絡順序與短名。
- 輸出到 `plugins/acupoints/src/main/resources/com/example/plugin/acupoints/`：`acupoints.json`、`figure-front.jpg`、`figure-back.jpg`。
- 點位只求大致正確（舊模特正交投影＋身體地標分段對應，最後把貼邊的點往內推），精確位置以取穴文字為準。
