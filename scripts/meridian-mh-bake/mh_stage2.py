import bpy, os, sys, math, json
from mathutils import Vector, Matrix, Quaternion
from bl_ext.user_default.mpfb.services.exportservice import ExportService
OUT=sys.argv[sys.argv.index('--')+1]
bpy.ops.wm.open_mainfile(filepath=OUT+'/stage1.blend')
rig=[o for o in bpy.data.objects if o.type=='ARMATURE'][0]
bm=bpy.data.objects['Human']
ExportService.bake_modifiers_remove_helpers(bm, bake_masks=True, remove_helpers=True)
meshes=[o for o in bpy.data.objects if o.type=='MESH']
for o in meshes:
  if o.data.shape_keys:
    bpy.context.view_layer.objects.active=o; o.select_set(True)
    bpy.ops.object.shape_key_remove(all=True, apply_mix=True)
  # apply any remaining mask modifiers (e.g. clothes delete groups)
  bpy.context.view_layer.objects.active=o
  for m in list(o.modifiers):
    if m.type!='ARMATURE':
      try: bpy.ops.object.modifier_apply(modifier=m.name)
      except Exception as e: print('modfail',o.name,m.name,e)
print('after bake',[(o.name,len(o.data.vertices),[m.type for m in o.modifiers]) for o in meshes])
# ---- pose: arms down (angle from vertical), measured in world (Blender Z up, X = character left? check)
bpy.context.view_layer.objects.active=rig
bpy.ops.object.mode_set(mode='POSE')
def world_dir(pb):
  return (rig.matrix_world @ pb.tail - rig.matrix_world @ pb.head).normalized()
def aim(pbname, target_deg, side):
  pb=rig.pose.bones[pbname]
  bpy.context.view_layer.update()
  d=world_dir(pb)
  # desired: in XZ plane, angle target from -Z, outward sign by current x sign
  sx=1 if d.x>0 else -1
  t=Vector((sx*math.sin(math.radians(target_deg)), d.y*0.0, -math.cos(math.radians(target_deg)))).normalized()
  q=d.rotation_difference(t)  # world rotation
  M=pb.matrix.copy()  # armature space
  R=(rig.matrix_world.to_3x3().inverted() @ q.to_matrix() @ rig.matrix_world.to_3x3()).to_4x4()
  loc=M.to_translation()
  newM=Matrix.Translation(loc) @ R @ Matrix.Translation(-loc) @ M
  pb.matrix=newM
  bpy.context.view_layer.update()
  print('aim',pbname,'from',tuple(round(v,3) for v in d),'to',tuple(round(v,3) for v in world_dir(pb)))
for s in 'lr':
  aim('upperarm_'+s, 17, s)
  aim('lowerarm_'+s, 13, s)
bpy.ops.object.mode_set(mode='OBJECT')
# apply pose as rest
for o in meshes:
  arm=[m for m in o.modifiers if m.type=='ARMATURE']
  if not arm: print('noarm',o.name); continue
  bpy.context.view_layer.objects.active=o
  name=arm[0].name
  bpy.ops.object.modifier_copy(modifier=name)
  bpy.ops.object.modifier_apply(modifier=name)
bpy.context.view_layer.objects.active=rig
bpy.ops.object.mode_set(mode='POSE'); bpy.ops.pose.select_all(action='SELECT'); bpy.ops.pose.armature_apply(selected=False)
bpy.ops.object.mode_set(mode='OBJECT')
bpy.ops.wm.save_as_mainfile(filepath=OUT+'/stage2.blend')
