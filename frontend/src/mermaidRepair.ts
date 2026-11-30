// Repair типичных ошибок модели в Mermaid-исходнике. Исходник не теряется:
// при неудаче рендера UI показывает его как code.
// Покрытые ошибки GigaChat:
//  - ID узлов с пробелами → ID[Подпись] (единообразно по графу);
//  - click-строки (интерактив не нужен и ломает strict-рендер);
//  - обратные стрелки `<-- текст --` / `<-- текст -->` → прямые с разворотом;
//  - перенос цели стрелки на новую строку → склейка;
//  - class-ссылки на переименованные узлы.

export function repairMermaid(src: string): string {
  // Fail-closed: repair не должен молча менять структуру графа. Если нормализация ID сливает
  // разные узлы (коллизия), возвращаем исходник — UI покажет его как code, а не «валидную» неверную схему.
  const literalIds = new Set(src.match(/[A-Za-z_][A-Za-z0-9_]*/g) ?? []);
  const normOwners = new Map<string, string>();
  let collision = false;

  // 1) Склейка строк, оборванных на стрелке (модель переносит цель на новую строку).
  // Комментарии (%%) не склеиваем: иначе строка `%% note --` поглощала следующую и удаляла реальное ребро.
  const joined: string[] = [];
  for (const raw of src.split('\n')) {
    const line = raw.trimEnd();
    const prev = joined[joined.length - 1];
    const prevIsComment = prev !== undefined && prev.trimStart().startsWith('%%');
    const lineIsComment = line.trimStart().startsWith('%%');
    if (prev && !prevIsComment && !lineIsComment
        && /(?:-->|---|-\.->|==>|--|<--)$/.test(prev.trimEnd()) && line.trim()) {
      joined[joined.length - 1] = prev.trimEnd() + ' ' + line.trim();
    } else {
      joined.push(raw);
    }
  }

  const idMap = new Map<string, string>();
  const fixNode = (raw: string): string => {
    const text = raw.trim().replace(/;$/, '');
    // узлы с формой/подписью, &-цепочки и quoted-строки не трогаем
    if (!text || /[[({>|&"']/.test(text) || !/\s/.test(text)) return raw;
    const id = text.replace(/\s+/g, '_');
    // Коллизия: нормализованный ID уже занят литеральным узлом или другим текстом → не переписываем.
    const owner = normOwners.get(id);
    if ((owner !== undefined && owner !== text) || (literalIds.has(id) && id !== text)) {
      collision = true;
    }
    normOwners.set(id, text);
    if (!idMap.has(text)) idMap.set(text, `${id}[${text}]`);
    return raw.replace(text, idMap.get(text)!);
  };

  // оператор ребра: `-- подпись -->`, `-->`, `-->|подпись|`, `---`, `-.->`, `==>`
  const edgeOp = /(\s*--[^-]*?-->\s*|\s*(?:-->|---|-\.->|==>|--x|--\))\s*(?:\|[^|]*\|\s*)?)/;

  const repaired = joined
    .filter((line) => !/^\s*click\s/.test(line))
    .map((line) => {
      // 2) Обратные стрелки: `<-- X -->` → прямой; `<-- X --` → разворот направления
      let l = line.replace(/<--\s*([^-]*?)\s*-->/g, '-- $1 -->');
      l = l.replace(/^(.+?)\s*<--\s*([^-]*?)\s*--\s*(.+)$/, '$3 -- $2 --> $1');

      const classMatch = l.match(/^(\s*class\s+)([^;]+?)(\s+\w+\s*;?\s*)$/);
      if (classMatch) {
        const names = classMatch[2].split(',').map((n) => {
          const t = n.trim();
          return idMap.has(t) ? idMap.get(t)!.replace(/\[.*$/, '') : t;
        });
        return classMatch[1] + names.join(',') + classMatch[3];
      }
      if (!edgeOp.test(l)) return l;
      const parts = l.split(edgeOp);
      return parts.map((part, i) => (i % 2 === 0 ? fixNode(part) : part)).join('');
    })
    .join('\n');

  return collision ? src : repaired;
}