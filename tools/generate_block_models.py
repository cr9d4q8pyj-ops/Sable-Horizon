#!/usr/bin/env python3
"""Build native Minecraft JSON geometry/UVs from the approved v1 material sheets.

This writes models only; it does not paint or edit raster artwork.
"""
import json
import copy
import struct
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / 'source/src/main/resources/assets/sablehorizon'
FACES = ('north', 'south', 'east', 'west', 'up', 'down')


def tile(column, row):
    # Stay inside each swatch; the concept sheets have seams/alpha at their edges.
    return [column * 4 + .16, row * 4 + .16, (column + 1) * 4 - .16, (row + 1) * 4 - .16]


def surface_uv(material, start, end, face):
    # One logical texture pixel per model unit. Do not squeeze a full material
    # tile onto a one-unit-wide steel bar. Reserve a pixel at each swatch edge.
    sizes = [end[i] - start[i] for i in range(3)]
    width, height = {'north': (sizes[0], sizes[1]), 'south': (sizes[0], sizes[1]),
                     'east': (sizes[2], sizes[1]), 'west': (sizes[2], sizes[1]),
                     'up': (sizes[0], sizes[2]), 'down': (sizes[0], sizes[2])}[face]
    u, v = material[0] * 4 + .25, material[1] * 4 + .25
    return [u, v, u + min(width, 14) / 4, v + min(height, 14) / 4]


def box(name, start, end, material=(0, 0), faces=None, rotation=None):
    result = {'name': name, 'from': start, 'to': end,
              'faces': {face: {'texture': '#atlas', 'uv': surface_uv(material, start, end, face)} for face in FACES}}
    if faces:
        for face, uv in faces.items():
            result['faces'][face]['uv'] = tile(*uv) if len(uv) == 2 else uv
    if rotation:
        result['rotation'] = rotation
    return result


def align_material(elements, material, start, end):
    """Project one swatch across adjoining pieces in Minecraft face UV order."""
    axes = {'north': (0, -1, 1, -1), 'south': (0, 1, 1, -1),
            'west': (2, 1, 1, -1), 'east': (2, -1, 1, -1),
            'up': (0, 1, 2, 1), 'down': (0, 1, 2, -1)}
    for element in elements:
        for face, data in element['faces'].items():
            u, du, v, dv = axes[face]
            uv = []
            for axis, sign, swatch in ((u, du, material[0]), (v, dv, material[1])):
                assert end[axis] - start[axis] <= 14
                low, high = element['from'][axis], element['to'][axis]
                assert start[axis] <= low < high <= end[axis]
                a, b = ((low - start[axis], high - start[axis]) if sign > 0
                        else (end[axis] - high, end[axis] - low))
                uv.append([swatch * 4 + .25 + value / 4 for value in (a, b)])
            data['uv'] = [uv[0][0], uv[1][0], uv[0][1], uv[1][1]]


def write(path, value):
    target = ASSETS / path
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(value, ensure_ascii=False, indent=2) + '\n')


def model(atlas, elements, gui_scale=.58):
    return {'parent': 'minecraft:block/block', 'render_type': 'minecraft:cutout',
            'textures': {'atlas': f'sablehorizon:block/{atlas}', 'particle': f'sablehorizon:block/{atlas}'},
            'display': {
                'gui': {'rotation': [25, 225, 0], 'translation': [0, 0, 0], 'scale': [gui_scale] * 3},
                'ground': {'rotation': [0, 0, 0], 'translation': [0, 3, 0], 'scale': [.25] * 3},
                'fixed': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [.5] * 3}},
            'elements': elements}


def facing_variants(name, south_front=False):
    angles = (180, 270, 0, 90) if south_front else (0, 90, 180, 270)
    write(f'blockstates/{name}.json', {'variants': {
        f'facing={direction}': {'model': f'sablehorizon:block/{name}', 'y': angle}
        for direction, angle in zip(('north', 'east', 'south', 'west'), angles)}})


