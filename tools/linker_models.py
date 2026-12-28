"""Original twin-rail resonator geometry. Local -Z points down the barrel."""
import json
from pathlib import Path
out=Path(__file__).resolve().parents[1]/'source/src/main/resources/assets/sablehorizon/models/item'
def view(rotation,translation,scale):
    return dict(rotation=rotation,translation=translation,scale=[scale]*3)
display={
    'gui':view([22,122,-10],[0,.35,0],.85),
    'fixed':view([0,90,0],[0,0,0],.9),
    'ground':view([0,0,90],[0,2,0],.55),
    'firstperson_righthand':view([0,4,0],[1.1,2,-2.5],.77),
    'firstperson_lefthand':view([0,4,0],[1.1,2,-2.5],.77),
    'thirdperson_righthand':view([75,0,0],[0,3,1],.77),
    'thirdperson_lefthand':view([75,0,0],[0,3,1],.77)}
textures=dict(brass='create:block/brass_block', iron='create:block/industrial_iron_block_top',
              wood='minecraft:block/stripped_dark_oak_log', copper='minecraft:block/copper_block',
              dark='minecraft:block/polished_blackstone', ivory='minecraft:block/quartz_block_top',
              particle='#brass')
names=['engine_linker','engine_linker_pulse','engine_linker_add','engine_linker_add_pulse',
       'engine_linker_remove','engine_linker_remove_pulse']
for i,name in enumerate(names):
    elements=[]
    def part(label,texture,start,end,light=False):
        assert all(0<=a<b<=16 for a,b in zip(start,end)),label
        faces={side:dict(texture='#'+texture,uv=[2,2,14,14]) for side in ['north','south','up','down','west','east']}
        elements.append(dict(name=label,**{'from':start,'to':end},faces=faces,shade=not light))
        if light: elements[-1]['neoforge_data']=dict(block_light=15,sky_light=15,ambient_occlusion=False)
    # Stepped walnut grip, brass heel, curved trigger guard.
    part('heel','brass',[6.3,1,11],[9.7,2,15])
    part('lower grip','wood',[6.6,2,11.3],[9.4,4,14.7])
    part('upper grip','wood',[6.6,4,10.6],[9.4,7.3,14])
    part('grip collar','copper',[6.2,7.3,10],[9.8,8,14.4])
    part('guard','brass',[7.45,4.7,7],[8.55,5.25,10.6])
    part('guard front','brass',[7.45,5.25,7],[8.55,8,7.55])
    part('trigger','dark',[7.55,6.2,9],[8.45,8,9.7])
    part('chassis','iron',[5.9,8,6.5],[10.1,12,14.6])
    part('rear latch','brass',[6,8.4,14.6],[10,11.6,15.4])
    part('rear light','light',[7,9.4,15.4],[9,10.6,15.7],True)
    part('sight rail','brass',[6.6,12,9.8],[9.4,12.65,14.2])
    part('rear sight','dark',[7.4,12.65,12],[8.6,13.4,13.2])
    part('sight dot','light',[7.7,13.4,12.2],[8.3,13.8,13],True)
    part('coil','copper',[6.6,8.6,3.5],[9.4,11.4,6.5])
    for k in range(3):
        z=3.5+k
        part('coil ring','brass',[6.25,8.25,z],[9.75,11.75,z+.34])
    pulse=i%2
    part('crystal','light',[6.88,8.88,1.8-pulse],[9.12,11.12,3.5],True)
    part('lens','ivory',[7.36,9.36,1.55-pulse],[8.64,10.64,1.8-pulse],True)
    for left in (False,True):
        def side(label,texture,start,end,light=False):
            x,y,z=start
            u,v,w=end
            part(label,texture,[16-u if left else x,y,z],[16-x if left else u,v,w],light)
        side('dial bezel','brass',[10.1,8.2,9.4],[10.6,11.8,13])
        side('dial face','dark',[10.6,8.6,9.8],[10.9,11.4,12.6])
        side('dial core','light',[10.9,9.2,10.4],[11.15,10.8,12],True)
        side('pivot','brass',[9.4,5.6,11.6],[9.62,6.35,12.35])
        side('shoe','copper',[10.1,8.7,6.5],[11.4,11.3,8.4])
        side('sliding fork','brass',[10.2,9,.5+pulse*1.5],[11.3,11,6.5])
        side('rail stripe','dark',[11.3,9.45,1.5+pulse*1.5],[11.55,10.55,6.3])
        side('emitter','light',[10.1,8.85,.2+pulse*1.5],[11.4,11.15,1.3+pulse*1.5],True)
        side('dial pin','ivory',[11.15,9.75,10.95],[11.32,10.25,11.45],True)
        side('dial needle','ivory',[11.15,10.25,11.05],[11.32,11.1,11.35],True)
        side('charge','light',[11.55,9.85,3.1+pulse],[11.65,10.15,6],True)
        side('inlay','brass',[9.4,2.5,12.3],[9.55,3.5,13.55])
    model=dict(gui_light='front',parent='minecraft:block/block',display=display,elements=elements,
               textures=dict(textures,light='minecraft:block/'+['amethyst_block','diamond_block','honeycomb_block'][i//2]))
    if i==0:
        model['overrides']=[dict(predicate={'sablehorizon:pulse':n/5},model='sablehorizon:item/'+names[n]) for n in range(1,6)]
    (out/(name+'.json')).write_text(json.dumps(model,separators=(',',':')).replace('},{"name"', '},\n{"name"')+'\n')
