"""Build a deterministic, block-only vanilla structure for the Orbit Linker lesson."""
import gzip
from pathlib import Path
from struct import pack
import sys

def string(text):
    data = text.encode('ascii')
    return pack('>H', len(data)) + data

def field(kind, key, value):
    return bytes([kind]) + string(key) + value

def integer(n):
    return pack('>i', n)

def vector(x, y, z):
    return pack('>Bi3i', 3, 3, x, y, z)

def compounds(rows):
    return b'\x0a' + integer(len(rows)) + b''.join(rows)

palette, blocks = [], []
def place(x, y, z, block, **props):
    if ':' not in block:
        block = 'minecraft:' + block
    state = field(8, 'Name', string(block))
    if props:
        state += field(10, 'Properties', b''.join(field(8, k, string(v)) for k,v in props.items()) + b'\0')
    state += b'\0'
    if state not in palette:
        palette.append(state)
    blocks.append(field(9,'pos',vector(x,y,z)) + field(3,'state',integer(palette.index(state))) + b'\0')

# Seven-square hangar. Rows 1 and 5 are brass stripes, four lamps face the nozzles.
for z in range(7):
    for x in range(7):
        block = 'polished_andesite'
        if z in (0,6) or x in (0,6):
            block = 'polished_deepslate'
            if z in (0,6) and x in (0,6):
                block = 'cut_copper'
        elif z in (1,5):
            block = 'create:brass_block' if x in (1,5) else 'smooth_stone'
        elif z == 2 and x != 3:
            block = 'sea_lantern'
        elif x == 3:
            block = 'oxidized_copper'
        place(x,0,z,block)
for x in range(1,6):
    part = 'blaze_cockpit' if x == 3 else 'shaft_thruster'
    place(x,1,3,'sablehorizon:' + part,facing='north')
def write(name,size,height):
    root = (b'\x0a\0\0' + field(3,'DataVersion',integer(3955)) + field(9,'size',vector(size,height,size))
            + field(9,'palette',compounds(palette)) + field(9,'blocks',compounds(blocks))
            + field(9,'entities',compounds([])) + b'\0')
    out = Path(__file__).resolve().parents[1]/'source/src/main/resources/assets/sablehorizon/ponder'/(name+'.nbt')
    if '--check' in sys.argv:
        assert gzip.decompress(out.read_bytes()) == root
    else:
        out.parent.mkdir(exist_ok=True)
        out.write_bytes(gzip.compress(root,mtime=0))

write('engine_group',7,2)
def deck():
    palette.clear()
    blocks.clear()
    for x in range(9):
        for z in range(9):
            block='polished_andesite'
            if x in (0,8) or z in (0,8):block='polished_deepslate'
            if x in (1,7) and z in (1,7):block='create:brass_block'
            if x in (2,6) and z in (3,4,5):block='cut_copper'
            if z==2 and 1<x<7:block='oxidized_copper' if x!=4 else 'sea_lantern'
            place(x,0,z,block)
def device(x,y,z,name,facing='north'):
    place(x,y,z,'sablehorizon:'+name,facing=facing)
deck()
for x in range(2,7):
    place(x,1,4,'create:brass_casing')
    if x!=4:device(x,2,4,'shaft_thruster')
device(4,2,4,'blaze_cockpit')
device(4,2,3,'vehicle_controller')
device(4,3,4,'look_here')
device(6,3,4,'look_here','south')
write('bridge',9,4)

deck()
device(4,2,4,'shaft_thruster','west')
for x in (5,6):place(x,2,4,'create:shaft',axis='x')
place(7,2,4,'create:creative_motor',facing='west')
for x in (4,7):place(x,1,4,'create:andesite_casing')
write('propulsion',9,3)

deck()
device(7,1,4,'vehicle_station')
device(1,1,4,'vehicle_station')
device(4,1,1,'radar_scanner')
place(2,1,4,'redstone_lamp',lit='false')
for x in (6,7,8):
    device(x,2,4,'blaze_cockpit' if x==7 else 'shaft_thruster')
place(4,1,4,'stone')
place(4,2,4,'stone')
place(4,1,5,'andesite')
write('airfield',9,3)
