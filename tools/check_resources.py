#!/usr/bin/env python3
"""Validate JSON and menu translation coverage without loading Minecraft."""
import json
from pathlib import Path
import re
import zipfile
import struct
import tomllib

root = Path(__file__).resolve().parent.parent
resources = root / "source/src/main/resources"

def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"Duplicate JSON key: {key}")
        result[key] = value
    return result

parsed = {path: json.loads(path.read_text(), object_pairs_hook=unique_object)
          for path in resources.rglob("*.json")}
lang = resources / "assets/sablehorizon/lang"
zh, en = parsed[lang / "zh_cn.json"], parsed[lang / "en_us.json"]
assert zh.keys() == en.keys(), "Language key sets differ"
java = "\n".join(path.read_text() for path in (root / "source/src/main/java").rglob("*.java"))
literal_keys = set(re.findall(r'Component\.translatable\("(sablehorizon\.[^"]+)"\s*[,)]', java))
literal_keys |= set(re.findall(r'addButton\("(sablehorizon\.[^"]+)"\s*,', java))
literal_keys |= {"sablehorizon.controller."+name for name in ("forward","backward","left","right","down","up","turn_left","turn_right","save_keys","defaults","press_key","resume","exit","no_route","start_from","piloting_hint")}
literal_keys |= {"sablehorizon.direction."+name for name in ("north","east","south","west")}
literal_keys |= {"sablehorizon.ui.pid."+name for name in ("altitude","speed","tilt","heading","p","d","p_hint","d_hint")}
states = set(re.findall(r'(?:b|binding)\.status\s*=\s*"([A-Z_]+)"', java))
literal_keys |= {"sablehorizon.navigation.state." + state for state in states}
assert not literal_keys - zh.keys(), f"Missing translations: {literal_keys - zh.keys()}"
# These phase labels are returned by FlightLeg rather than assigned directly to a binding.
for phase in ("CLIMBING", "ALIGNING_DEPARTURE", "CRUISING", "ALIGNING_ARRIVAL", "DESCENDING", "AT_STATION"):
    assert "sablehorizon.navigation.state." + phase in zh
available={path.relative_to(resources).as_posix() for path in resources.rglob("*") if path.is_file()}
providers={}
jars=list((root / "dependencies").rglob("*.jar"))
jars += list((root / "artifacts/build/moddev/artifacts").glob("*minecraft-resources.jar"))
environment=root / "artifacts/compile-check/environment.json"
if environment.exists():
    jars += [Path(path) for path in json.loads(environment.read_text())["classpath"] if "minecraft-resources" in path]
for jar in jars:
    with zipfile.ZipFile(jar) as archive:
        for name in archive.namelist():
            if name.startswith("assets/"):
                available.add(name);providers.setdefault(name,jar)
def read_resource(name):
    local=resources/name
    if local.is_file():return local.read_bytes()
    with zipfile.ZipFile(providers[name]) as archive:return archive.read(name)
checked_models=set()
checked_obj=set()
def check_model(name,chain=()):
    assert name not in chain,f"Model inheritance cycle: {chain} -> {name}"
    if name in checked_models:return
    data=json.loads(read_resource(name));checked_models.add(name)
    parent=data.get("parent","")
    if parent:
        namespace,location=parent.split(":",1) if ":" in parent else ("minecraft",parent)
        if not location.startswith("builtin/"):
            inherited=f"assets/{namespace}/models/{location}.json"
            assert inherited in available,f"Missing inherited model {parent}"
            check_model(inherited,(*chain,name))
    for texture in data.get("textures",{}).values():
        if texture.startswith("#"):continue
        namespace,location=texture.split(":",1) if ":" in texture else ("minecraft",texture)
        assert f"assets/{namespace}/textures/{location}.png" in available,f"Missing inherited texture {texture}"
    if data.get("loader")=="neoforge:obj":
        namespace,location=data["model"].split(":",1)
        obj=f"assets/{namespace}/{location}"
        assert obj in available,f"Missing OBJ {obj}"
        checked_obj.add(obj)
model_references=0
for path,data in parsed.items():
    if "/models/" not in path.as_posix():
        continue
    check_model(path.relative_to(resources).as_posix())
    parent=data.get("parent", "")
    if parent and not parent.startswith("builtin/"):
        namespace, location=parent.split(":",1) if ":" in parent else ("minecraft",parent)
        assert f"assets/{namespace}/models/{location}.json" in available, f"Missing parent {parent}"
        model_references+=1
    for texture in data.get("textures",{}).values():
        if texture.startswith("#"):
            continue
        namespace, location=texture.split(":",1) if ":" in texture else ("minecraft",texture)
        assert f"assets/{namespace}/textures/{location}.png" in available, f"Missing texture {texture}"

