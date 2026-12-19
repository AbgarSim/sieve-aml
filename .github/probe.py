import subprocess,base64,gzip,concurrent.futures as cf,sys
T=[l.split(' ',1) for l in open('.github/targets.txt').read().splitlines() if l.strip()]
def get(t):
    n,u=t
    r=subprocess.run(['curl','-sL','-m','25','-o','/tmp/b_'+n,'-w','%{http_code} %{size_download} %{content_type}','-A','Mozilla/5.0 (compatible; sieve-aml)',u],capture_output=True,text=True)
    try: b=open('/tmp/b_'+n,'rb').read()
    except Exception: b=b''
    return n,u,r.stdout,b
with cf.ThreadPoolExecutor(16) as ex:
    res=list(ex.map(get,T))
for n,u,s,b in res:
    print('==',n,s,flush=True)
for n,u,s,b in res:
    if s.startswith('200') and 0<len(b)<600000:
        z=base64.b64encode(gzip.compress(b)).decode()
        print('B64BEGIN',n); 
        for i in range(0,len(z),20000): print(z[i:i+20000])
        print('B64END',n)
