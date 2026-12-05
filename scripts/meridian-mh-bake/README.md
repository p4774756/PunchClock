# 經絡模特：MakeHuman 骨架版（#1299）

`server/src/main/resources/public/assets/private-team/2f/meridian-mh-v1.glb`（＋`meridian-mh-v1/t00–t05.webp`）的產生器，只在本機跑。

## 來源與授權

- **MakeHuman / MPFB 2.0.18**（Blender 擴充，extensions.blender.org `mpfb` 2.0.18，build 20261010）。
- **MakeHuman 系統素材包** `makehuman_system_assets_cc0.zip`（files2.makehumancommunity.org/asset_packs/makehuman_system_assets/）。
  素材檔頭與 `packs/makehuman_system_assets.json` 都標明 **CC0**（2020 年 9 月由 Data Collection AB 等釋出）。
  用到：基礎人體、`young_asian_female` 皮膚、`high-poly` 眼睛、`eyebrow001`、`eyelashes01`、`long01` 長髮、`female_sportsuit01` 運動上衣＋內搭褲、`game_engine` 骨架。
- MakeHuman 產出的模型本身也是 CC0（MakeHuman 官方授權說明：用 MakeHuman 做出的角色可自由商用，不必標示）。
- 臉是 MakeHuman 參數合成的原創臉（女性、亞洲 1.0、年齡 0.5≈25 歲、身高 0.62），不是任何真人。

## 步驟

1. 下載 Blender 4.2 LTS，安裝 MPFB：`blender -b --command extension install-file -r user_default -e add-on-mpfb-v2.0.18.zip`；
   把系統素材包解壓到 `~/.config/blender/4.2/extensions/.user/user_default/mpfb/data/`。
2. `blender -b --python mh_build.py -- <out>`：建人、套皮膚、骨架、眼睛眉毛睫毛、長髮、運動服 → `stage1.blend`。
3. `blender -b --python mh_stage2.py -- <out>`：烘焙遮罩與形狀鍵、手臂放下（上臂離垂直 17°、前臂 13°）並套用為靜止姿勢 → `stage2.blend`。
4. `blender -b --python mh_export.py -- <out>` → `raw.glb`。
5. `python3 pack.py raw.glb meridian-mh-v1.glb meridian-mh-v1 meridian-mh-v1`：丟掉衣服底下的乳頭／生殖器網格、髮與眉睫改 alpha mask、
   貼圖縮到 1024／256 並外連成 webp（CSP 不允許 blob:）、根節點轉 180° 讓模型面向 -Z（沿用舊 VRM0 烘焙與穴位資料的座標慣例）。
6. 穴位轉移（只有改了體型或姿勢才要重跑）：
   - 從 git 取回舊模特來源 `git show c5e41f9^:atlas-src/tcm-3d/public/models/anime-assistant.glb > anime-assistant.glb`（不要提交）。
   - `python3 oldmap.py`：每個穴位找舊模特（手臂放下 68° 的烘焙姿勢）最近的皮膚頂點與主要骨骼 → `oldmap.json`。
   - `blender -b --python transfer.py -- <out>`：依骨骼段比例對應到新骨架（軀幹整段骨盆→頸根、頭部用下巴／眼睛／頭頂分段），
     沿原方向射線貼回新皮膚（衣服外層），輸出 `newpts.json`，再把 `private-team-2f-acupoints.js` 的 `pts` 換掉。

需要 numpy、Pillow。
