// Pull the article out of a page: cleaned HTML, plain text and Markdown.
function () {
  const drop = 'script,style,noscript,nav,aside,form,button,iframe,object,embed,svg,canvas,input,select,textarea,dialog,template,link,meta,' +
    '[aria-hidden=true],[role=navigation],[role=complementary],[hidden]:not([hidden=until-found]),[id*=sitenotice i],[id*=banner i],[class*=banner i],[class*=share i],.navbox,.mw-editsection,.reflist,.infobox,.sidebar,.toc,#toc,.metadata,.references,.mw-references-wrap,.minerva__tab-container,.hatnote';
  const len = e => [...e.querySelectorAll('p')].reduce((n, p) => n + p.textContent.trim().length, 0);
  let root = null, best = 0;
  for (const e of document.querySelectorAll('article,main,[role=main],section,div')) {
    const own = [...e.children].filter(c => c.tagName === 'P').reduce((n, p) => n + p.textContent.length, 0);
    const score = own * 2 + len(e) * (/ARTICLE|MAIN/.test(e.tagName) ? 1.2 : 0.4);
    if (score > best) { best = score; root = e; }
  }
  root = root || document.body;
  const c = root.cloneNode(true);
  c.querySelectorAll(drop).forEach(e => e.remove());
  const keep = new Set(['A','P','H1','H2','H3','H4','H5','H6','UL','OL','LI','BLOCKQUOTE','PRE','CODE','EM','I','STRONG','B','IMG','FIGURE','FIGCAPTION','TABLE','TBODY','THEAD','TR','TD','TH','BR','HR','SUP','SUB','DL','DT','DD']);
  const abs = u => { try { const x = new URL(u, document.baseURI); return /^https?:$/.test(x.protocol) ? x.href : ''; } catch (e) { return ''; } };
  const esc = s => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  const html = n => {
    if (n.nodeType === 3) return esc(n.data);
    if (n.nodeType !== 1) return '';
    const t = n.tagName, inner = [...n.childNodes].map(html).join('');
    if (t === 'IMG') { const s = abs(n.currentSrc || n.getAttribute('src') || n.dataset.src || ''); return s ? `<img src="${esc(s)}" alt="${esc(n.alt || '')}">` : ''; }
    if (t === 'BR' || t === 'HR') return `<${t}>`;
    if (!keep.has(t)) return /DIV|SECTION|ARTICLE|HEADER/.test(t) ? `<div>${inner}</div>` : inner;
    if (!inner.trim()) return '';
    if (t === 'A') { const h = abs(n.getAttribute('href') || ''); return h ? `<a href="${esc(h)}">${inner}</a>` : inner; }
    return `<${t}>${inner}</${t}>`;
  };
  const md = (n, list) => {
    if (n.nodeType === 3) return n.data.replace(/\s+/g, ' ');
    if (n.nodeType !== 1) return '';
    const t = n.tagName, kids = l => [...n.childNodes].map(x => md(x, l)).join('');
    if (/^H[1-6]$/.test(t)) return `\n\n${'#'.repeat(+t[1])} ${kids().trim()}\n\n`;
    switch (t) {
      case 'P': case 'DIV': case 'SECTION': case 'FIGURE': return `\n\n${kids().trim()}\n\n`;
      case 'STRONG': case 'B': return kids().trim() ? `**${kids().trim()}**` : '';
      case 'EM': case 'I': return kids().trim() ? `*${kids().trim()}*` : '';
      case 'A': { const h = abs(n.getAttribute('href') || ''), k = kids().trim(); return h && k ? `[${k}](${h})` : k; }
      case 'IMG': { const s = abs(n.getAttribute('src') || ''); return s ? `![${n.alt || ''}](${s})` : ''; }
      case 'UL': case 'OL': return `\n\n${[...n.children].map((x, i) => (t === 'OL' ? `${i + 1}. ` : '- ') + md(x).trim()).join('\n')}\n\n`;
      case 'BLOCKQUOTE': return `\n\n> ${kids().trim().replace(/\n+/g, '\n> ')}\n\n`;
      case 'PRE': return `\n\n\`\`\`\n${n.textContent}\n\`\`\`\n\n`;
      case 'CODE': return `\`${n.textContent}\``;
      case 'BR': return '\n';
      default: return kids();
    }
  };
  const meta = s => { const e = document.querySelector(s); return e ? (e.content || '').trim() : ''; };
  const h1 = [...document.querySelectorAll('h1')].map(e => e.innerText.trim()).find(t => t.length > 1);
  const full = meta('meta[property="og:title"]') || document.title;
  // Prefer the page's own heading when the document title is just that plus the site's name.
  const title = h1 && full.toLowerCase().startsWith(h1.toLowerCase()) ? h1 : full;
  c.querySelectorAll('h1').forEach(e => { if (e.textContent.trim() === title) e.remove(); });
  const paras = c.querySelectorAll('p');
  const text = [...(paras.length > 2 ? paras : c.querySelectorAll('p,li'))].map(e => e.textContent.replace(/\[\d+\]/g, '').replace(/\s+/g, ' ').trim()).filter(s => s.length > 40).join('\n');
  return JSON.stringify({
    title, site: meta('meta[property="og:site_name"]') || location.hostname, by: meta('meta[name=author]'),
    html: [...c.childNodes].map(html).join(''), text,
    md: `# ${title}\n\n<${location.href}>\n\n${md(c).replace(/\n{3,}/g, '\n\n').trim()}\n`,
    words: text.split(/\s+/).length
  });
}
