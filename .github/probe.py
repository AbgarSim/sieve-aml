import subprocess,base64
U={'ky':'https://www.chfs.ky.gov/agencies/dms/dpi/pe/Documents/KYMedicaidTerminationList.xlsx',
'vt':'https://www.vtmedicaid.com/assets/provEnroll/excludedProvidersList/ExcludedProvidersList.xlsx',
'mt':'https://dphhs.mt.gov/assets/DownloadExcludedorTerminatedProviderlistinExcel.xlsx',
'wa':'https://www.hca.wa.gov/assets/billers-and-providers/termination-exclusion.xlsx',
'mo':'https://mmac.mo.gov/wp-content/uploads/MMAC-Sanction-List-2026-10-31.xlsx'}
for k,u in U.items():
    r=subprocess.run(['curl','-sfL','-m','90','--retry','2','-A','Mozilla/5.0 (compatible; sieve-aml)',u],capture_output=True)
    print('==',k,len(r.stdout),flush=True)
    if r.stdout: print('B64BEGIN',k); print(base64.b64encode(r.stdout).decode()); print('B64END',k)
