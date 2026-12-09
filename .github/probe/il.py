import asyncio, base64, io, collections, openpyxl
from playwright.async_api import async_playwright
JS = """async (id) => { const fd = new FormData(document.getElementById(id)); fd.set('FileType','xlsx');
  const r = await fetch('/sanctions/export',{method:'POST',body:fd,credentials:'same-origin'});
  const a = new Uint8Array(await r.arrayBuffer()); let s=''; for (const x of a) s+=String.fromCharCode(x); return btoa(s); }"""
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch()
        pg = await b.new_page()
        await pg.goto('https://nbctf.mod.gov.il/en/sanctions/', timeout=90000)
        await pg.wait_for_selector('#exportOrganizationPopup-form', state='attached', timeout=90000)
        for form in ['exportOrganizationPopup-form', 'exportOperativePopup-form']:
            wb = openpyxl.load_workbook(io.BytesIO(base64.b64decode(await pg.evaluate(JS, form))), read_only=True)
            rows = list(wb.worksheets[0].iter_rows(values_only=True))
            hdr = [str(c) if c else '' for c in rows[1]]
            print(form, 'rows', len(rows) - 2)
            for col in hdr:
                if any(k in col for k in ('Designation Type', 'Designation', 'Comments - English', 'Additional', 'permenant', 'Foreign Designation')):
                    i = hdr.index(col)
                    c = collections.Counter(str(r[i])[:60] for r in rows[2:])
                    print(' ', col, c.most_common(8))
            for r in rows[2:]:
                t = ' '.join(str(x) for x in r if x)
                if any(k in t.lower() for k in ('cancel', 'revoked', 'בוטל', 'ביטול')):
                    print('  CANCEL?', t[:300])
        await b.close()
asyncio.run(main())