# Native visual assets: geometry must use its own approved art, including inventory models.
for name in ("blaze_cockpit","radar_scanner","vehicle_station"):
    own=parsed[resources/f"assets/sablehorizon/models/block/{name}.json"]
    assert own.get("elements"),f"{name} is still a placeholder parent"
    assert own["textures"]["atlas"]==f"sablehorizon:block/{name}_atlas"
for path,data in parsed.items():
    if "/models/" not in path.as_posix():continue
    for element in data.get("elements",[]):
        assert all(-16<=a<b<=32 for a,b in zip(element["from"],element["to"])),path
        for face in element.get("faces",{}).values():
            if "uv" in face:assert len(face["uv"])==4 and all(0<=value<=16 for value in face["uv"]),path
        if "rotation" in element:assert element["rotation"]["angle"] in (-45,-22.5,0,22.5,45),path
for name in ("blaze_cockpit_pilot","blaze_cockpit_rods","vehicle_station_flag"):
    assert resources.joinpath(f"assets/sablehorizon/models/block/{name}.json").is_file(),name
assert parsed[resources/"assets/sablehorizon/models/item/navigation_schedule.json"]["textures"]["layer0"]=="sablehorizon:item/navigation_schedule"
card=parsed[resources/"assets/sablehorizon/models/item/navigation_schedule.json"]
assert card["parent"]!="minecraft:item/generated" and card.get("elements"),"Schedule still uses halo-based automatic side walls"
assert {face for element in card["elements"][1:] for face in element["faces"]}=={"west","east","up","down"},"Schedule perimeter is incomplete"
assert all(element["from"][2]==7.5 and element["to"][2]==8.5 for element in card["elements"]),"Schedule thickness mismatch"

def coplanar_overlaps(elements):
    directions={"west":(0,0),"east":(0,1),"down":(1,0),"up":(1,1),"north":(2,0),"south":(2,1)}
    overlaps=[]
    for index,left in enumerate(elements):
        for right in elements[index+1:]:
            for face,(axis,high) in directions.items():
                if face not in left["faces"] or face not in right["faces"]:continue
                coordinate="to" if high else "from"
                if abs(left[coordinate][axis]-right[coordinate][axis])>1e-8:continue
                other=[dim for dim in range(3) if dim!=axis]
                if all(min(left["to"][dim],right["to"][dim])-max(left["from"][dim],right["from"][dim])>1e-8 for dim in other):
                    overlaps.append((left["name"],right["name"],face))
    return overlaps

for kind in ("block","item"):
    cab_elements=parsed[resources/f"assets/sablehorizon/models/{kind}/blaze_cockpit.json"]["elements"]
    assert not any(element.get("name")=="roof_vent" for element in cab_elements),"Cockpit roof bars remain"
    assert not coplanar_overlaps(cab_elements),f"Cockpit overlapping faces: {coplanar_overlaps(cab_elements)}"
controller = parsed[resources/"assets/sablehorizon/models/block/vehicle_controller.json"]["elements"]
controller_overlaps = []
for index, left in enumerate(controller):
    for right in controller[index+1:]:
        if all(min(left["to"][axis], right["to"][axis]) - max(left["from"][axis], right["from"][axis]) > 1e-8
               for axis in range(3)):
            controller_overlaps.append((left["name"], right["name"]))
assert not controller_overlaps, f"Controller intersecting solids: {controller_overlaps}"
assert not coplanar_overlaps(controller), f"Controller overlapping faces: {coplanar_overlaps(controller)}"
assert [min(e["from"][axis] for e in controller) for axis in range(3)] == [2, 0, 1.5]
assert [max(e["to"][axis] for e in controller) for axis in range(3)] == [12, 8, 14.5]
for path in resources.joinpath("assets/sablehorizon/textures").rglob("*.png"):
    data=path.read_bytes();assert data[:8]==b"\x89PNG\r\n\x1a\n",path
    w,h=struct.unpack(">II",data[16:24]);assert w==h and w>=16 and not(w&(w-1)),path
    assert w=={"navigation_schedule.png":16,"instruments.png":32}.get(path.name,64),f"Non-vanilla-density texture: {path}"
# The baked inventory sweep must never show behind the animated world sweep.
models = resources/'assets/sablehorizon/models'
for name, count in {'block/blaze_cockpit':2, 'item/blaze_cockpit':2, 'block/radar_scanner':4,
                    'item/radar_scanner':1, 'block/vehicle_station':2,
                    'block/vehicle_station_flag':2, 'item/vehicle_station':4}.items():
    model = parsed[models/(name+'.json')]
    assert model['textures']['instruments']=='sablehorizon:block/instruments'
    patches = [(e['name'],f['uv']) for e in model['elements'] for f in e['faces'].values()
               if f['texture']=='#instruments']
    assert len(patches)==count, name
    for part,uv in patches:
        assert uv[0]<uv[2] and uv[1]<uv[3] and all((x*2).is_integer() for x in uv)
        if part=='radar_screen':
            assert uv==([0,0,8,8] if name.startswith('block/') else [8,0,16,8])
