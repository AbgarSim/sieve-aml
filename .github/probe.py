import re,subprocess
def get(u):
    r=subprocess.run(['curl','-sfL','-m','120','--retry','2','-A','Mozilla/5.0 (compatible; sieve-aml)',u],capture_output=True)
    return r.stdout
b=get('https://www.gub.uy/secretaria-nacional-lucha-contra-lavado-activos-financiamiento-terrorismo/comunicacion/publicaciones/lista-pep').decode('utf-8','replace')
print(sorted(set(re.findall(r'(?:href|src|data-[a-z]+)="([^"]*(?:PEP|pep|xls|files/)[^"]*)"',b)))[:40])
i=b.find('Lista'); print(re.sub(r'\s+',' ',re.sub('<[^>]+>',' ',b))[:2500])
b=get('https://www.gub.uy/secretaria-nacional-lucha-contra-lavado-activos-financiamiento-terrorismo/comunicacion/publicaciones')
print(sorted(set(re.findall(r'href="([^"]*publicaciones/[^"]*)"',b.decode('utf-8','replace'))))[:40])
