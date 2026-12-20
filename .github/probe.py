import subprocess,re
for line in open('.github/targets.txt'):
    name,u=line.rstrip('\n').split('\t')
    r=subprocess.run(['curl','-sL','-A','sieve-aml/1.0','-H','Accept: */*','-m','60','-D','/tmp/h','-o','/tmp/b','-w','%{http_code} %{size_download}',u],capture_output=True,text=True)
    print('==',name,r.stdout,flush=True)
    print(open('/tmp/h',errors='replace').read()[-700:])
    b=open('/tmp/b','rb').read(); print(repr(b[:300]))
    t=b.decode('utf-8','replace')
    print('xlsx links',re.findall(r'href="[^"]*\.xlsx[^"]*"',t)[:8])
    print('counts', t.count('daibieu/'), t.count('senators'), len(t))
