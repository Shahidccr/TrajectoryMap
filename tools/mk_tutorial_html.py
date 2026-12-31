"""Builds src/main/resources/org/meteothink/trajmap/tutorial.html (shown by Help > Tutorial) from docs/TUTORIAL.md.
Usage: python tools/mk_tutorial_html.py docs/TUTORIAL.md src/main/resources/org/meteothink/trajmap/tutorial.html
Needs: pip install markdown
"""
import markdown, re, sys
md = open(sys.argv[1], encoding='utf-8').read()
# Swing's HTML viewer has no maths or anchors: plain-text formula, no table of contents links
md = re.sub(r'\$\$(.+?)\$\$', lambda m: '<pre>AQI(d) = a(year-month of d) + b1 * share(d)  [+ b2 * retention(d)] + e(d)</pre>', md, flags=re.S)
md = md.replace('$\\alpha$', 'a').replace('$\\beta$', 'b').replace('($0.25\\,\\beta$)', '(0.25 b)')
# the window shows the text only: no pictures and no note about them
md = re.sub(r'\n\n(?: *!\[.*\]\(.*\)|\*The pictures .*\*)(?=\n)', '', md)
md = re.sub(r'^- \[\d\. .*?\]\(#.*?\)\n', '', md, flags=re.M)
md = md.replace('(../README.md#installation)', '(README, Installation)')
body = markdown.markdown(md, extensions=['tables', 'fenced_code'])
body = re.sub(r'<a href="[^"]*">(.*?)</a>', r'\1', body)
css = ('body{font-family:SansSerif;font-size:11pt;margin:10px} h1{font-size:17pt;color:#1f3a5f} h2{font-size:14pt;color:#1f3a5f;'
       'border-bottom:1px solid #ccc} h3{font-size:12pt;color:#333} table{border-collapse:collapse} td,th{border:1px solid #bbb;'
       'padding:3px 6px} th{background:#eef2f7} pre{background:#f4f4f4;padding:6px;font-family:Monospaced;font-size:10pt} code{font-family:Monospaced}')
html = ('<html><head><style>' + css + '</style></head><body>' + body +
        '</body></html>')
html = html.encode('ascii', 'xmlcharrefreplace').decode()
open(sys.argv[2], 'w', encoding='utf-8').write(html)
