// Рендер типизированных виджетов (§5.4). Безопасность: без сырых HTML/JS от модели,
// Mermaid securityLevel=strict, Vega-Lite только inline-данные.
import { useEffect, useRef, useState } from 'react';
import MarkdownIt from 'markdown-it';
import mermaid from 'mermaid';
import embed from 'vega-embed';
import hljs from 'highlight.js';
import type { Widget } from '../types';
import { repairMermaid } from '../mermaidRepair';

mermaid.initialize({
  startOnLoad: false,
  securityLevel: 'strict',
  // branded-тема под дизайн-систему MetaChat
  theme: 'base',
  themeVariables: {
    fontFamily: '"Segoe UI", system-ui, sans-serif',
    fontSize: '14px',
    primaryColor: '#eef2ff',
    primaryTextColor: '#1e293b',
    primaryBorderColor: '#818cf8',
    secondaryColor: '#ecfdf5',
    secondaryBorderColor: '#6ee7b7',
    tertiaryColor: '#fff7ed',
    tertiaryBorderColor: '#fdba74',
    lineColor: '#94a3b8',
    textColor: '#334155',
    edgeLabelBackground: '#ffffff',
    clusterBkg: '#f8fafc',
    clusterBorder: '#e2e8f0',
    titleColor: '#1e293b',
    nodeTextColor: '#1e293b',
    actorBkg: '#eef2ff',
    actorBorder: '#818cf8',
    actorTextColor: '#1e293b',
    signalColor: '#64748b',
    signalTextColor: '#334155',
    labelBoxBkgColor: '#eef2ff',
    labelBoxBorderColor: '#818cf8',
    noteBkgColor: '#fefce8',
    noteBorderColor: '#fde047',
  },
  flowchart: { curve: 'basis', padding: 14, nodeSpacing: 42, rankSpacing: 52, useMaxWidth: true },
  sequence: { useMaxWidth: true, mirrorActors: false },
  // иначе render возвращает SVG-«бомбу» вместо reject, и retry с repair не срабатывает
  suppressErrorRendering: true,
});
const md = new MarkdownIt({ html: false, linkify: true });

export function Markdown({ text }: { text: string }) {
  return <div className="md" dangerouslySetInnerHTML={{ __html: md.render(text) }} />;
}

function Diagram({ source }: { source: string }) {
  const [svg, setSvg] = useState('');
  const [error, setError] = useState('');
  const [zoom, setZoom] = useState(1);
  const canvasRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    let cancelled = false;
    const id = `mmd-${Math.random().toString(36).slice(2)}`;
    const attempt = (renderId: string, src: string) =>
      mermaid.render(renderId, src).then((res) => {
        if (/aria-roledescription="error"|Syntax error in text/.test(res.svg)) {
          throw new Error('mermaid error svg');
        }
        return res;
      });
    attempt(id, source)
      .catch(() => attempt(`${id}-r`, repairMermaid(source)))
      .then(({ svg }) => !cancelled && setSvg(svg))
      .catch((e) => !cancelled && setError(String(e)));
    return () => {
      cancelled = true;
    };
  }, [source]);

  const downloadSvg = () => {
    const el = canvasRef.current?.querySelector('svg');
    if (!el) return;
    const blob = new Blob([new XMLSerializer().serializeToString(el)], { type: 'image/svg+xml' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'diagram.svg';
    a.click();
    URL.revokeObjectURL(url);
  };

  if (error) {
    return (
      <div className="widget-card">
        <div className="widget-head"><span>Диаграмма не распознана — исходник</span></div>
        <Code lang="mermaid" source={source} />
      </div>
    );
  }
  return (
    <figure className="widget-card diagram-card">
      <figcaption className="widget-head">
        <span className="widget-title">◈ Диаграмма</span>
        <span className="widget-tools">
          <button title="Уменьшить" onClick={() => setZoom((z) => Math.max(0.5, z - 0.25))}>−</button>
          <span className="zoom-label">{Math.round(zoom * 100)}%</span>
          <button title="Увеличить" onClick={() => setZoom((z) => Math.min(2.5, z + 0.25))}>+</button>
          <button title="Сбросить масштаб" onClick={() => setZoom(1)}>⤢</button>
          <button title="Скачать SVG" onClick={downloadSvg}>⭳</button>
        </span>
      </figcaption>
      <div className="diagram-viewport">
        <div
          ref={canvasRef}
          className="diagram-canvas"
          style={{ transform: `scale(${zoom})`, transformOrigin: 'top left' }}
          dangerouslySetInnerHTML={{ __html: svg }}
        />
      </div>
    </figure>
  );
}

// Рекурсивно: любой ключ url (data.url, datasets[], nested layer/facet/concat/spec) — внешний data-URL.
function containsUrl(node: unknown): boolean {
  if (Array.isArray(node)) return node.some(containsUrl);
  if (node && typeof node === 'object') {
    const obj = node as Record<string, unknown>;
    if ('url' in obj) return true;
    return Object.values(obj).some(containsUrl);
  }
  return false;
}

function Chart({ spec }: { spec: Record<string, unknown> }) {
  const ref = useRef<HTMLDivElement>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    if (!ref.current) return;
    if (containsUrl(spec)) {
      setError('Внешние данные запрещены');
      return;
    }
    embed(ref.current, spec as never, { actions: false }).catch((e) => setError(String(e)));
  }, [spec]);
  if (error) return <Code lang="json" source={JSON.stringify(spec, null, 2)} />;
  return <div ref={ref} className="chart" />;
}

