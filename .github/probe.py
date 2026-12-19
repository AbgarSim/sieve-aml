import json,collections,re,csv,io,subprocess,zipfile
def get(u):
    for i in range(3):
        r=subprocess.run(['curl','-sfL','-m','120','--retry','2','-A','Mozilla/5.0 (compatible; sieve-aml)',u],capture_output=True)
        if r.returncode==0: return r.stdout
        print('curl fail',r.returncode,u[:70])
    raise RuntimeError('fail')
def fed():
    s=get('https://www.federalreserve.gov/supervisionreg/files/enforcementactions.csv').decode('utf-8-sig')
    rows=list(csv.DictReader(io.StringIO(s)))
    multi=[r['Banking Organization'] for r in rows if r['Banking Organization'].count(',')>=4 and ';' not in r['Banking Organization']]
    print('fed no-semicolon multi orgs',len(multi)); [print(' ',m[:200]) for m in multi[:12]]
def ls():
    d=json.loads(get('https://sansad.in/api_ls/member'))['membersDtoList']
    print('LS keys',sorted(d[0].keys()))
    print(collections.Counter((x['status'],x['lastLoksabha']) for x in d).most_common(12))
    sit=[x for x in d if x['status']=='Sitting']
    print('dob present sitting',sum(1 for x in sit if x.get('dob')))
    keep=('mpsno','initial','firstName','lastName','mpLastFirstName','mpFirstLastName','gender','partyFname','partySname','stateName','constName','lastLoksabha','lsExpr','noOfTerms','status','dob','imageUrl')
    pick=sit[:3]+[x for x in d if x['status']=='Former' and x['lastLoksabha']==17][:2]+[x for x in d if x['status']=='Former' and x['lastLoksabha']==10][:1]+[x for x in d if x['status'] in('Died','Resigned')][:2]
    print('LSSAMPLE'); print(json.dumps({'metaDatasDto':{'totalElements':len(pick)},'membersDtoList':[{k:x.get(k) for k in keep} for x in pick]}))
    for u in ['https://sansad.in/api_rs/member','https://sansad.in/api_rs/member/sitting-members','https://sansad.in/api_rs/members']:
        try:
            b=get(u); print('RS',u,len(b),b[:600])
        except Exception as e: print('RS fail',u)
def uy():
    b=get('https://www.gub.uy/secretaria-nacional-lucha-contra-lavado-activos-financiamiento-terrorismo/comunicacion/publicaciones/lista-pep').decode('utf-8','replace')
    print('UY links',set(re.findall(r'href="([^"]+\.xlsx?)"',b)))
    x=get('https://www.gub.uy/secretaria-nacional-lucha-contra-lavado-activos-financiamiento-terrorismo/sites/secretaria-nacional-lucha-contra-lavado-activos-financiamiento-terrorismo/files/documentos/publicaciones/Lista_PEP_V31.xlsx')
    z=zipfile.ZipFile(io.BytesIO(x)); print(z.namelist())
    ss=z.read('xl/sharedStrings.xml').decode()[:3000]; print(ss)
    sh=[n for n in z.namelist() if 'worksheets/sheet' in n]
    for n in sh: print(n, z.getinfo(n).file_size, z.read(n).decode()[:2500])
for f in (fed,ls,uy):
    try: f()
    except BaseException as e: print('FAILED',f.__name__,e)
