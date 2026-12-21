// Screenshot of the previewer in headless Chrome, after the map has had time to draw, with the
// page's console errors. For checking changes without opening a browser.
//   node shot.js out.png [wait ms] [js to run first, e.g. "document.getElementById('theme').click()"]
const { spawn } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');

const [out = 'shot.png', wait = '9000', pre = ''] = process.argv.slice(2);
const CHROME = '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
const port = 9300 + Math.floor(Math.random() * 500);
const prof = fs.mkdtempSync(path.join(os.tmpdir(), 'mapshot-'));
const chrome = spawn(CHROME, ['--headless=new', '--use-angle=swiftshader', '--enable-unsafe-swiftshader',
  `--remote-debugging-port=${port}`, `--user-data-dir=${prof}`, '--window-size=1960,860', 'about:blank'], { stdio: 'ignore' });
const sleep = (ms) => new Promise((ok) => setTimeout(ok, ms));

(async () => {
  let ws;
  for (let i = 0; i < 50 && !ws; i++) {
    try {
      const list = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
      const page = list.find((t) => t.type === 'page');
      if (page) ws = new WebSocket(page.webSocketDebuggerUrl);
    } catch { await sleep(200); }
  }
  await new Promise((ok) => (ws.onopen = ok));
  let id = 0; const wait4 = {};
  ws.onmessage = (m) => {
    const j = JSON.parse(m.data);
    if (j.id && wait4[j.id]) { wait4[j.id](j.result); delete wait4[j.id]; }
    if (j.method === 'Runtime.exceptionThrown') console.log('ERROR', j.params.exceptionDetails.exception?.description || j.params.exceptionDetails.text);
    if (j.method === 'Runtime.consoleAPICalled' && ['error', 'warning'].includes(j.params.type))
      console.log(j.params.type.toUpperCase(), j.params.args.map((a) => a.value ?? a.description).join(' ').slice(0, 300));
  };
  const send = (method, params = {}) => new Promise((ok) => { wait4[++id] = ok; ws.send(JSON.stringify({ id, method, params })); });
  await send('Runtime.enable');
  await send('Page.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1960, height: 860, deviceScaleFactor: 1, mobile: false });
  await send('Page.navigate', { url: 'http://127.0.0.1:8765/' });
  await sleep(2500);
  if (pre) await send('Runtime.evaluate', { expression: pre });
  await sleep(+wait);
  const shot = await send('Page.captureScreenshot', { format: 'png' });
  fs.writeFileSync(out, Buffer.from(shot.data, 'base64'));
  const r = await send('Runtime.evaluate', { expression: "document.getElementById('readout').textContent" });
  console.log('readout:', r.result.value);
  chrome.kill();
  process.exit(0);
})();
