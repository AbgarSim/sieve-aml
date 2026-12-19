import re,subprocess,io,openpyxl
def get(u):
    r=subprocess.run(['curl','-sfL','-m','90','--retry','2','-A','Mozilla/5.0 (compatible; sieve-aml)',u],capture_output=True)
    if r.returncode: raise RuntimeError('curl %d'%r.returncode)
    return r.stdout
U={'ny':'https://apps.omig.ny.gov/exclusions/exporttoexcel.aspx',
'ky':'https://www.chfs.ky.gov/agencies/dms/dpi/pe/Documents/KYMedicaidTerminationList.xlsx',
'vt':'https://www.vtmedicaid.com/assets/provEnroll/excludedProvidersList/ExcludedProvidersList.xlsx',
'mt':'https://dphhs.mt.gov/assets/DownloadExcludedorTerminatedProviderlistinExcel.xlsx',
'wa':'https://www.hca.wa.gov/assets/billers-and-providers/termination-exclusion.xlsx',
'wadshs':'https://www.hca.wa.gov/assets/billers-and-providers/termination-exclusion-dshs.xlsx',
'md':'https://health.maryland.gov/mmcp/provider/Documents/sanctioned-list/State_of_MD_Sanctioned_Providers.xlsx'}
for n,u in U.items():
    try:
        wb=openpyxl.load_workbook(io.BytesIO(get(u)),read_only=True,data_only=True)
        for ws in wb.worksheets:
            rows=[r for r in ws.iter_rows(values_only=True) if any(c not in (None,'') for c in r)]
            print('==',n,ws.title,'rows',len(rows))
            for r in rows[:9]: print('  ',[str(c)[:40] if c is not None else '' for c in r][:16])
            if len(rows)>40:
                for r in rows[len(rows)//2:len(rows)//2+2]: print('  ',[str(c)[:40] if c is not None else '' for c in r][:16])
    except Exception as e: print('==',n,'FAILED',e)
b=get('https://mmac.mo.gov/providers/provider-sanctions/').decode('utf-8','replace')
print('MO links',sorted(set(re.findall(r'href="([^"]+\.xlsx)"',b))))
