import re, os, json, sys
root = sys.argv[1]
eps = []
for dp, _, fs in os.walk(root):
    for f in fs:
        if not f.endswith('Controller.java'): continue
        src = open(os.path.join(dp, f)).read()
        m = re.search(r'@RequestMapping\(\s*(?:value\s*=\s*|path\s*=\s*)?"([^"]*)"', src[:src.find('class ')+200] if 'class ' in src else src)
        base = m.group(1) if m else ''
        cls = src.find('public class')
        class_rule = re.findall(r'@PreAuthorize\(([^\n]*)\)', src[:cls])
        for mm in re.finditer(r'@(Get|Post|Put|Patch|Delete)Mapping(?:\(([^)]*)\))?\s*(?:@[^\n]*\n\s*)*public[^(]*?(\w+)\(', src):
            verb, args, name = mm.group(1).upper(), mm.group(2) or '', mm.group(3)
            pm = re.search(r'"([^"]*)"', args)
            path = base + (pm.group(1) if pm else '')
            # PreAuthorize just above
            head = src[max(0, mm.start()-400):mm.start()+len(mm.group(0))]
            pa = re.findall(r'@PreAuthorize\(([^\n]*)\)', src[mm.start():mm.end()])
            # A method's own rule replaces the class's, as in Spring.
            eps.append({'verb': verb, 'path': path, 'controller': f[:-5], 'method': name,
                        'auth': pa[0] if pa else (class_rule[0] if class_rule else '')})
json.dump(eps, open(sys.argv[2], 'w'), indent=1)
from collections import Counter
c = Counter(e['verb'] for e in eps)
print(len(eps), 'endpoints:', dict(c))
