"""Create a separate local Release 0.8.0 client. Never overwrite an existing instance."""
import fcntl,hashlib,json,shutil,os,subprocess
from pathlib import Path

base=Path(__file__).resolve().parents[1]
home=Path.home()
old='0.8.0-beta.12'
new='0.8.0'
src=home/'Games'/('SableHorizon-'+old)
target=home/'Games'/('SableHorizon-'+new)
command=home/'Desktop'/('启动 Sable Horizon '+new+'.command')
if target.exists() or command.exists():raise SystemExit('Release 0.8.0 already exists')
lock=(src/'launcher.lock').open('r')
fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
assert not any((src/'pending').glob('*.jar'))
manifest=json.loads((src/'installed-mods.json').read_text())
manifest['version']=new
jar,=(base/'mods').glob('*.jar')
def digest(f):return hashlib.sha256(f.read_bytes()).hexdigest()
assert digest(jar)==(base/'SHA256SUMS.txt').read_text().split()[0]
assert {p.name for p in (src/'instance/mods').glob('*.jar')}=={m['file'] for m in manifest['mods']}
target.mkdir()
for name in ['logs','backups','pending']:(target/name).mkdir()
(target/'gradle-home').symlink_to(os.readlink(src/'gradle-home'))
shutil.copytree(src/'launcher',target/'launcher',ignore=shutil.ignore_patterns('build','.gradle','__pycache__'))
shutil.copytree(src/'instance',target/'instance',ignore=lambda path,names:['mods','logs','crash-reports'] if Path(path)==src/'instance' else [])
folder=target/'instance/mods'
folder.mkdir()
for entry in manifest['mods']:
    f=src/'instance/mods'/entry['file']
    if f.name.startswith('sablehorizon-'):
        f=jar
        entry.update(file=jar.name,sha256=digest(jar))
    shutil.copy2(f,folder/f.name)
    assert digest(folder/f.name)==entry['sha256']
assert list(folder.glob('sablehorizon-*.jar'))==[folder/jar.name]
for f in (src/'instance/saves').rglob('*'):
    if f.is_file():
        twin=target/f.relative_to(src)
        assert not twin.samefile(f) and digest(twin)==digest(f)
(target/'installed-mods.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
p=target/'launcher/start.py'
p.write_text(p.read_text().replace(old,new))
compile(p.read_text(),str(p),'exec')
(target/'README.md').write_text(f'# Sable Horizon {new}\n\n双击桌面「{command.name}」打开。本实例从 Beta.12 复制，两个实例的存档各自保存。\n\n[版本记录]({(base/"README.md").as_uri()})\n')
with command.open('x') as f:f.write((home/'Desktop'/('启动 Sable Horizon '+old+'.command')).read_text().replace(old,new))
command.chmod(0o755)
assert target.name in command.read_text()
subprocess.run(['/bin/zsh','-n',str(command)],check=True)
print(command,len(manifest['mods']),'mods verified. Saves verified.')
