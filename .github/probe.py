import json,collections,re,csv,io,subprocess
def get(u):
    for i in range(3):
        r=subprocess.run(['curl','-sfL','-m','120','--retry','2','-A','Mozilla/5.0 (compatible; sieve-aml)',u],capture_output=True)
        if r.returncode==0: return r.stdout
        print('curl fail',r.returncode,u[:70])
    raise RuntimeError('fail')
def pa():
    s=get('https://www.humanservices.dhs.pa.gov/Medchk/MedchkSearch/Medchk').decode('utf-8','replace')
    rows=list(csv.DictReader(io.StringIO(s))); print('PA rows',len(rows))
    for k in ['Status','CAO','NAM_TITLE_PROVR','IND_CHGD']: print(k,collections.Counter(r[k] for r in rows).most_common(12))
    print('end set',sum(1 for r in rows if r['EndDate'])); print('npi',sum(1 for r in rows if r['IDN_NPI'])); print('fein',sum(1 for r in rows if r['NBR_FEIN'])); print('lic',sum(1 for r in rows if r['LicenseNumber']))
    print('bus only',sum(1 for r in rows if not r['NAM_LAST_PROVR']),'busmp',sum(1 for r in rows if r['NAM_BUSNS_MP']),'alt',sum(1 for r in rows if r['NAM_PROVR_ALT']))
    pick=[]
    for f in [lambda r: not r['NAM_LAST_PROVR'], lambda r: r['NAM_BUSNS_MP'] and r['NAM_LAST_PROVR'], lambda r: r['NAM_PROVR_ALT'], lambda r: r['IDN_NPI'], lambda r: r['NBR_FEIN'], lambda r: r['LicenseNumber'], lambda r: r['EndDate'], lambda r: r['Status']=='Terminated', lambda r: not r['Status'], lambda r: r['NAM_SUFFIX_PROVR']]:
        for r in rows:
            if f(r) and r not in pick: pick.append(r); break
    print('PASAMPLE'); w=io.StringIO(); cw=csv.DictWriter(w,fieldnames=rows[0].keys(),quoting=csv.QUOTE_ALL); cw.writeheader(); [cw.writerow(r) for r in pick]; print(w.getvalue())
    print('RAWHEAD'); print(s[:600])
def ar():
    s=get('https://dhs.arkansas.gov/dhs/portal/exclusions/publicsearch/Download').decode('utf-8','replace')
    rows=list(csv.DictReader(io.StringIO(s))); print('AR rows',len(rows))
    print(collections.Counter((bool(r['Division']),bool(r['Facility Name']),bool(r['Provider Name'])) for r in rows))
    print(collections.Counter(r['Division'] for r in rows).most_common(10))
    print('ARRAW'); L=s.splitlines(); print('\n'.join(L[:6]+L[400:404]+L[1200:1204]+L[-4:]))
for f in (pa,ar):
    try: f()
    except BaseException as e: print('FAILED',f.__name__,e)