for name,south_front in (("blaze_cockpit",False),("radar_scanner",False),("vehicle_station",True),("look_here",False),("vehicle_controller",False)):
    variants=parsed[resources/f"assets/sablehorizon/blockstates/{name}.json"]["variants"]
    assert set(variants)=={"facing="+direction for direction in ("north","east","south","west")},name
    for direction,angle in zip(("north","east","south","west"),(180,270,0,90) if south_front else (0,90,180,270)):
        assert variants["facing="+direction].get("y",0)==angle,name
recipe = resources / "data/sablehorizon/recipe"
expected = {"navigation_schedule": {"create:schedule", "simulated:physics_assembler"},
            "vehicle_station": {"create:track_station", "create:electron_tube", "sablehorizon:navigation_schedule"}}
for name, items in expected.items():
    data = parsed[recipe / (name + ".json")]
    ingredients = data["ingredients"]
    assert data["type"] == "minecraft:crafting_shapeless"
    assert len(ingredients) == len(items) and {entry["item"] for entry in ingredients} == items
    assert data["result"]["id"] == "sablehorizon:" + name

# Duplicated ingredients must retain their count, rather than collapsing to a set.
look_recipe=parsed[recipe/"look_here.json"]
assert look_recipe["type"]=="minecraft:crafting_shapeless"
assert sorted(entry["item"] for entry in look_recipe["ingredients"])==["create:brass_hand","create:electron_tube","create:electron_tube"]
assert look_recipe["result"]=={"id":"sablehorizon:look_here","count":1}
assert parsed[resources/"data/sablehorizon/advancement/recipes/look_here.json"]["rewards"]["recipes"]==["sablehorizon:look_here"]
shaft=parsed[recipe/"shaft_thruster.json"]
assert shaft["type"]=="minecraft:crafting_shaped" and shaft["pattern"]==[" S ","BCB"," P "]
assert shaft["result"]=={"id":"sablehorizon:shaft_thruster","count":1}
assert {k:v["item"] for k,v in shaft["key"].items()}==dict(S="create:shaft",B="create:brass_sheet",C="create:andesite_casing",P="create:propeller")
states_jet=parsed[resources/"assets/sablehorizon/blockstates/shaft_thruster.json"]["variants"]
assert set(states_jet)=={"facing="+f for f in ("up","down","north","east","south","west")}
assert all(v["model"]=="sablehorizon:block/shaft_thruster" for v in states_jet.values())
assert "block.sablehorizon.shaft_thruster" in zh
mineable=parsed[resources/"data/minecraft/tags/block/mineable/pickaxe.json"]
assert not mineable["replace"] and set(mineable["values"])=={"sablehorizon:"+name for name in ("blaze_cockpit","radar_scanner","vehicle_station","look_here","vehicle_controller","shaft_thruster")}

metadata=tomllib.loads((resources/"META-INF/neoforge.mods.toml").read_text())
assert metadata["license"] == "MIT"
assert (resources/"LICENSE").read_bytes() == (root/"LICENSE").read_bytes()
logo=resources/metadata["mods"][0]["logoFile"]
raw=logo.read_bytes();assert raw[:8]==b"\x89PNG\r\n\x1a\n", "Mod logo is not a PNG"
width,height=struct.unpack(">II",raw[16:24]);assert width==height and width>0,"Mod logo must be square"
result = {"json_files": len(parsed), "translation_keys_per_language": len(zh),
          "controller_intersecting_solids":0,"controller_coplanar_overlaps":0,"controller_bounds":[[2,0,1.5],[12,8,14.5]],
          "schedule_side_wall_elements":len(card["elements"])-1,"cockpit_same_facing_coplanar_overlaps":0,
          "checked_model_parents": model_references,
          "models_with_inherited_resources":len(checked_models),"obj_files":sorted(checked_obj),
          "mod_logo":{"file":logo.name,"width":width,"height":height},
          "checked_literal_and_state_keys": len(literal_keys), "requested_recipes": "passed",
          "scope": "Static resources only; no game, recipe manager, UI or mod loader was launched."}
report = root / "artifacts/compile-check/resource-checks.json"
report.parent.mkdir(parents=True, exist_ok=True)
report.write_text(json.dumps(result, ensure_ascii=False, indent=2))
print(json.dumps(result, ensure_ascii=False, indent=2))
