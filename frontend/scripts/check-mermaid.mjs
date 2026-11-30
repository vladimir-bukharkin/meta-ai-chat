// Headless-проверка: mermaid.parse на реальном payload из backend (оригинал vs repair).
// Запуск: node scripts/check-mermaid.mjs
import { JSDOM } from 'jsdom';
import { build } from 'esbuild';

const dom = new JSDOM('<!doctype html><html><body></body></html>', { pretendToBeVisual: true });
globalThis.window = dom.window;
globalThis.document = dom.window.document;
Object.defineProperty(globalThis, 'navigator', { value: dom.window.navigator, configurable: true });
globalThis.DOMParser = dom.window.DOMParser;
globalThis.XMLSerializer = dom.window.XMLSerializer;
globalThis.SVGElement = dom.window.SVGElement;
globalThis.Element = dom.window.Element;
globalThis.HTMLElement = dom.window.HTMLElement;
globalThis.requestAnimationFrame = (cb) => setTimeout(cb, 0);

const bundled = await build({
  entryPoints: ['src/mermaidRepair.ts'],
  bundle: true,
  format: 'esm',
  write: false,
});
const { repairMermaid } = await import(
  'data:text/javascript;base64,' + Buffer.from(bundled.outputFiles[0].text).toString('base64')
);

const mermaid = (await import('mermaid')).default;
mermaid.initialize({ startOnLoad: false, securityLevel: 'strict' });

let payload = null;
if (process.argv[2]) {
  payload = (await import('node:fs')).readFileSync(process.argv[2], 'utf-8');
} else {
  const resp = await fetch('http://localhost:8080/api/dialogs', {
    headers: { Authorization: 'Bearer dev-architect' },
  });
  const dialogs = await resp.json();
  for (const d of dialogs) {
    const det = await (await fetch(`http://localhost:8080/api/dialogs/${d.id}`, {
      headers: { Authorization: 'Bearer dev-architect' },
    })).json();
    for (const m of det.messages) {
      for (const w of m.meta?.widgets ?? []) {
        if (w.type === 'diagram') payload = w.payload;
      }
    }
    if (payload) break;
  }
}
if (!payload) {
  console.log('Нет diagram-виджетов в истории');
  process.exit(0);
}

const tryParse = async (label, src) => {
  try {
    await mermaid.parse(src);
    console.log(`${label}: PARSE OK`);
    return true;
  } catch (e) {
    console.log(`${label}: PARSE FAIL — ${String(e.message ?? e).slice(0, 120)}`);
    return false;
  }
};

await tryParse('original ', payload);
const repaired = repairMermaid(payload);
console.log('--- repaired ---\n' + repaired + '\n----------------');
const ok = await tryParse('repaired ', repaired);
process.exit(ok ? 0 : 1);