def png_alpha(path):
    """Read the unchanged RGBA8 source; generating geometry never rewrites the PNG."""
    raw = path.read_bytes()
    assert raw[:8] == b'\x89PNG\r\n\x1a\n'
    width, height, depth, color, compression, filtering, interlace = struct.unpack('>IIBBBBB', raw[16:29])
    assert (depth, color, compression, filtering, interlace) == (8, 6, 0, 0, 0), 'Expected noninterlaced RGBA8 schedule PNG'
    offset, compressed = 8, bytearray()
    while offset < len(raw):
        length = struct.unpack('>I', raw[offset:offset + 4])[0]
        if raw[offset + 4:offset + 8] == b'IDAT': compressed.extend(raw[offset + 8:offset + 8 + length])
        offset += length + 12
    data = zlib.decompress(compressed)
    stride, previous, rows = width * 4, bytearray(width * 4), []
    assert len(data) == height * (stride + 1)
    for y in range(height):
        begin = y * (stride + 1)
        kind, row = data[begin], bytearray(data[begin + 1:begin + 1 + stride])
        assert 0 <= kind <= 4
        for i in range(stride):
            left, up, corner = row[i - 4] if i >= 4 else 0, previous[i], previous[i - 4] if i >= 4 else 0
            if kind == 1: predictor = left
            elif kind == 2: predictor = up
            elif kind == 3: predictor = (left + up) // 2
            elif kind == 4:
                p = left + up - corner
                predictor = min((left, up, corner), key=lambda value: abs(p - value))
            else: predictor = 0
            row[i] = (row[i] + predictor) & 255
        rows.append(list(row[3::4])); previous = row
    return width, height, rows


def schedule_model():
    width, height, alpha = png_alpha(ASSETS / 'textures/item/navigation_schedule.png')
    # Minecraft cutout shaders discard alpha < 0.1. The generated-item span
    # builder only treats alpha == 0 as empty, leaving invisible halo side walls.
    visible = [[value >= 26 for value in row] for row in alpha]
    strongest_alpha = max(map(max, alpha))
    opaque_pixels = [(x, y) for y in range(height) for x in range(width) if alpha[y][x] >= min(250, strongest_alpha)]
    elements = [{'name': 'unchanged_front_and_back', 'from': [0, 0, 7.5], 'to': [16, 16, 8.5], 'shade': False,
                 'faces': {'south': {'texture': '#layer0', 'uv': [0, 0, 16, 16]},
                           'north': {'texture': '#layer0', 'uv': [16, 0, 0, 16]}}}]
    for y in range(height):
        for x in range(width):
            if not visible[y][x]: continue
            sides = {}
            sx, sy = min(opaque_pixels, key=lambda pixel: (pixel[0] - x) ** 2 + (pixel[1] - y) ** 2)
            for face, dx, dy in (('west', -1, 0), ('east', 1, 0), ('up', 0, -1), ('down', 0, 1)):
                nx, ny = x + dx, y + dy
                if not (0 <= nx < width and 0 <= ny < height) or not visible[ny][nx]:
                    # Sample an opaque inner texel for a solid edge, keeping the front/back PNG unchanged.
                    sides[face] = {'texture': '#layer0', 'uv': [(sx + .25) * 16 / width, (sy + .25) * 16 / height,
                                                                (sx + .75) * 16 / width, (sy + .75) * 16 / height]}
            if sides:
                elements.append({'name': f'sealed_edge_{x}_{y}', 'from': [x * 16 / width, 16 - (y + 1) * 16 / height, 7.5],
                                 'to': [(x + 1) * 16 / width, 16 - y * 16 / height, 8.5], 'faces': sides})
    return {'parent': 'minecraft:block/block', 'gui_light': 'front', 'ambientocclusion': False, 'render_type': 'minecraft:cutout',
            'textures': {'layer0': 'sablehorizon:item/navigation_schedule', 'particle': 'sablehorizon:item/navigation_schedule'},
            'display': {'gui': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [1, 1, 1]},
                        'ground': {'rotation': [0, 0, 0], 'translation': [0, 2, 0], 'scale': [.5, .5, .5]},
                        'head': {'rotation': [0, 180, 0], 'translation': [0, 13, 7], 'scale': [1, 1, 1]},
                        'thirdperson_righthand': {'rotation': [0, 0, 0], 'translation': [0, 3, 1], 'scale': [.55, .55, .55]},
                        'firstperson_righthand': {'rotation': [0, -90, 25], 'translation': [1.13, 3.2, 1.13], 'scale': [.68, .68, .68]},
                        'fixed': {'rotation': [0, 180, 0], 'scale': [1, 1, 1]}}, 'elements': elements}


