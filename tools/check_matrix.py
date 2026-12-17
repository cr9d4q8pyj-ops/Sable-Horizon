"""Run after check_compile.py. Pass a folder of alternate dependency JARs."""
import hashlib, json, os, re, subprocess, sys, tempfile, zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
matrix = Path(sys.argv[1]).resolve()
os.chdir(root)
env = json.loads(Path('artifacts/compile-check/environment.json').read_text())
assert env['exit_code'] == 0
for entry in json.loads(Path('dependencies/matrix-lock.json').read_text()):
    path = matrix / entry['file']
    assert hashlib.sha256(path.read_bytes()).hexdigest() == entry['sha256'], path
src = Path('source/src')
manifest = dict(line.split('=', 1) for line in (src/'main/resources/sablehorizon-flight-abi.properties').read_text().splitlines() if not line.startswith('#'))
hooks = re.findall(r'verify\("(dev/ryanhcode/[^"]+)",\s*"([a-f0-9]+)"', next(src.rglob('SableMixinPlugin.java')).read_text())
assert len(hooks) == 3
baseline = Path(env['output'])
def classes(folder):
    return {p.relative_to(folder):p.read_bytes() for p in folder.rglob('*.class') if '/gametest/' not in str(p) and '/smoketest/' not in str(p)}
expected = classes(baseline)
assert expected
for version in ('0.6.2','0.7.2','0.7.3','0.7.5','0.7.7','0.8.5','2.0.4','2.0.5','2.0.6'):
    flight = version.startswith('0.')
    prefix = 'create_flight_control-neoforge-' if flight else 'sable-neoforge-1.21.1-'
    jar = (Path('dependencies/mods') if version in ('0.6.2','2.0.6') else matrix)/(prefix+version+'.jar')
    with zipfile.ZipFile(jar) as archive:
        if flight:
            digest = hashlib.sha256(b''.join(hashlib.sha256(archive.read(k)).digest() for k in manifest['classes'].split(',')))
            assert manifest[digest.hexdigest()] == version
        else:
            for name, sha in hooks:
                assert hashlib.sha256(archive.read(name)).hexdigest() == sha
    cp = [x for x in env['classpath'] if not Path(x).name.startswith(prefix)]
    assert len(cp) == len(env['classpath'])-1
    cp.append(str(jar))
    if version == '0.8.5':
        cp.append(str(matrix/'geckolib-neoforge-1.21.1-4.9.6.jar'))
    with tempfile.TemporaryDirectory() as folder:
        subprocess.run([os.environ['JAVA_HOME']+'/bin/javac','--release','21','-encoding','UTF-8','-proc:none','-implicit:none','-sourcepath','','-classpath',os.pathsep.join(cp),'-d',folder,*map(str,src.rglob('*.java'))],check=True)
        actual = classes(Path(folder))
        diff = [str(k) for k in expected.keys() | actual.keys() if expected.get(k) != actual.get(k)]
        print(jar.name,'changed classes',diff,flush=True)
        assert not diff
