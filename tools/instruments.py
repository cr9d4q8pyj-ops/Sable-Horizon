"""Native pixel patterns for the model generator. UVs are in 32x32 sheet pixels."""
from math import hypot
import struct
import zlib

PALETTE = dict(zip('.sbgGtrmLwRo', (
    '151b24','36414a','86502e','d79845','ffe19a','0d302e','155049',
    '299477','5bf6b5','dcffe1','ba4033','ff9453')))


def write_sheet(path, scale=1):
    grid = [['.'] * 32 for _ in range(32)]

    def stamp(x, y, *rows):
        for j, row in enumerate(rows):
            assert x + len(row) <= 32
            grid[y+j][x:x+len(row)] = row

    # World dial stays clear for the rotating renderer. Only the item bakes a sweep.
    for y in range(16):
        for x in range(16):
            d = hypot(x-7.5, y-7.5)
            c = '.' if d > 7.6 else 't'
            if d < 7.6 and (x == 7 or y == 7): c = 'r'
            if abs(d-6.8) < .45 or abs(d-3.6) < .4: c = 'm'
            if d < 1: c = 'L'
            grid[y][x] = grid[y][x+16] = c
    for i in range(5):
        stamp(24+i, 7-i, 'Lm')
    for x, y in ((4,5),(10,9),(6,11)):
        stamp(16+x,y,'w')

    stamp(0,16,'bggggggggggggggb','g...s....s.....g','g.L.s.GG.s.LLL.g','bbbbbbbbbbbbbbbb')
    stamp(0,20,'gggggggg','b.LLLL.b','b.mmmm.b','bbbbbbbb')
    stamp(8,20,'bggb','gooG','bRRb','b..b','b..b','gwwG','bLLb','bbbb')
    stamp(0,24,'gggggggg','b.LLL..b','b.mm...b','bbbbbbbb')
    # Brass twill with a dark maritime emblem and a stitched hem.
    stamp(16,16,'bbbbbbbbbbbbbbbb','gGGGGGGGGGGGGGGb','gGggggg..gggggGb',
          'gGgggg.gg.ggggGb','gGggggg..gggggGb','gGggg......gggGb',
          'gGggggg..gggggGb','gGg.ggg..ggg.gGb','gGg..gg..gg..gGb',
          'gGg..........gGb','gGggg......gggGb','gGGGGGGGGGGGGGGb','bbbbbbbbbbbbbbbb')
    for i,c in enumerate('wLmr'):
        stamp(i*4,28,*([c*4]*4))

    def chunk(tag, data):
        return struct.pack('>I',len(data))+tag+data+struct.pack('>I',zlib.crc32(tag+data))

    raw = b''.join((b'\0'+b''.join(bytes.fromhex(PALETTE[c])*scale for c in row))*scale for row in grid)
    path.write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',32*scale,32*scale,8,2,0,0,0))
                     +chunk(b'IDAT',zlib.compress(raw,9))+chunk(b'IEND',b''))


def apply_instruments(elements):
    faces = {
        'front_dashboard': ('north',0,16,16,4),
        'right_status_panel': ('east',0,24,8,4),
        'teal_status_lamp': ('south',0,20,8,4),
        'red_green_status': ('south',8,20,4,8),
        'yellow_anchor_flag': ('south',16,16,16,13),
        'radar_screen': ('up',0,0,16,16),
        'radar_contact': ('up',1,29,2,2),
    }
    used = False
    inventory = not any(e['name']=='radar_contact' for e in elements)
    for element in elements:
        name = element['name']
        if name in faces:
            face,x,y,w,h = faces[name]
            if name == 'radar_screen' and inventory: x = 16
        else:
            continue
        uv = [x/2,y/2,(x+w)/2,(y+h)/2]
        element['faces'][face] = {'texture':'#instruments','uv':uv}
        if name == 'yellow_anchor_flag':
            element['faces']['north'] = {'texture':'#instruments','uv':uv}
        used = True
    return used