function Table({ columns, rows }: { columns: string[]; rows: string[][] }) {
  const [sort, setSort] = useState<{ col: number; asc: boolean } | null>(null);
  const sorted = sort
    ? [...rows].sort((a, b) => {
        const cmp = String(a[sort.col] ?? '').localeCompare(String(b[sort.col] ?? ''), 'ru', { numeric: true });
        return sort.asc ? cmp : -cmp;
      })
    : rows;
  return (
    <figure className="widget-card">
      <figcaption className="widget-head"><span className="widget-title">▦ Таблица</span></figcaption>
      <div className="table-wrap">
        <table>
          <thead>
            <tr>
              {columns.map((c, i) => (
                <th key={i} onClick={() => setSort({ col: i, asc: sort?.col === i ? !sort.asc : true })}>
                  {c} <span className="sort-mark">{sort?.col === i ? (sort.asc ? '▲' : '▼') : '↕'}</span>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {sorted.map((row, i) => (
              <tr key={i}>{row.map((cell, j) => <td key={j}>{cell}</td>)}</tr>
            ))}
          </tbody>
        </table>
      </div>
    </figure>
  );
}

export function Code({ lang, source }: { lang: string; source: string }) {
  const html = hljs.getLanguage(lang)
    ? hljs.highlight(source, { language: lang }).value
    : md.utils.escapeHtml(source);
  return (
    <pre className="code">
      <div className="code-lang">{lang}</div>
      <code dangerouslySetInnerHTML={{ __html: html }} />
    </pre>
  );
}

function Cards({ title, items }: { title?: string; items: { title?: string; text?: string }[] }) {
  return (
    <div className="cards">
      {title && <h4>{title}</h4>}
      {items.map((item, i) => (
        <details key={i} open={i === 0}>
          <summary>{item.title ?? `Пункт ${i + 1}`}</summary>
          <Markdown text={item.text ?? ''} />
        </details>
      ))}
    </div>
  );
}

export default function WidgetView({ widget }: { widget: Widget }) {
  switch (widget.type) {
    case 'diagram':
      return <Diagram source={String(widget.payload)} />;
    case 'chart':
      return <Chart spec={widget.payload as Record<string, unknown>} />;
    case 'table': {
      const p = widget.payload as { columns: string[]; rows: string[][] };
      return <Table columns={p.columns} rows={p.rows} />;
    }
    case 'code': {
      const p = widget.payload as { lang: string; source: string };
      return <Code lang={p.lang} source={p.source} />;
    }
    case 'cards': {
      const p = widget.payload as { title?: string; items: { title?: string; text?: string }[] };
      return <Cards title={p.title} items={p.items} />;
    }
    case 'markdown':
      return <Markdown text={String(widget.payload)} />;
    default:
      return <Code lang="json" source={JSON.stringify(widget.payload, null, 2)} />;
  }
}