import json,collections,re,csv,io,subprocess
def occ():
    def get(u,h=None):
        for i in range(4):
            r=subprocess.run(['curl','-sfL','-m','120','--retry','3','-A','Mozilla/5.0 (compatible; sieve-aml)',u],capture_output=True)
            if r.returncode==0: return r.stdout
            print('curl fail',r.returncode,u[:60])
        raise SystemExit(1)
    d=json.loads(get('https://apps.occ.gov/EASearch/Search/ExportToJSON?Search=&StartDateMinimum=&StartDateMaximum=&TerminationDateMinimum=&TerminationDateMaximum=&ShowIndividualActionsOnly=false&ShowInstitutionActionsOnly=false&ShowTerminatedActionsOnly=false&ShowActiveOnly=false&Category=&Sort=BankName&AutoCompleteSelection=&CurrentPageIndex=0&ItemsPerPage=10&view=Table&IsAdvanced=true'))
    kind=collections.Counter(('I' if x['Individual'] else 'C' if x['Company'] else 'B') for x in d); print(kind)
    subj=collections.Counter((x['Individual'] or x['Company'] or x['Institution'], x['CharterNumber'] if not x['Company'] else '') for x in d); print('subjects',len(subj))
    print('both ind+comp',sum(1 for x in d if x['Individual'] and x['Company']))
    print('noname',sum(1 for x in d if not(x['Individual'] or x['Company'] or x['Institution'])))
    print('commas', collections.Counter(x['Individual'].count(',') for x in d if x['Individual']))
    print([x['Individual'] for x in d if x['Individual'].count(',')!=1][:25])
    print('term values', collections.Counter(x['TerminationDate'] if not re.match(r'\d',x['TerminationDate']) else 'date' for x in d))
    print('start', collections.Counter(x['StartDate'][:2] if not re.match(r'\d\d/\d\d/\d{4}$',x['StartDate']) else 'ok' for x in d))
    print('amount', collections.Counter(x['Amount']=='0.00' for x in d))
    print('loc samples', [x['Location'] for x in d[:2000:150]])
    print(collections.Counter(len(x['StartDocuments']) for x in d))
    print('types',{x['TypeCode']:x['TypeDescription'] for x in d})
    # sample picks
    picks=[]
    multi=[k for k,v in subj.items() if v>=3 and k[1]]
    names=set()
    def add(f):
        for x in d:
            if f(x) and id(x) not in names: names.add(id(x)); picks.append(x); return
    add(lambda x: x['Individual'] and x['TypeCode']=='Prohibition' and x['SubjectMatters'])
    add(lambda x: x['Individual'] and x['TypeCode']=='CMP' and x['Amount']!='0.00' and re.match(r'\d',x['TerminationDate'] or 'N'))
    add(lambda x: x['Individual'] and x['Individual'].count(',')>=2)
    add(lambda x: x['Company'] and x['Institution'])
    add(lambda x: x['Company'] and not x['Institution'])
    add(lambda x: not x['Individual'] and not x['Company'] and x['TypeCode']=='FA')
    add(lambda x: not x['Individual'] and not x['Company'] and x['TypeCode']=='CMP' and float(x['Amount'])>1e6)
    k=multi[0]
    for x in d:
        if (x['Individual'] or x['Company'] or x['Institution'])==k[0] and x['CharterNumber']==k[1]: picks.append(x)
    add(lambda x: x['TerminationDate']=='' )
    add(lambda x: x['Individual'] and not x['Institution'])
    print('SAMPLE'); print(json.dumps(picks[:16],separators=(',',':')))
    
def fed():
    s=get('https://www.federalreserve.gov/supervisionreg/files/enforcementactions.csv').decode('utf-8-sig')
    rows=list(csv.DictReader(io.StringIO(s))); print('fed rows',len(rows), rows[0].keys())
    print(collections.Counter(r['Action'] for r in rows).most_common(40))
    print('ind',sum(1 for r in rows if r['Individual']),'bank',sum(1 for r in rows if r['Banking Organization']),'both',sum(1 for r in rows if r['Individual'] and r['Banking Organization']))
    print('term',sum(1 for r in rows if r['Termination Date']))
    print(collections.Counter(r['Name'] for r in rows).most_common(8)); print(collections.Counter(bool(r['Note']) for r in rows))
    print('FEDSAMPLE'); print(s[:1500]); 
    for r in rows[200:4000:300]: print(json.dumps(r))
    
for f in (occ,fed):
    try: f()
    except BaseException as e: print('FAILED',f.__name__,e)
