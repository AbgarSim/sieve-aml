import subprocess,base64,gzip
for line in open('.github/targets.txt'):
    name,u=line.rstrip('\n').split('\t')
    r=subprocess.run(['curl','-sL','--compressed','-m','120','-A','Mozilla/5.0 (compatible; sieve-aml)','-o','/tmp/b','-w','%{http_code} %{size_download} %{content_type}',u],capture_output=True,text=True)
    print('==',name,r.stdout,flush=True)
    try: b=open('/tmp/b','rb').read()[:4000000]
    except OSError: continue
    if r.stdout.startswith('200'):
        z=base64.b64encode(gzip.compress(b)).decode()
        for i in range(0,len(z),8000): print('B64',name,z[i:i+8000])
