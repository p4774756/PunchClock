#!/bin/sh
# 全流程：build → stage2 → stage3（衣服、頭髮、眼睛修正）→ export → 皮膚妝 → 貼圖 → pack → 穴位貼回。
# 用法：build_all.sh <工作目錄> <輸出 glb> <外連貼圖目錄> <貼圖相對路徑（例如 meridian-mh-v2）> <acupoints.js>
# 環境變數：BLENDER（預設 blender）、MPFB_DATA（MPFB 資料夾，預設 ~/.config/blender/4.2/extensions/.user/user_default/mpfb/data）
set -e
OUT=$1; GLB=$2; TEXDIR=$3; TEXREL=$4; JS=$5
HERE=$(cd "$(dirname "$0")" && pwd)
BL=${BLENDER:-blender}
DATA=${MPFB_DATA:-$HOME/.config/blender/4.2/extensions/.user/user_default/mpfb/data}
mkdir -p "$OUT"
$BL -b --python "$HERE/mh_build.py" -- "$OUT"
$BL -b --python "$HERE/mh_stage2.py" -- "$OUT"
$BL -b --python "$HERE/mh_stage3.py" -- "$OUT"
$BL -b --python "$HERE/mh_export.py" -- "$OUT"
$BL -b --python "$HERE/skin_uvdump.py" -- "$OUT"
python3 "$HERE/hair_tex.py" "$OUT/tex" "$DATA/clothes/shoes05/shoes05_diffuse.png"
python3 "$HERE/skin_paint.py" "$OUT" "$DATA/skins/young_asian_female/young_lightskinned_female_diffuse3.png"
python3 "$HERE/pack.py" "$OUT/raw.glb" "$GLB" "$TEXDIR" "$TEXREL" "$OUT/tex"
# 穴位貼回新的最外層表面（輸入的 acupoints.js 是上一版的座標；結果直接寫回同一個檔）
$BL -b --python "$HERE/remap_points.py" -- "$OUT" "$JS"
python3 "$HERE/patch_points.py" "$OUT/newpts.json" "$JS"
