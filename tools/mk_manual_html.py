"""Writes docs/USER-MANUAL.md as one HTML file with its pictures inside, so it can be sent or read offline.
Usage: python tools/mk_manual_html.py OUT.html   (no packages needed)
Print the result to PDF from a browser. Handles only the Markdown the manual uses."""
import base64, html, re, sys
from pathlib import Path

DOCS = Path(__file__).resolve().parent.parent / 'docs'
CSS = '''body{font:11pt/1.4 "Times New Roman",Times,serif;color:#000;max-width:900px;margin:0 auto;padding:24px}
h1{font-size:16pt}h2{font-size:13pt;margin-top:1.6em}h3{font-size:11pt}
img{max-width:100%;display:block;margin:10px 0}
table{border-collapse:collapse;margin:10px 0;width:100%}th,td{border:1px solid #000;padding:3px 6px;text-align:left;vertical-align:top}
code{font:inherit}pre code{font:10pt/1.3 "Courier New",monospace}blockquote{margin:1em 0}hr{display:none}
@media print{@page{size:A4;margin:18mm}body{padding:0;max-width:none}h2,h3,p:has(+table){break-after:avoid}
img{max-height:115mm;width:auto}img,tr,pre,table:not(:has(tr:nth-child(9))){break-inside:avoid}}'''


def slug(t):
    return re.sub(r'[^\w\- ]', '', t.lower()).replace(' ', '-')


def picture(m):
    data = base64.b64encode((DOCS / m[2]).read_bytes()).decode()
    return f'<img alt="{m[1]}" src="data:image/png;base64,{data}">'


def inline(t):
    codes = []
    t = re.sub(r'`([^`]+)`', lambda m: codes.append(m[1]) or f'\0{len(codes) - 1}\0', t)
    t = html.escape(t, quote=False)
    t = re.sub(r'!\[([^\]]*)\]\(([^)]+)\)', picture, t)
    t = re.sub(r'\[([^\]]+)\]\(([^)]+)\)', r'<a href="\2">\1</a>', t)
    t = re.sub(r'\*\*(.+?)\*\*', r'<strong>\1</strong>', t)
    t = re.sub(r'(?<!\*)\*([^*\s][^*]*)\*', r'<em>\1</em>', t)
    return re.sub('\0(\\d+)\0', lambda m: f'<code>{html.escape(codes[int(m[1])])}</code>', t)


def blocks(lines):
    out, i = [], 0
    item = re.compile(r'(\d+\.|-) +')
    while i < len(lines):
        s = lines[i]
        m = item.match(s)
        if not s.strip():
            i += 1
        elif s.startswith('```'):
            j = lines.index('```', i + 1)
            out.append('<pre><code>' + html.escape('\n'.join(lines[i + 1:j])) + '</code></pre>')
            i = j + 1
        elif s.startswith('#'):
            n, t = len(s) - len(s.lstrip('#')), s.lstrip('# ')
            out.append(f'<h{n} id="{slug(t)}">{inline(t)}</h{n}>')
            i += 1
        elif s == '---':
            out.append('<hr>')
            i += 1
        elif s.startswith('|'):
            rows = []
            while i < len(lines) and lines[i].startswith('|'):
                rows.append([inline(c.strip()) for c in lines[i].strip('|').split('|')])
                i += 1
            row = lambda r, tag: '<tr>' + ''.join(f'<{tag}>{c}</{tag}>' for c in r) + '</tr>'
            out.append('<table><thead>' + row(rows[0], 'th') + '</thead><tbody>'
                       + ''.join(row(r, 'td') for r in rows[2:]) + '</tbody></table>')
        elif s.startswith('> '):
            out.append('<blockquote>' + inline(s[2:]) + '</blockquote>')
            i += 1
        elif m:
            tag, items = ('ul' if m[1] == '-' else 'ol'), []
            while i < len(lines) and (m := item.match(lines[i])):
                body, pad = [lines[i][m.end():]], ' ' * m.end()
                i += 1
                while i < len(lines) and (lines[i].startswith('  ') or not lines[i].strip()):
                    body.append(lines[i][len(pad):] if lines[i].startswith(pad) else lines[i].strip())
                    i += 1
                items.append('<li>' + blocks(body) + '</li>')
            out.append(f'<{tag}>' + ''.join(items) + f'</{tag}>')
        else:
            para = []
            while i < len(lines) and lines[i].strip() and not re.match(r'[|#>]|```|(\d+\.|-) ', lines[i]):
                para.append(lines[i])
                i += 1
            out.append('<p>' + inline(' '.join(para)) + '</p>')
    return ''.join(out)


if __name__ == '__main__':
    text = blocks((DOCS / 'USER-MANUAL.md').read_text(encoding='utf-8').splitlines())
    text = re.sub(r'<li><p>((?:(?!</?p>).)*)</p></li>', r'<li>\1</li>', text)
    Path(sys.argv[1]).write_text('<!DOCTYPE html><html lang="en"><head><meta charset="utf-8">'
        '<meta name="viewport" content="width=device-width,initial-scale=1"><title>TrajectoryMap user manual</title>'
        f'<style>{CSS}</style></head><body>{text}</body></html>', encoding='utf-8', newline='\n')
