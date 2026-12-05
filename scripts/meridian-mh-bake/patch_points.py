"""把 remap_points.py 的 newpts.json 寫回 private-team-2f-acupoints.js 的 pts。python3 patch_points.py newpts.json acupoints.js"""
import sys, json, re
newpts = json.load(open(sys.argv[1]))
path = sys.argv[2]
src = open(path).read()
m = re.search(r'(ACUPOINT_DATA = )(\[.*?\n\])(;)', src, re.S)
data = json.loads(m.group(2))
for p in data:
    p['pts'] = newpts[p['code']]
lines = ['[']
for i, p in enumerate(data):
    lines.append('  ' + json.dumps(p, ensure_ascii=False, separators=(',', ':')) + (',' if i < len(data) - 1 else ''))
lines.append(']')
open(path, 'w').write(src[:m.start(2)] + '\n'.join(lines) + src[m.end(2):])
print('patched', len(data))
