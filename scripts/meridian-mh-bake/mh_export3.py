import bpy, sys
OUT=sys.argv[sys.argv.index('--')+1]
bpy.ops.wm.open_mainfile(filepath=OUT+'/stage3.blend')
for m in bpy.data.materials:
    imgs=[]
    if m.node_tree:
        imgs=[n.image.name+':'+str(tuple(n.image.size)) for n in m.node_tree.nodes if n.type=='TEX_IMAGE' and n.image]
    print('MAT',m.name,imgs)
bpy.ops.export_scene.gltf(filepath=OUT+'/raw.glb', export_format='GLB', export_skins=True, export_animations=False, export_apply=True, export_image_format='WEBP', export_morph=False, export_yup=True, export_def_bones=True)
