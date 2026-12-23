/* ==========================================================================
   NewAI Workbench — Markdown 渲染与 SSE 解析模块
   依赖 workbench-core.js 的 escapeHtml。
   ========================================================================== */

function renderMarkdown(text) {
  const lines = escapeHtml(text).replace(/\r\n/g, '\n').split('\n');
  const inline = (value) => value
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/(^|\s)_([^_\n]+)_(?=\s|$|[.,，。；;：:])/g, '$1<em>$2</em>');

  let html = '';
  let listType = null;
  let inCode = false;
  const codeLines = [];

  const closeList = () => {
    if (listType) {
      html += `</${listType}>`;
      listType = null;
    }
  };

  for (const line of lines) {
    const trimmed = line.trim();
    if (/^```/.test(trimmed)) {
      if (inCode) {
        html += `<pre><code>${codeLines.join('\n')}</code></pre>`;
        codeLines.length = 0;
        inCode = false;
      } else {
        closeList();
        inCode = true;
      }
      continue;
    }
    if (inCode) {
      codeLines.push(line);
      continue;
    }
    if (!trimmed) {
      closeList();
      continue;
    }
    let match;
    if ((match = trimmed.match(/^#{1,4}\s+(.+)$/))) {
      closeList();
      html += `<p class="md-heading">${inline(match[1])}</p>`;
      continue;
    }
    if ((match = trimmed.match(/^[-*•]\s+(.+)$/))) {
      if (listType !== 'ul') {
        closeList();
        html += '<ul>';
        listType = 'ul';
      }
      html += `<li>${inline(match[1])}</li>`;
      continue;
    }
    if ((match = trimmed.match(/^\d+[.、)]\s*(.+)$/))) {
      if (listType !== 'ol') {
        closeList();
        html += '<ol>';
        listType = 'ol';
      }
      html += `<li>${inline(match[1])}</li>`;
      continue;
    }
    if ((match = trimmed.match(/^&gt;\s?(.+)$/))) {
      closeList();
      html += `<blockquote>${inline(match[1])}</blockquote>`;
      continue;
    }
    closeList();
    html += `<p>${inline(trimmed)}</p>`;
  }
  if (inCode) html += `<pre><code>${codeLines.join('\n')}</code></pre>`;
  closeList();
  return html || '<p></p>';
}

/* ---------- 从 AI 回答中提取待办 ---------- */


function decodeTokenData(raw) {
  if (typeof raw !== 'string' || !raw) return raw || '';
  try {
    const decoded = JSON.parse(raw);
    return typeof decoded === 'string' ? decoded : raw;
  } catch (error) {
    return raw;
  }
}

function parseSseFrame(frame) {
  let eventName = 'message';
  const dataLines = [];
  const lines = frame.split('\n');
  for (const rawLine of lines) {
    if (!rawLine || rawLine.startsWith(':')) continue;
    const colon = rawLine.indexOf(':');
    const field = colon === -1 ? rawLine : rawLine.slice(0, colon);
    let value = colon === -1 ? '' : rawLine.slice(colon + 1);
    if (value.startsWith(' ')) value = value.slice(1);
    if (field === 'event') eventName = value.trim();
    else if (field === 'data') dataLines.push(value);
  }
  if (!dataLines.length && eventName === 'message') return null;
  return { event: eventName, data: dataLines.join('\n') };
}

