# 經絡模特：MakeHuman 骨架版 v2（#1299、#1366 寫實升級）

`server/src/main/resources/public/assets/private-team/2f/meridian-mh-v2.glb`（＋`meridian-mh-v2/t00–t07.webp`）的產生器，只在本機跑。
`build_all.sh` 一次跑完全部步驟。

## 來源與授權（全部 CC0 或原創）

- **MakeHuman / MPFB 2.0.18**（Blender 擴充，extensions.blender.org `mpfb` 2.0.18，build 20261010）。
- **MakeHuman 系統素材包** `makehuman_system_assets_cc0.zip`（files2.makehumancommunity.org/asset_packs/makehuman_system_assets/），
  素材檔頭與 `packs/makehuman_system_assets.json` 都標明 **CC0**（2020 年 9 月由 Data Collection AB 等釋出）。
  用到：基礎人體與臉部／身形 targets、`young_asian_female` 皮膚（只取底色，之後調色並程序繪製妝）、`high-poly` 眼睛、`eyebrow001`、`eyelashes01`、
  `shoes05` 球鞋（貼圖去色變白）、`game_engine` 骨架。**不再用** `long01` 長髮與 `female_sportsuit01`（遊戲感太重）。
- MakeHuman 產出的模型本身也是 CC0（MakeHuman 官方授權說明：用 MakeHuman 做出的角色可自由商用，不必標示）。
- **程序生成、原創（CC0）**：長髮髮片（`mh_hair.py`＋`hair_tex.py`）、衣服（`mh_garments.py`，由身體網格複製收縮而成，沿用身體的權重與 UV）、
  布料微法線、頭皮罩、皮膚調色與韓系自然妝（`skin_paint.py`）。沒有使用任何第三方髮片或布料貼圖。
- 臉是 MakeHuman 參數合成的原創臉（女性、亞洲、年齡 0.5≈25 歲、身高 0.62，眼、鼻、唇、下巴微調），不是任何真人。

## 步驟

1. 下載 Blender 4.2 LTS，安裝 MPFB：`blender -b --command extension install-file -r user_default -e add-on-mpfb-v2.0.18.zip`；
   把系統素材包解壓到 `~/.config/blender/4.2/extensions/.user/user_default/mpfb/data/`。
2. `mh_build.py`：建人（體型與臉部 targets）、套皮膚、骨架、眼睛眉毛睫毛、球鞋 → `stage1.blend`。
3. `mh_stage2.py`：烘焙形狀鍵、手臂放下（上臂離垂直 17°、前臂 13°）並套用為靜止姿勢 → `stage2.blend`。
4. `mh_stage3.py`：
   - `mh_garments.py`：長袖短版上衣＋全長緊身褲（身體網格切出、外推 3.2 mm、頂點色做皺褶），鞋子切掉襪筒；
   - `mh_hair.py`：模擬髮片（重力、頭部碰撞、波浪），拆成 `hair_main`（永遠不透明：頭皮罩、側髮、瀏海）和 `hair_back`（背後那片髮簾，背面視角才淡出）；
   - 刪掉 MakeHuman 眼睛外面的「角膜殼」（它的 UV 全擠在貼圖角落的藍點，glTF 沒有透明材質時眼睛會變藍白色）→ `stage3.blend`。
5. `mh_export.py` → `raw.glb`；`skin_uvdump.py` 倒出頭部 UV → `skin_paint.py` 畫皮膚；`hair_tex.py` 產生髮片／頭皮罩／布料法線／白鞋貼圖。
6. `pack.py raw.glb meridian-mh-v2.glb <貼圖目錄> meridian-mh-v2 <額外貼圖目錄>`：丟掉衣服底下的乳頭／生殖器網格、髮與眉睫改 alpha mask、
   貼圖縮小並外連成 webp（CSP 不允許 blob:；URI 要寫成相對於 glb 的路徑）、根節點轉 180° 讓模型面向 -Z（沿用舊座標慣例）。
7. 穴位貼回（改了體型、衣服或頭髮才要重跑）：`remap_points.py` 讀 `private-team-2f-acupoints.js` 現有的穴位，
   由原法線外側 8 cm 往內射線貼到最外層表面（皮膚、衣服、鞋、頭皮罩），打不到就用最近點；`patch_points.py` 再寫回 .js。
   （v1 時代的 `oldmap.py`／`transfer.py` 已不需要。）

執行時的材質、燈光與背面淡髮邏輯在 `public/js/meridian-look.js`。需要 numpy、Pillow。
