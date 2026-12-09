import asyncio, base64, io, openpyxl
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
            data = base64.b64decode(await pg.evaluate(JS, form))
            print(form, len(data), data[:4])
            wb = openpyxl.load_workbook(io.BytesIO(data), read_only=True)
            for ws in wb.worksheets:
                print(' sheet', ws.title)
                for r in ws.iter_rows(max_row=4, values_only=True):
                    print('  ', [str(c)[:40] if c is not None else None for c in r])
        await b.close()
asyncio.run(main())
