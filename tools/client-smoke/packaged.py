"""Turn an isolated dev copy into a separate client test mod loading the delivered JAR."""
import sys,shutil
from pathlib import Path
base,lab,profile,name=sys.argv[1:]
src=Path(lab)/'source'
assert src.resolve()!= (Path(base)/'source').resolve() and (src/'build.gradle').exists()
jar,=(Path(base)/('standalone' if profile=='standalone' else 'mods')).glob('*.jar')
if profile!='baseline':shutil.copy2(jar,Path(lab)/'dependencies'/'candidate.jar')
probe=src/'src/probe'
(probe/'java').mkdir(parents=True)
(probe/'resources/META-INF').mkdir(parents=True)
(probe/'resources/META-INF/neoforge.mods.toml').write_text('''modLoader="javafml"
loaderVersion="[4,)"
license="MIT"
[[mods]]
modId="horizonprobe"
version="1"
displayName="Horizon local test"
''')
code=(Path(base)/'tools/client-smoke'/(name+'.java')).read_text()
code=code.replace('package com.vicoleagues.sablehorizon.client;', 'package test.horizonprobe;').replace('modid="sablehorizon"','modid="horizonprobe"')
(probe/'java'/(name+'.java')).write_text(code)
(probe/'java/Probe.java').write_text('package test.horizonprobe; @net.neoforged.fml.common.Mod("horizonprobe") public class Probe {}')
p=src/'build.gradle'
p.write_text(p.read_text().replace('mods { sablehorizon {','mods { horizonprobe {')+'''
sourceSets.main.java.setSrcDirs(['src/probe/java'])
sourceSets.main.resources.setSrcDirs(['src/probe/resources'])
''' + ("dependencies { implementation files('../dependencies/candidate.jar') }\n" if profile!='baseline' else ''))
