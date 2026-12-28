from pathlib import Path
import sys,shutil
lab=Path(sys.argv[1])
src=lab/'source'
if src.exists():shutil.rmtree(src)
shutil.copytree('source',src)
def edit(name,old,new):
    p=next(src.rglob(name+'.java'))
    s=p.read_text()
    assert s.count(old)==1
    p.write_text(s.replace(old,new))
p=next(src.rglob('PilotFlightTests.java'))
s=p.read_text()
s=s[:s.index('    @GameTest')]+'''    @GameTest(template="empty",timeoutTicks=11000,batch="distance_study")
    public static void study(GameTestHelper h) {
        int sign=1;
'''+s[s.index('        var level=') :s.index('        h.onEachTick')]
p.write_text(s+Path('tools/distance-study/body.txt').read_text())
if sys.argv[2]=='raw':
    edit('HoverController','if (observationAge < 0.1) velocity.add(velocityCorrection);','// Test only: retain the physics velocity without tick-position correction.')