# Cockpit: steel/brass cage, wooden seat, actual wheel and throttle lever.
cab = [box('floor', [.2, .1, .2], [15.8, 2, 15.8]),
       box('seat', [4, 2, 7], [12, 4, 14], (3, 0)),
       box('seat_back', [4, 4, 13.6], [12, 12, 14], (3, 0)),
       box('pilot_body', [6, 4, 8], [10, 8, 12], (1, 2)),
       box('front_dashboard', [2.25, 2, 0], [13.75, 5, 1.5], (3, 1)),
       box('right_status_panel', [14, 2, 4], [16, 6, 12], (2, 1)),
       box('rear_panel', [2.25, 2, 14], [13.75, 6, 16], (1, 0))]
for x in (0, 14):
    for z in (0, 14):
        cab.extend([box('steel_upright', [x, 2.5, z], [x + 2, 14, z + 2]),
                    box('brass_foot', [max(0, x - .25), 0, max(0, z - .25)], [min(16, x + 2.25), 2.5, min(16, z + 2.25)], (2, 0)),
                    box('brass_roof_corner', [max(0, x - .25), 14, max(0, z - .25)], [min(16, x + 2.25), 16, min(16, z + 2.25)], (2, 0))])
cab.extend([box('roof_front', [2.25, 14, 0], [13.75, 16, 2]),
            box('roof_back', [2.25, 14, 14], [13.75, 16, 16]),
            box('roof_left', [0, 14, 2.25], [2, 16, 13.75]),
            box('roof_right', [14, 14, 2.25], [16, 16, 13.75]),
            box('side_rail_left', [0, 7, 2], [1.5, 8.25, 14]),
            box('side_rail_right', [14.5, 7, 2], [16, 8.25, 14])])
cab.append(box('wheel_column', [7.4, 2, 3.7], [8.6, 7, 4.5]))
# A pixel ring with disjoint cells replaces intersecting rim/corner cuboids.
ring = ('.####.', '##..##', '#....#', '#....#', '##..##', '.####.')
for y, row in enumerate(ring):
    for x, value in enumerate(row):
        if value != '#': continue
        rim = box('wheel_rim', [5 + x, 4 + y, 2.8], [6 + x, 5 + y, 3.7], (2, 0))
        for face, dx, dy in (('west', -1, 0), ('east', 1, 0), ('down', 0, -1), ('up', 0, 1)):
            nx, ny = x + dx, y + dy
            if 0 <= nx < 6 and 0 <= ny < 6 and ring[ny][nx] == '#': del rim['faces'][face]
        cab.append(rim)
align_material([piece for piece in cab if piece['name'] == 'wheel_rim'], (2, 0),
               [5, 4, 2.8], [11, 10, 3.7])
for start, end in [([5.5, 6.6, 3], [10.5, 7.4, 3.5]), ([7.6, 4.5, 3], [8.4, 6.6, 3.5]),
                   ([7.6, 7.4, 3], [8.4, 9.5, 3.5])]:
    cab.append(box('wheel_rim_or_spoke', start, end, (2, 0)))
