// mermaid 원문 목록(JSON: [{id, code}])을 PNG로 그린다. 사용: node render.js list.json outdir
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
(async () => {
  const list = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
  const out = process.argv[3];
  const dir = __dirname;
  const browser = await chromium.launch({ executablePath: process.env.HOME + '/.cache/ms-playwright/chromium-1243/chrome-linux64/chrome' });
  const page = await browser.newPage({ deviceScaleFactor: 2, viewport: { width: 1400, height: 900 } });
  const html = `<!DOCTYPE html><html><head><meta charset="utf-8"><style>
    @font-face{font-family:Pretendard;src:url('file://${dir}/PretendardVariable.woff2') format('woff2');font-weight:100 900}
    body{margin:0;background:#fff;font-family:Pretendard,sans-serif}
    #box{display:inline-block;padding:16px;background:#fff}
  </style><script src="file://${dir}/mermaid.min.js"></script></head><body><div id="box"></div>
  <span style="font-family:Pretendard">가나다 ABC</span></body></html>`;
  fs.writeFileSync(path.join(dir, 'page.html'), html);
  await page.goto('file://' + path.join(dir, 'page.html'));
  await page.evaluate(async () => { await document.fonts.load('16px Pretendard'); await document.fonts.ready; });
  await page.evaluate(() => mermaid.initialize({ startOnLoad: false, theme: 'default', securityLevel: 'loose',
    fontFamily: 'Pretendard, sans-serif', flowchart: { htmlLabels: true, useMaxWidth: false }, sequence: { useMaxWidth: false }, state: { useMaxWidth: false } }));
  let ok = 0, bad = 0;
  for (const item of list) {
    const file = path.join(out, item.id + '.png');
    if (fs.existsSync(file)) { ok++; continue; }
    const err = await page.evaluate(async ({ id, code }) => {
      const box = document.getElementById('box');
      box.innerHTML = '';
      try {
        const { svg } = await mermaid.render('m' + id, code);
        box.innerHTML = svg;
        return null;
      } catch (e) { return String(e && e.message || e); }
    }, item);
    if (err) { bad++; console.log('FAIL', item.id, err.split('\n')[0]); continue; }
    await page.waitForTimeout(50);
    await page.locator('#box').screenshot({ path: file });
    ok++;
  }
  console.log('ok', ok, 'fail', bad);
  await browser.close();
})();
