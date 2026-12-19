import subprocess,io,openpyxl,collections,re,json
r=subprocess.run(['curl','-sfL','-m','90','--retry','2','-A','Mozilla/5.0 (compatible; sieve-aml)','https://apps.omig.ny.gov/exclusions/exporttoexcel.aspx'],capture_output=True)
wb=openpyxl.load_workbook(io.BytesIO(r.stdout),read_only=True)
ws=wb.worksheets[0]
rows=list(ws.iter_rows(values_only=True))
print('types',collections.Counter(x[3] for x in rows[1:]).most_common(60))
print('cell types',collections.Counter(type(x[4]).__name__ for x in rows[1:]))
aka=[x for x in rows[1:] if re.search(r'\b(AKA|DBA|A/K/A|D/B/A|FKA)\b',str(x[0]))]
print('aka',len(aka)); [print(json.dumps([str(c) if c is not None else '' for c in x])) for x in aka[:6]]
ppl=[x for x in rows[1:] if not re.search(r'\d|\b(INC|LLC|CORP|PHARMACY|CENTER|SERVICES?|PC|PLLC|CO|LTD)\b',str(x[0]))]
print('person-like',len(ppl)); import random; random.seed(1)
for x in random.sample(ppl,25): print(json.dumps([str(c) if c is not None else '' for c in x]))
