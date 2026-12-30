import bpy, math, os
from mathutils import Vector

# Build a compact, dark modern cinema and render it as a 360-degree equirectangular panorama.
bpy.ops.object.select_all(action='SELECT')
bpy.ops.object.delete(use_global=False)

def mat(name, color, rough=0.8, emission=None, strength=0.0):
    m=bpy.data.materials.new(name); m.diffuse_color=(*color,1); m.use_nodes=True
    bs=m.node_tree.nodes.get('Principled BSDF')
    bs.inputs['Base Color'].default_value=(*color,1)
    bs.inputs['Roughness'].default_value=rough
    if emission:
        bs.inputs['Emission Color'].default_value=(*emission,1)
        bs.inputs['Emission Strength'].default_value=strength
    return m

wall=mat('Charcoal acoustic wall',(0.018,0.022,0.032))
floor=mat('Dark carpet',(0.012,0.014,0.019))
seat=mat('Black leather seats',(0.045,0.012,0.016),0.55)
metal=mat('Seat dark metal',(0.025,0.03,0.04),0.45)
screen=mat('Bright cinema screen',(0.75,0.82,0.92),0.4,(0.8,0.88,1.0),2.2)
strip=mat('Low aisle lights',(0.12,0.055,0.018),0.5,(1.0,0.22,0.045),0.55)

def cube(name, loc, scale, material, bevel=0.0):
    bpy.ops.mesh.primitive_cube_add(size=1, location=loc)
    o=bpy.context.object; o.name=name; o.dimensions=scale
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    o.data.materials.append(material)
    if bevel:
        mod=o.modifiers.new('Soft edges','BEVEL'); mod.width=bevel; mod.segments=2
    return o

# Enclosed room, camera faces the screen along -Y.
cube('Carpet floor',(0,-3,-0.18),(22,34,0.35),floor)
cube('Ceiling',(0,-3,8.2),(22,34,0.35),wall)
cube('Left wall',(-11,-3,4),(0.35,34,8.5),wall)
cube('Right wall',(11,-3,4),(0.35,34,8.5),wall)
cube('Rear wall',(0,14,4),(22,0.35,8.5),wall)
cube('Front screen wall',(0,-15,4),(22,0.35,8.5),wall)
cube('Wide projection screen',(0,-14.77,4.65),(13.8,0.08,7.2),screen,0.08)

# Repeated, clearly visible rows of seats facing the screen.
for row in range(6):
    y=4.5-row*2.05
    for col in range(11):
        x=(col-5)*1.72
        cube('Seat base',(x,y,0.62),(1.18,1.02,0.28),seat,0.13)
        cube('Seat back',(x,y+0.38,1.35),(1.18,0.34,1.35),seat,0.14)
        cube('Seat left arm',(x-0.68,y,0.86),(0.18,0.92,0.42),metal,0.08)
        cube('Seat right arm',(x+0.68,y,0.86),(0.18,0.92,0.42),metal,0.08)
        cube('Seat foot',(x,y,0.20),(0.72,0.62,0.18),metal,0.04)

# Subtle aisle guidance and low wall lighting, avoiding bright room illumination.
for side in (-1,1):
    for row in range(6):
        cube('Aisle marker',(side*9.0,4.0-row*2.05,0.08),(0.12,0.32,0.08),strip,0.03)
    bpy.ops.object.light_add(type='AREA', location=(side*8.8,-4,3.2))
    light=bpy.context.object; light.data.energy=95; light.data.color=(0.20,0.28,0.52)
    light.data.shape='RECTANGLE'; light.data.size=5; light.rotation_euler=(math.radians(15),0,math.radians(side*90))

# Camera at seated eye height; equirectangular output gives full 360-degree head movement.
bpy.ops.object.camera_add(location=(0,7.2,1.65))
cam=bpy.context.object
cam.rotation_euler=(math.radians(-90),0,0)
cam.data.type='PANO'; cam.data.panorama_type='EQUIRECTANGULAR'
bpy.context.scene.camera=cam

scene=bpy.context.scene
scene.render.engine='CYCLES'
scene.cycles.samples=12
scene.cycles.use_denoising=True
scene.render.resolution_x=2048
scene.render.resolution_y=1024
scene.render.resolution_percentage=100
scene.render.image_settings.file_format='JPEG'
scene.render.image_settings.quality=90
scene.render.filepath=os.path.abspath('app/src/main/assets/cinema_black.jpg')
scene.world.color=(0.001,0.001,0.002)
scene.view_settings.view_transform='Standard'
scene.view_settings.look='Medium High Contrast'
scene.view_settings.exposure=0.0
scene.view_settings.gamma=1.0
bpy.ops.render.render(write_still=True)