cab.extend([box('wheel_hub', [7.2, 6.2, 2.6], [8.8, 7.8, 3.9]),
            box('throttle_mount', [12, 3, 5], [14, 4, 7]),
            box('throttle_stick', [12.5, 4, 5.5], [13.5, 7, 6.5]),
            box('throttle_grip', [12.2, 6.5, 5.2], [13.8, 8, 6.8], (2, 0))])
pilot = [box('blaze_head', [5, 8, 7], [11, 13, 13], (1, 2), {'north': (0, 2), 'up': (2, 2)}),
         box('pilot_goggles', [4.8, 12, 6.5], [11.2, 14, 7.1], (3, 0), {'north': [12.16, 9.12, 15.84, 10.8]})]
rods = [box('left_blaze_rod', [3, 4.5, 8.5], [4, 10, 9.5], (1, 2)),
        box('right_blaze_rod', [12, 4.5, 8.5], [13, 10, 9.5], (1, 2)),
        box('rear_blaze_rod', [7.5, 4.5, 12.3], [8.5, 7.125, 13.3], (1, 2))]
write('models/block/blaze_cockpit.json', model('blaze_cockpit_atlas', cab))
write('models/block/blaze_cockpit_pilot.json', model('blaze_cockpit_atlas', pilot))
write('models/block/blaze_cockpit_rods.json', model('blaze_cockpit_atlas', rods))
write('models/item/blaze_cockpit.json', model('blaze_cockpit_atlas', cab + pilot + rods))

# Lectern outline with a visible green radar display, hardware and a copper aerial.
radar = [box('metal_foot', [1, 0, 2], [15, 2, 14]),
         box('wood_foot', [2, 2, 3], [14, 2.6, 13], (3, 0)),
         box('wood_support', [5, 2.6, 6], [11, 9, 11], (0, 2), {'east': (1, 2), 'west': (1, 2)}),
         box('support_collar', [4, 9, 5], [12, 10.5, 12], (3, 0))]
incline = {'origin': [8, 11, 8], 'axis': 'x', 'angle': -22.5}
radar.extend([box('inclined_console', [1, 10, 1], [15, 12, 15], (3, 0), rotation=incline),
              box('radar_screen', [3, 12, 3], [13, 12.2, 13], (0, 0), {'up': (1, 1)}, incline),
              box('screen_frame_left', [2, 12, 2], [3, 12.6, 14], (0, 0), rotation=incline),
              box('screen_frame_right', [13, 12, 2], [14, 12.6, 14], (0, 0), rotation=incline),
              box('screen_frame_front', [3, 12, 2], [13, 12.6, 3], (0, 0), rotation=incline),
              box('screen_frame_back', [3, 12, 13], [13, 12.6, 14], (0, 0), rotation=incline),
              box('left_brass_knob', [5.5, 12, 1], [7, 13, 2], (2, 0), rotation=incline),
              box('right_brass_knob', [9, 12, 1], [10.5, 13, 2], (2, 0), rotation=incline),
              box('antenna_socket', [12, 13, 12], [14, 15, 14], (0, 0)),
              box('copper_aerial', [12.6, 14, 12.6], [13.4, 18.5, 13.4], (2, 3)),
              box('aerial_tip', [12.2, 18, 12.2], [13.8, 19, 13.8], (2, 0))])
align_material([piece for piece in radar if piece['name'].startswith('screen_frame_')],
               (0, 0), [2, 12, 2], [14, 12.6, 14])
for x in (.875, 13.125):
    for z in (1.875, 12.125):
        radar.append(box('brass_foot_rivet', [x, 1, z], [x + 2, 2.8, z + 2], (2, 0)))

# Fixed dial/contacts and a separate rotating sweep. All sweep rectangles remain
# within a radius of five model units, so rotation cannot cross the bezel.
green = [2.76, 4.76, 2.99, 4.99]
for x, z in ((5, 5), (10.5, 8.5), (7, 10)):
    contact = box('radar_contact', [x, 12.21, z], [x + .5, 12.25, z + .5], rotation=incline)
    contact['faces'] = {'up': {'texture': '#atlas', 'uv': green}}
    radar.append(contact)
