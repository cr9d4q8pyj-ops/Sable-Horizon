"""Read-only CurseForge Upload API check. No redirects, no token or response body logging."""
import http.client, json, os, subprocess, sys

def credentials():
    token=os.environ.get('CURSEFORGE_API_TOKEN')
    if not token:
        result=subprocess.run(['/usr/bin/security','find-generic-password','-a','project-1844497','-s','Sable Horizon CurseForge Upload','-w'],stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
        if result.returncode:sys.exit('Keychain read denied or token missing')
        token=result.stdout.decode('utf-8').strip()
    if not token or not token.isascii() or any(c.isspace() for c in token):
        sys.exit('Token format not valid')
    return token

def get_versions(token):
    conn=http.client.HTTPSConnection('minecraft.curseforge.com',timeout=20)
    try:
        conn.request('GET','/api/game/versions',headers={'Accept':'application/json','User-Agent':'SableHorizon-Release/0.8.0','X-Api-Token':token})
        res=conn.getresponse()
        print('CurseForge versions',res.status,res.getheader('Content-Type'),res.getheader('cf-mitigated',''))
        if res.status!=200:return None
        versions=json.loads(res.read())
        return {v['name']:v['id'] for v in versions if v['name'] in ('NeoForge','1.21.1','Client','Server')}
    finally:conn.close()

if __name__=='__main__':
    try: print('Matching version ids',get_versions(credentials()))
    except Exception as err: sys.exit('Read-only API check failed: '+type(err).__name__)
