"""Calls every GET endpoint with real ids, as several roles, and checks status against @PreAuthorize."""
import json, re, subprocess, sys, time, urllib.request, urllib.parse
API, DB = sys.argv[1], sys.argv[2]
eps = [e for e in json.load(open(sys.argv[3])) if e['verb'] == 'GET']
def sql(q):
    return subprocess.run(['psql', '-U', 'tai_user', '-d', DB, '-Atc', q], capture_output=True, text=True).stdout.strip().split('\n')[0]
ids = {
    'accounts': sql("select id from accounts where code='1010'"), 'journal-entries': sql("select max(id) from journal_entries"),
    'expenses': sql("select coalesce((select expense_id from expense_attachments limit 1),(select max(id) from expenses))"),
    'fixed-assets': sql("select min(id) from fixed_assets"), 'customers': sql("select customer_id from sales where payment_type='CREDIT' limit 1"),
    'sales': sql("select max(id) from sales where status='COMPLETED'"), 'suppliers': sql("select min(id) from suppliers"),
    'purchase-orders': sql("select max(id) from purchase_orders"), 'roles': sql("select min(id) from roles"), 'users': sql("select min(id) from users"),
    'products': sql("select coalesce((select id from products where image_path is not null limit 1),(select min(id) from products))"),
    'stock-requests': sql("select min(id) from stock_requests"), 'purchase-returns': sql("select min(id) from purchase_returns"),
    'sales-returns': sql("select min(id) from sales_returns"),
}
vars_ = {'saleId': sql("select sale_id from sales_returns limit 1") or ids['sales'], 'poId': sql("select purchase_order_id from purchase_returns limit 1") or ids['purchase-orders'],
         'productId': sql("select product_id from sale_lines group by 1 order by count(*) desc limit 1"), 'warehouseId': sql("select min(id) from warehouses"),
         'attachmentId': sql("select min(id) from expense_attachments")}
today = time.strftime('%Y-%m-%d'); y = time.strftime('%Y')
params = {'from': f'{y}-01-01', 'to': today, 'startDate': f'{y}-01-01', 'endDate': today, 'date': today, 'asOfDate': today, 'year': y,
          'days': '30', 'month': time.strftime('%Y-%m'), 'horizon': 'week', 'limit': '10', 'period': '30'}

def call(token, path):
    q = dict(params)
    if path.startswith('/api/audit-log'):
        q.update({'from': f'{y}-01-01T00:00:00Z', 'to': time.strftime('%Y-%m-%dT23:59:59Z')})
    if path.startswith('/api/ai/'):
        q['productId'] = vars_['productId']
    if path.startswith('/api/ai/seasonal-demand'):
        q.update({'period': 'month', 'targetMonth': str(int(time.strftime('%m')))})
    url = API.replace('/api', '') + path + '?' + urllib.parse.urlencode(q)
    r = urllib.request.Request(url, headers={'Authorization': 'Bearer ' + token})
    t = time.time()
    try:
        with urllib.request.urlopen(r, timeout=60) as x:
            body = x.read(); return x.status, int((time.time() - t) * 1000), body
    except urllib.error.HTTPError as e:
        return e.code, int((time.time() - t) * 1000), e.read()

def login(email):
    def post(p, b):
        r = urllib.request.Request(API + p, data=json.dumps(b).encode(), headers={'Content-Type': 'application/json'}, method='POST')
        return json.loads(urllib.request.urlopen(r).read())
    l = post('/auth/login', {'email': email, 'password': 'Mapleco#2026'})
    v = post('/auth/verify-otp', {'challengeToken': l['data']['challengeToken'], 'code': l['data']['debugCode']})
    tok = v['data']['accessToken']
    perms = set(json.loads(call(tok, '/api/auth/session')[2])['data'].get('permissions', []))
    return tok, perms

def concrete(e):
    p = e['path']
    for k, v in ids.items():
        if p.startswith('/api/' + k + '/{id}'):
            p = p.replace('{id}', v)
    for k, v in vars_.items():
        p = p.replace('{' + k + '}', v or '0')
    return p

def expected(auth, perms):
    if not auth: return True
    needed = re.findall(r"'([A-Z_]+)'", auth)
    return any(n in perms for n in needed)

users = [('Admin', 'check-admin@tai.local'), ('Storekeeper', 'check-store@tai.local'), ('Salesperson', 'check-sales@tai.local')]
admin_tok = None
results, wrong = [], []
skipped = set()
for role, email in users:
    tok, perms = login(email)
    if role == 'Admin': admin_tok = tok
    paths = []
    for e in eps:
        if e['path'] == '/api/reports/catalog/{key}':
            keys = [d['key'] for d in json.loads(call(admin_tok, '/api/reports/catalog')[2])['data']]
            paths += [(e, '/api/reports/catalog/' + k) for k in keys]
        else:
            p = concrete(e)
            if p.endswith('/'):  # nothing of that kind in the data to open
                skipped.add(e['path']); continue
            paths.append((e, p))
    ok = bad = 0
    for e, p in paths:
        st, ms, body = call(tok, p)
        allowed = expected(e['auth'], perms)
        if role == 'Admin':
            results.append((ms, p, st))
            if st != 200 and not (st == 404 and ('image' in p or 'attachments/' in p)):
                wrong.append(f"{role}: {st} {p} — {body[:160]!r}")
        else:
            if allowed and st not in (200, 404):
                wrong.append(f"{role}: {st} on {p} but its rule {e['auth'] or '(any signed-in user)'} allows it")
            if not allowed and st == 200:
                wrong.append(f"{role}: 200 on {p} but its rule {e['auth']} should block it")
        ok += 1
    print(f"{role}: {ok} GET calls")
results.sort(reverse=True)
print('slowest (ms):', [(ms, p) for ms, p, _ in results[:6]])
print('median ms:', sorted(r[0] for r in results)[len(results)//2], '| over 1s:', sum(1 for r in results if r[0] > 1000))
print('not tested (no such record in the demo):', sorted(skipped))
print('PROBLEMS:', len(wrong)); [print(' -', w) for w in wrong]
sys.exit(1 if wrong else 0)
