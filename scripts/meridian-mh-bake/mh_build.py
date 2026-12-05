import bpy, os, sys, json, math
from mathutils import Vector, Matrix, Quaternion
from bl_ext.user_default.mpfb.services.humanservice import HumanService
from bl_ext.user_default.mpfb.services.locationservice import LocationService
from bl_ext.user_default.mpfb.services.targetservice import TargetService
OUT=sys.argv[sys.argv.index('--')+1]
D=os.path.expanduser('~/.config/blender/4.2/extensions/.user/user_default/mpfb/data')
for o in list(bpy.data.objects): bpy.data.objects.remove(o)
macro={"gender":0.0,"age":0.5,"muscle":0.5,"weight":0.40,"proportions":0.85,"height":0.62,"cupsize":0.5,"firmness":0.6,
       "race":{"asian":1.0,"caucasian":0.0,"african":0.0}}
bm=HumanService.create_human(macro_detail_dict=macro, scale=0.1)
HumanService.set_character_skin(D+'/skins/young_asian_female/young_asian_female.mhmat', bm, skin_type="MAKESKIN")
rig=HumanService.add_builtin_rig(bm,'game_engine')
def add(p, t):
  return HumanService.add_mhclo_asset(D+'/'+p, bm, asset_type=t, subdiv_levels=0, material_type="MAKESKIN")
add('eyes/high-poly/high-poly.mhclo','Eyes') if os.path.exists(D+'/eyes/high-poly/high-poly.mhclo') else None
add('eyebrows/eyebrow001/eyebrow001.mhclo','Eyebrows')
add('eyelashes/eyelashes01/eyelashes01.mhclo','Eyelashes')
add('hair/long01/long01.mhclo','Hair')
add('clothes/female_sportsuit01/female_sportsuit01.mhclo','Clothes')
bpy.ops.wm.save_as_mainfile(filepath=OUT+'/stage1.blend')
print('OBJS',[(o.name,o.type,len(o.data.vertices) if o.type=='MESH' else '') for o in bpy.data.objects])
print('BONES',[b.name for b in rig.data.bones])