sweep = []
for index, (x0, x1, z0) in enumerate(((7.9, 8.15, 3.7), (8.15, 8.6, 4.2), (8.6, 9.05, 4.6),
                                       (9.05, 9.5, 5.1), (9.5, 9.95, 5.8), (9.95, 10.4, 6.6))):
    ray = box('sweep_ray' if index == 0 else 'sweep_trail', [x0, 0, z0], [x1, .02, 8])
    ray['faces'] = {'up': {'texture': '#atlas', 'uv': green if index < 2 else [5.76, 5.76, 5.99, 5.99]}}
    sweep.append(ray)
write('models/block/radar_scanner.json', model('radar_scanner_atlas', radar, .54))
write('models/block/radar_sweep.json', model('radar_scanner_atlas', sweep))
radar_item = copy.deepcopy([element for element in radar if element['name'] != 'radar_contact'])
for element in radar_item:
    if element['name'] == 'radar_screen':
        # The baked inventory dial has a transparent first column in its swatch.
        uv = tile(0, 1)
        uv[0] = .25
        element['faces']['up']['uv'] = uv
write('models/item/radar_scanner.json', model('radar_scanner_atlas', radar_item, .54))

# Canonical front is south, matching the existing station facing rotations.
station = [box('wood_control_box', [1, 0, 1], [15, 12, 15], (1, 2), {'south': (3, 0)}),
           box('metal_top', [1, 12, 1], [15, 13, 15], (0, 0)),
           box('pole_socket', [2, 13, 6], [6, 14, 10], (2, 0)),
           box('flag_pole', [3, 14, 7], [5, 24, 9], (0, 3)),
           box('pole_cap', [2.5, 24, 6.5], [5.5, 26, 9.5], (2, 0)),
           box('teal_status_lamp', [5, 9.5, 15], [10, 11, 15.2], (0, 0), {'south': (3, 1)}),
           box('red_green_status', [11, 4, 15], [13, 8, 15.2], (0, 0), {'south': (2, 1)}),
           box('lever_mount', [6, 4, 15], [9, 7, 15.5], (2, 0)),
           box('lever_pivot', [6.7, 4.8, 15.3], [8.3, 6.2, 16]),
           box('lever_handle', [6.8, 2.8, 15.8], [8.2, 5.4, 16.8], (2, 0))]
# The lid covers the entire top of the timber body.
del station[0]['faces']['up']
for x in (.875, 13.625):
    for z in (.875, 13.625):
        station.append(box('steel_corner', [x, .1, z], [x + 1.5, 12, z + 1.5]))
        for y in (1, 10):
            station.append(box('brass_corner_rivet', [x - .05, y, z - .05], [x + 1.55, y + 1.2, z + 1.55], (2, 0)))
flag = [box('yellow_anchor_flag', [5.3, 16, 7.7], [14.5, 23.5, 8.3], (1, 1), {'south': (0, 1)}),
        box('brass_flag_rail', [4.5, 23.3, 7.4], [15, 24.5, 8.6], (1, 3))]
write('models/block/vehicle_station.json', model('vehicle_station_atlas', station, .43))
write('models/block/vehicle_station_flag.json', model('vehicle_station_atlas', flag))
station_item = model('vehicle_station_atlas', station + flag, .43)
station_item['display']['gui']['rotation'] = [25, 45, 0]
station_item['display']['gui']['translation'] = [0, -2.5, 0]
write('models/item/vehicle_station.json', station_item)
write('models/item/navigation_schedule.json', schedule_model())
for name in ('blaze_cockpit', 'radar_scanner'):
    facing_variants(name)
facing_variants('vehicle_station', south_front=True)
print('Generated custom cockpit, radar, station, animation partials and item models.')
