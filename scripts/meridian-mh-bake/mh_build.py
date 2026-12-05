import bpy, os, sys, json, math
from mathutils import Vector, Matrix, Quaternion
from bl_ext.user_default.mpfb.services.humanservice import HumanService
from bl_ext.user_default.mpfb.services.locationservice import LocationService
from bl_ext.user_default.mpfb.services.targetservice import TargetService
OUT=sys.argv[sys.argv.index('--')+1]
D=os.path.expanduser('~/.config/blender/4.2/extensions/.user/user_default/mpfb/data')
for o in list(bpy.data.objects): bpy.data.objects.remove(o)
macro={"gender":0.0,"age":0.5,"muscle":0.45,"weight":0.46,"proportions":0.85,"height":0.62,"cupsize":0.62,"firmness":0.62,
       "race":{"asian":1.0,"caucasian":0.0,"african":0.0}}
bm=HumanService.create_human(macro_detail_dict=macro, scale=0.1)
HumanService.set_character_skin(D+'/skins/young_asian_female/young_asian_female.mhmat', bm, skin_type="MAKESKIN")
rig=HumanService.add_builtin_rig(bm,'game_engine')
def add(p, t):
  return HumanService.add_mhclo_asset(D+'/'+p, bm, asset_type=t, subdiv_levels=0, material_type="MAKESKIN")
# 臉與體型微調（MakeHuman 目標，左右對稱）：圓潤柔和的鵝蛋臉、大眼、小鼻、飽滿小嘴、腰細臀寬一點。
TD=os.path.expanduser('~/.config/blender/4.2/extensions/user_default/mpfb/data/targets')
# 動漫風（動漫試作）：頭略大、圓潤、尖下巴（V 臉），大眼、小鼻、小嘴；身形維持自然略有曲線。
TARGETS={
 'head/head-scale-depth-incr':0.45,'head/head-scale-horiz-incr':0.1,'head/head-scale-vert-incr':0.5,'head/head-round':0.35,'head/head-invertedtriangular':0.7,
 'forehead/forehead-scale-vert-decr':0.2,
 'cheek/l-cheek-volume-decr':0.2,'cheek/r-cheek-volume-decr':0.2,'cheek/l-cheek-bones-decr':0.5,'cheek/r-cheek-bones-decr':0.5,
 'chin/chin-width-decr':0.8,'chin/chin-prominent-decr':0.4,'chin/chin-height-decr':0.25,
 'eyes/l-eye-scale-incr':1.0,'eyes/r-eye-scale-incr':1.0,'eyes/l-eye-height1-incr':0.6,'eyes/r-eye-height1-incr':0.6,
 'eyes/l-eye-height2-incr':0.6,'eyes/r-eye-height2-incr':0.6,'eyes/l-eye-corner2-down':0.15,'eyes/r-eye-corner2-down':0.15,
 'eyes/l-eye-epicanthus-in':0.3,'eyes/r-eye-epicanthus-in':0.3,
 'nose/nose-scale-vert-decr':0.6,'nose/nose-scale-horiz-decr':0.6,'nose/nose-scale-depth-decr':0.5,'nose/nose-point-up':0.4,'nose/nose-width1-decr':0.5,'nose/nose-nostrils-width-decr':0.5,
 'mouth/mouth-scale-horiz-decr':0.7,'mouth/mouth-scale-vert-decr':0.3,'mouth/mouth-scale-depth-decr':0.4,'mouth/mouth-angles-up':0.35,
 'neck/measure-neck-circ-decr':0.3,
 'hip/hip-scale-horiz-incr':0.22,'torso/measure-waist-circ-decr':0.35,'torso/measure-hips-circ-incr':0.25,'buttocks/buttocks-volume-incr':0.12,
}
for t,w in TARGETS.items():
  try: TargetService.load_target(bm, TD+'/'+t+'.target.gz', weight=w)
  except Exception as e: print('TARGET FAIL',t,e)
add('eyes/high-poly/high-poly.mhclo','Eyes') if os.path.exists(D+'/eyes/high-poly/high-poly.mhclo') else None
add('eyebrows/eyebrow001/eyebrow001.mhclo','Eyebrows')
add('eyelashes/eyelashes01/eyelashes01.mhclo','Eyelashes')
add('clothes/shoes05/shoes05.mhclo','Clothes')  # 運動鞋（之後改白）
bpy.ops.wm.save_as_mainfile(filepath=OUT+'/stage1.blend')
print('OBJS',[(o.name,o.type,len(o.data.vertices) if o.type=='MESH' else '') for o in bpy.data.objects])
print('BONES',[b.name for b in rig.data.bones])
