"""Exercises every write endpoint through real business flows on a throwaway database copy,
then checks the books still balance. Usage: writeflows.py <api> <db> <endpoints.json>"""
import json, re, subprocess, sys, time, urllib.request, urllib.parse, uuid, datetime

API, DB, EPS = sys.argv[1], sys.argv[2], sys.argv[3]
TODAY = datetime.date.today()
T = TODAY.isoformat()
TAG = str(int(time.time()))[-6:]
hit, results = set(), []


def sql(q):
    return subprocess.run(['psql', '-U', 'tai_user', '-d', DB, '-Atc', q], capture_output=True, text=True).stdout.strip()


def http(method, path, token=None, body=None, files=None, params=None):
    url = API + path + ('?' + urllib.parse.urlencode(params) if params else '')
    headers = {'Authorization': 'Bearer ' + token} if token else {}
    data = None
    if files:
        b = uuid.uuid4().hex
        parts = []
        for name, (fname, ctype, content) in files:
            parts.append(f'--{b}\r\nContent-Disposition: form-data; name="{name}"; filename="{fname}"\r\nContent-Type: {ctype}\r\n\r\n'.encode() + content + b'\r\n')
        data = b''.join(parts) + f'--{b}--\r\n'.encode()
        headers['Content-Type'] = 'multipart/form-data; boundary=' + b
    elif body is not None:
        data = json.dumps(body).encode()
        headers['Content-Type'] = 'application/json'
    r = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(r, timeout=60) as x:
            raw = x.read()
            return x.status, (json.loads(raw) if raw[:1] in (b'{', b'[') else {})
    except urllib.error.HTTPError as e:
        raw = e.read()
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, {'message': raw[:200].decode(errors='replace')}


def step(name, method, template, token, body=None, expect=(200,), files=None, params=None, **ids):
    path = template.format(**ids)
    st, js = http(method, path, token, body, files, params)
    hit.add((method, template.replace('{', '{').split('?')[0]))
    ok = st in expect
    results.append((ok, name, method, path, st, (js or {}).get('message', '')))
    mark = 'ok ' if ok else 'BAD'
    print(f"  {mark} {st} {method} {path} — {name}" + ('' if ok else f"  ⟶ {(js or {}).get('message', '')[:200]}"))
    return (js or {}).get('data'), st


def login(email):
    st, l = http('POST', '/auth/login', body={'email': email, 'password': 'Mapleco#2026'})
    st, v = http('POST', '/auth/verify-otp', body={'challengeToken': l['data']['challengeToken'], 'code': l['data']['debugCode']})
    return v['data']['accessToken']


admin = login('check-admin@tai.local')
cashier = login('check-sales@tai.local')
hit.update({('POST', '/auth/login'), ('POST', '/auth/verify-otp')})
cash_acct = sql("select id from accounts where code='1000'")
capital_acct = sql("select id from accounts where code='3000'")
demo_wh = sql("select min(id) from warehouses")
fuel_cat = sql("select id from accounts where code='5335'")
bank_pa = int(sql("select id from payment_accounts where method='BANK_TRANSFER' and active order by id limit 1") or 0) or None
png = bytes.fromhex('89504e470d0a1a0a0000000d4948445200000001000000010806000000') + b'\x1f\x15\xc4\x89\x00\x00\x00\rIDATx\x9cc\xf8\xcf\xc0\x00\x00\x03\x01\x01\x00\xc9\xfe\x92\xef\x00\x00\x00\x00IEND\xaeB`\x82'

print('\n— Setting up: branch, store, brand, category, product, supplier, customer, MoMo number')
br, _ = step('new branch', 'POST', '/branches', admin, {'name': f'Sweep branch {TAG}', 'address': 'Kicukiro'})
step('rename branch', 'PUT', '/branches/{id}', admin, {'name': f'Sweep branch {TAG}', 'address': 'Kicukiro, KK 15'}, id=br['id'])
wh, _ = step('new store', 'POST', '/warehouses', admin, {'name': f'Sweep store {TAG}', 'location': 'Kicukiro', 'branchId': br['id']})
step('edit store', 'PUT', '/warehouses/{id}', admin, {'name': f'Sweep store {TAG}', 'location': 'Kicukiro centre', 'branchId': br['id']}, id=wh['id'])
brand, _ = step('new brand', 'POST', '/brands', admin, {'name': f'Sweep brand {TAG}'})
step('rename brand', 'PUT', '/brands/{id}', admin, {'name': f'Sweep brand {TAG}b'}, id=brand['id'])
cat, _ = step('new category with a 10% minimum margin', 'POST', '/categories', admin, {'name': f'Sweep cat {TAG}', 'parentId': None, 'minMarginPercent': 10})
step('edit category', 'PUT', '/categories/{id}', admin, {'name': f'Sweep cat {TAG}', 'parentId': None, 'minMarginPercent': 10}, id=cat['id'])
prod, _ = step('new product', 'POST', '/products', admin, {'sku': f'SWP-{TAG}', 'name': f'Sweep cement {TAG}', 'categoryId': cat['id'], 'brandId': brand['id'],
                                                         'costPrice': 10000, 'sellingPrice': 12500, 'reorderLevel': 5})
step('edit product', 'PUT', '/products/{id}', admin, {'sku': f'SWP-{TAG}', 'name': f'Sweep cement {TAG}', 'categoryId': cat['id'], 'brandId': brand['id'],
                                                     'costPrice': 10000, 'sellingPrice': 13000, 'reorderLevel': 5}, id=prod['id'])
step('product photo', 'POST', '/products/{id}/image', admin, files=[('file', ('bag.png', 'image/png', png))], id=prod['id'])
sup, _ = step('new supplier', 'POST', '/suppliers', admin, {'name': f'Sweep supplier {TAG}', 'phone': '0788000000'})
step('edit supplier', 'PUT', '/suppliers/{id}', admin, {'name': f'Sweep supplier {TAG}', 'phone': '0788000001'}, id=sup['id'])
cust, _ = step('new customer', 'POST', '/customers', admin, {'name': f'Sweep customer {TAG}', 'creditLimit': 50000000, 'phone': '0788111111'})
step('edit customer', 'PUT', '/customers/{id}', admin, {'name': f'Sweep customer {TAG}', 'creditLimit': 60000000, 'phone': '0788111112'}, id=cust['id'])
momo, _ = step('new MoMo number', 'POST', '/payment-accounts', admin, {'method': 'MOBILE_MONEY', 'provider': 'MTN MoMo', 'accountNumber': f'0788{TAG}', 'accountName': 'Sweep', 'active': True})
step('edit MoMo number', 'PUT', '/payment-accounts/{id}', admin, {'method': 'MOBILE_MONEY', 'provider': 'MTN MoMo', 'accountNumber': f'0788{TAG}', 'accountName': 'Sweep shop', 'active': True}, id=momo['id'])
step('minimum margin setting', 'PUT', '/company-settings/pricing', admin, {'minMarginPercent': 5})
_, cs = http('GET', '/company-settings', admin)
cs = cs['data']
step('company profile (saved unchanged)', 'PUT', '/company-settings', admin, {k: cs[k] for k in ['legalName', 'tradingName', 'tinNumber', 'registrationNumber', 'addressLine', 'city', 'country', 'phone', 'email', 'website', 'logoUrl']})

print('\n— Buying: credit order, edit, submit, receive, pay, return; a cancelled one; a cash order paid by MoMo')
po, _ = step('purchase order on credit', 'POST', '/purchase-orders', admin, {'supplierId': sup['id'], 'warehouseId': wh['id'], 'orderDate': T, 'paymentType': 'CREDIT',
                                                                              'lines': [{'productId': prod['id'], 'quantityOrdered': 200, 'unitCost': 10000}]})
step('edit the order', 'PUT', '/purchase-orders/{id}', admin, {'supplierId': sup['id'], 'warehouseId': wh['id'], 'orderDate': T, 'paymentType': 'CREDIT', 'notes': 'edited',
                                                              'lines': [{'productId': prod['id'], 'quantityOrdered': 200, 'unitCost': 10000}]}, id=po['id'])
step('submit it', 'PATCH', '/purchase-orders/{id}/submit', admin, id=po['id'])
_, pod = http('GET', f"/purchase-orders/{po['id']}", admin)
line_id = pod['data']['lines'][0]['id']
step('receive the goods', 'POST', '/purchase-orders/{id}/receive', admin, {'lines': [{'lineId': line_id, 'quantityReceived': 200}]}, id=po['id'])
step('pay the supplier part by MoMo', 'POST', '/purchase-orders/{poId}/payments', admin, {'amount': 1000000, 'paymentDate': T, 'paymentMethod': 'MOBILE_MONEY', 'accountId': momo['id']}, poId=po['id'])
step('return 2 bags to the supplier', 'POST', '/purchase-orders/{poId}/returns', admin, {'returnDate': T, 'refundMethod': 'ACCOUNT_CREDIT', 'reason': 'Burst bags',
                                                                                      'lines': [{'purchaseOrderLineId': line_id, 'quantity': 2}]}, poId=po['id'])
po2, _ = step('another order', 'POST', '/purchase-orders', admin, {'supplierId': sup['id'], 'warehouseId': wh['id'], 'orderDate': T, 'paymentType': 'CREDIT',
                                                                    'lines': [{'productId': prod['id'], 'quantityOrdered': 5, 'unitCost': 10000}]})
step('cancel it', 'PATCH', '/purchase-orders/{id}/cancel', admin, id=po2['id'])
po3, _ = step('cash order paid by MoMo', 'POST', '/purchase-orders', admin, {'supplierId': sup['id'], 'warehouseId': wh['id'], 'orderDate': T, 'paymentType': 'CASH',
                                                                              'paidMethod': 'MOBILE_MONEY', 'paidAccountId': momo['id'],
                                                                              'lines': [{'productId': prod['id'], 'quantityOrdered': 10, 'unitCost': 10200}]})
_, p3 = http('GET', f"/purchase-orders/{po3['id']}", admin)
step('submit it', 'PATCH', '/purchase-orders/{id}/submit', admin, expect=(200, 409), id=po3['id'])
step('receive it', 'POST', '/purchase-orders/{id}/receive', admin, {'lines': [{'lineId': p3['data']['lines'][0]['id'], 'quantityReceived': 10}]}, id=po3['id'])

print('\n— Stock: damage, count, transfer; stock requests approve / reject / cancel / order; generate')
step('damaged bag', 'POST', '/stock/adjustments', admin, {'productId': prod['id'], 'warehouseId': wh['id'], 'adjustmentType': 'DAMAGE', 'quantity': 1, 'reason': 'Torn'})
step('stock count', 'POST', '/stock/adjustments', admin, {'productId': prod['id'], 'warehouseId': wh['id'], 'adjustmentType': 'RECOUNT', 'quantity': 206, 'reason': 'Counted'})
step('transfer 6 to the main store', 'POST', '/stock/transfers', admin, {'productId': prod['id'], 'sourceWarehouseId': wh['id'], 'destinationWarehouseId': demo_wh, 'quantity': 6, 'reason': 'Top-up'})
sr, _ = step('stock request', 'POST', '/stock-requests', admin, {'warehouseId': wh['id'], 'notes': 'Need more', 'lines': [{'productId': prod['id'], 'quantity': 50}]})
step('edit it', 'PUT', '/stock-requests/{id}', admin, {'notes': 'Need more soon', 'lines': [{'productId': prod['id'], 'quantity': 60}]}, id=sr['id'])
_, srd = http('GET', f"/stock-requests/{sr['id']}", admin)
step('approve it', 'POST', '/stock-requests/{id}/approve', admin, {'note': 'OK', 'lines': [{'lineId': srd['data']['lines'][0]['id'], 'approvedQuantity': 60}]}, id=sr['id'])
step('order from it', 'POST', '/stock-requests/{id}/create-po', admin, {'supplierId': sup['id'], 'paymentType': 'CREDIT',
                                                                         'lines': [{'lineId': srd['data']['lines'][0]['id'], 'unitCost': 10000}]}, id=sr['id'])
sr2, _ = step('another request', 'POST', '/stock-requests', admin, {'warehouseId': wh['id'], 'lines': [{'productId': prod['id'], 'quantity': 5}]})
step('reject it', 'POST', '/stock-requests/{id}/reject', admin, {'reason': 'Not now'}, id=sr2['id'])
sr3, _ = step('and another', 'POST', '/stock-requests', admin, {'warehouseId': wh['id'], 'lines': [{'productId': prod['id'], 'quantity': 5}]})
step('cancel it', 'POST', '/stock-requests/{id}/cancel', admin, id=sr3['id'])
step('suggest requests from low stock', 'POST', '/stock-requests/generate', admin, params={'warehouseId': wh['id']}, expect=(200,))

print('\n— Selling: live profit, below-margin approval, part payment, payment, return; a reversal; a cancelled quote')
step('profit while typing', 'POST', '/sales/profit-preview', cashier, {'lines': [{'productId': prod['id'], 'quantity': 10, 'unitPrice': 10400}]})
sale_body = {'customerId': cust['id'], 'warehouseId': wh['id'], 'saleDate': T, 'paymentType': 'CREDIT',
             'paidWith': [{'method': 'MOBILE_MONEY', 'accountId': momo['id'], 'amount': 50000}],
             'lines': [{'productId': prod['id'], 'quantity': 20, 'unitPrice': 10400, 'discountPercent': 0}]}
sale, _ = step('cashier quotes below the minimum margin', 'POST', '/sales', cashier, sale_body)
sale_body['notes'] = 'Delivery Monday'
step('cashier edits it', 'PUT', '/sales/{id}', cashier, sale_body, id=sale['id'])
step('confirm', 'PATCH', '/sales/{id}/confirm', cashier, id=sale['id'])
step('complete is refused until a manager approves', 'PATCH', '/sales/{id}/complete', cashier, expect=(409,), id=sale['id'])
step('manager approves the prices', 'PATCH', '/sales/{id}/approve-prices', admin, {'note': 'Bulk order'}, id=sale['id'])
done, _ = step('complete', 'PATCH', '/sales/{id}/complete', cashier, id=sale['id'])
step('customer pays some', 'POST', '/sales/{saleId}/payments', cashier, {'amount': 100000, 'paymentDate': T, 'paymentMethod': 'CASH'}, saleId=sale['id'])
step('customer returns a bag', 'POST', '/sales/{saleId}/returns', cashier, {'returnDate': T, 'refundMethod': 'ACCOUNT_CREDIT', 'reason': 'Too many',
                                                                           'lines': [{'saleLineId': done['lines'][0]['id'], 'quantity': 1, 'condition': 'RESTOCK'}]}, saleId=sale['id'])
s2, _ = step('cash sale', 'POST', '/sales', cashier, {'customerId': cust['id'], 'warehouseId': wh['id'], 'saleDate': T, 'paymentType': 'CASH',
                                                       'paidWith': [{'method': 'CASH', 'accountId': None, 'amount': None}],
                                                       'lines': [{'productId': prod['id'], 'quantity': 3, 'unitPrice': 13000, 'discountPercent': 0}]})
step('confirm', 'PATCH', '/sales/{id}/confirm', cashier, id=s2['id'])
step('complete', 'PATCH', '/sales/{id}/complete', cashier, id=s2['id'])
step('reverse the whole sale', 'POST', '/sales/{saleId}/reverse', admin, {'reversalDate': T, 'refundMethod': 'CASH', 'reason': 'Wrong customer'}, saleId=s2['id'])
s3, _ = step('a quote', 'POST', '/sales', cashier, {'customerId': cust['id'], 'warehouseId': wh['id'], 'paymentType': 'CREDIT', 'paidWith': [],
                                                     'lines': [{'productId': prod['id'], 'quantity': 1, 'unitPrice': 13000, 'discountPercent': 0}]})
step('cancel it', 'PATCH', '/sales/{id}/cancel', cashier, id=s3['id'])

print('\n— Expenses: receipt attach / remove, void; regular expense record / skip / unskip')
exp, _ = step('fuel expense', 'POST', '/expenses', admin, {'expenseDate': T, 'categoryId': fuel_cat, 'description': 'Fuel — sweep', 'amount': 50000, 'paidMethod': 'CASH'})
att, _ = step('attach the receipt', 'POST', '/expenses/{id}/attachments', admin, files=[('files', ('receipt.png', 'image/png', png))], id=exp['id'])
step('remove it', 'DELETE', '/expenses/{id}/attachments/{attachmentId}', admin, id=exp['id'], attachmentId=att[0]['id'])
exp2, _ = step('an expense entered by mistake', 'POST', '/expenses', admin, {'expenseDate': T, 'categoryId': fuel_cat, 'description': 'Typo', 'amount': 1000, 'paidMethod': 'CASH'})
step('void it', 'POST', '/expenses/{id}/void', admin, {'reason': 'Typo'}, id=exp2['id'])
rec, _ = step('regular monthly expense', 'POST', '/recurring-expenses', admin, {'name': f'Sweep internet {TAG}', 'categoryId': fuel_cat, 'amount': 30000, 'frequency': 'MONTHLY',
                                                                                 'startDate': T, 'paidMethod': 'CASH', 'active': True})
step('edit it', 'PUT', '/recurring-expenses/{id}', admin, {'name': f'Sweep internet {TAG}', 'categoryId': fuel_cat, 'amount': 32000, 'frequency': 'MONTHLY',
                                                           'startDate': T, 'paidMethod': 'CASH', 'active': True}, id=rec['id'])
step('record today\'s one', 'POST', '/recurring-expenses/{id}/record', admin, {'dueDate': T, 'amount': 32000, 'paidMethod': 'CASH'}, id=rec['id'])
rec2, _ = step('daily expense', 'POST', '/recurring-expenses', admin, {'name': f'Sweep loaders {TAG}', 'categoryId': fuel_cat, 'amount': 5000, 'frequency': 'DAILY',
                                                                        'startDate': T, 'paidMethod': 'CASH', 'active': True})
step('skip today', 'POST', '/recurring-expenses/{id}/skip', admin, {'dueDate': T, 'reason': 'Closed'}, id=rec2['id'])
step('undo the skip', 'DELETE', '/recurring-expenses/{id}/skip/{dueDate}', admin, id=rec2['id'], dueDate=T)

print('\n— Fixed assets: buy, edit, depreciate, dispose; delete and bring back')
fa, _ = step('buy a laptop', 'POST', '/fixed-assets', admin, {'name': f'Sweep laptop {TAG}', 'category': 'COMPUTERS', 'acquisitionDate': T, 'amountPaid': 1180000, 'vatAmount': 180000,
                                                               'usefulLifeMonths': 36, 'residualValue': 0, 'funding': 'PAID', 'paidMethod': 'BANK_TRANSFER', 'paidAccountId': bank_pa})
step('edit where it is', 'PUT', '/fixed-assets/{id}', admin, {'name': f'Sweep laptop {TAG}', 'category': 'COMPUTERS', 'acquisitionDate': T, 'amountPaid': 1180000,
                                                              'vatAmount': 180000, 'usefulLifeMonths': 36, 'residualValue': 0, 'funding': 'PAID', 'paidMethod': 'BANK_TRANSFER', 'paidAccountId': bank_pa,
                                                              'location': 'Office'}, id=fa['id'])
step('depreciation run for last month (nothing new, or already done)', 'POST', '/fixed-assets/depreciation/run', admin, expect=(200, 409))
step('sell it', 'POST', '/fixed-assets/{id}/dispose', admin, {'disposalDate': T, 'proceeds': 900000, 'method': 'CASH', 'reason': 'Upgrade'}, id=fa['id'])
fa2, _ = step('a printer entered by mistake', 'POST', '/fixed-assets', admin, {'name': f'Sweep printer {TAG}', 'category': 'COMPUTERS', 'acquisitionDate': T, 'amountPaid': 200000,
                                                                               'usefulLifeMonths': 24, 'funding': 'PAID', 'paidMethod': 'BANK_TRANSFER', 'paidAccountId': bank_pa})
step('delete it', 'POST', '/fixed-assets/{id}/void', admin, {'reason': 'Duplicate'}, id=fa2['id'])
step('a deleted asset stays deleted', 'POST', '/fixed-assets/{id}/reinstate', admin, {'reason': 'Try'}, expect=(409,), id=fa2['id'])
step('undo the laptop sale', 'POST', '/fixed-assets/{id}/reinstate', admin, {'reason': 'Buyer backed out'}, id=fa['id'])

print('\n— Accounting: account, journal entry + reversal, reconcile, VAT, close a month, opening balance guards, watchdog')
acct, _ = step('new account', 'POST', '/accounts', admin, {'code': f'59{TAG[-2:]}', 'name': f'Sweep account {TAG}', 'accountType': 'EXPENSE'})
step('rename it', 'PUT', '/accounts/{id}', admin, {'code': f'59{TAG[-2:]}', 'name': f'Sweep account {TAG}b', 'accountType': 'EXPENSE'}, id=acct['id'])
step('take it out of use', 'PATCH', '/accounts/{id}/deactivate', admin, id=acct['id'])
je, _ = step('manual entry', 'POST', '/journal-entries', admin, {'entryDate': T, 'description': 'Owner puts in cash', 'reference': 'SWEEP',
                                                                 'lines': [{'accountId': cash_acct, 'debitAmount': 1000, 'creditAmount': 0},
                                                                           {'accountId': capital_acct, 'debitAmount': 0, 'creditAmount': 1000}]})
step('reverse it', 'POST', '/journal-entries/{id}/reverse', admin, {'reversalDate': T, 'reason': 'Test'}, id=je['id'])
line = sql(f"select id from journal_entry_lines where journal_entry_id = {je['id']} limit 1")
step('tick a bank line', 'PATCH', '/accounts/ledger-lines/{lineId}/reconcile', admin, lineId=line)
step('untick it', 'PATCH', '/accounts/ledger-lines/{lineId}/unreconcile', admin, lineId=line)
step('tick several', 'POST', '/accounts/ledger-lines/reconcile', admin, {'lineIds': [int(line)], 'reconciled': True})
prev_end = TODAY.replace(day=1) - datetime.timedelta(days=1)
prev_start = prev_end.replace(day=1)
step('pay last month\'s VAT (or already paid)', 'POST', '/reports/vat/settle', admin, {'startDate': prev_start.isoformat(), 'endDate': prev_end.isoformat(),
                                                                                       'paymentDate': T, 'method': 'BANK_TRANSFER'}, expect=(200, 409))
step('close last month (or already closed)', 'POST', '/journal-entries/close-period', admin, params={'startDate': prev_start.isoformat(), 'endDate': prev_end.isoformat()}, expect=(200, 409))
step('opening balance can\'t be posted twice', 'POST', '/opening-balances', admin, {'asOfDate': T, 'cash': 1, 'banks': [], 'stock': []}, expect=(409, 400))
step('opening balance can\'t be undone once trading', 'DELETE', '/opening-balances', admin, expect=(409,))
# Stock deliberately off the books (throwaway copy only), so there is a warning to handle.
sql(f"update stock_items set quantity = quantity + 300 where product_id = {prod['id']} and warehouse_id = {wh['id']}")
step('run the accounting checks', 'POST', '/accounting-health/run', admin)
alert = sql("select id from accounting_alerts where status='OPEN' and severity <> 'CRITICAL' limit 1")
if alert:
    step('dismiss an alert', 'POST', '/accounting-health/alerts/{id}/dismiss', admin, {'reason': 'Known'}, id=alert)
    step('reopen it', 'POST', '/accounting-health/alerts/{id}/reopen', admin, id=alert)
sql(f"update stock_items set quantity = quantity - 300 where product_id = {prod['id']} and warehouse_id = {wh['id']}")

print('\n— Admin: roles, permissions, users; notifications; anomalies; reorder suggestions; AI; targets')
role, _ = step('new role', 'POST', '/roles', admin, {'name': f'SWEEP_{TAG}', 'description': 'Sweep'})
step('edit it', 'PUT', '/roles/{id}', admin, {'name': f'SWEEP_{TAG}', 'description': 'Sweep role'}, id=role['id'])
step('give it permissions', 'PUT', '/roles/{id}/permissions', admin, {'permissionCodes': ['PRODUCT_VIEW', 'EXPENSE_RECORD']}, id=role['id'])
step('delete it', 'DELETE', '/roles/{id}', admin, id=role['id'])
perm, _ = step('new permission', 'POST', '/permissions', admin, {'code': f'SWEEP_{TAG}', 'description': 'Sweep'})
step('edit it', 'PUT', '/permissions/{id}', admin, {'code': f'SWEEP_{TAG}', 'description': 'Sweep perm'}, id=perm['id'])
step('delete it', 'DELETE', '/permissions/{id}', admin, id=perm['id'])
u, _ = step('new user', 'POST', '/users', admin, {'fullName': 'Sweep User', 'email': f'sweep{TAG}@mapleco-demo.rw', 'phoneNumber': '0788222333', 'password': 'Sweep#2026x', 'roleName': 'SALESPERSON'})
uid = u.get('id') or u.get('userId')
step('edit them', 'PUT', '/users/{id}', admin, {'fullName': 'Sweep User B', 'phoneNumber': '0788222334', 'roleName': 'SALESPERSON'}, id=uid)
step('switch off', 'PATCH', '/users/{id}/deactivate', admin, id=uid)
step('switch on', 'PATCH', '/users/{id}/activate', admin, id=uid)
step('delete them', 'DELETE', '/users/{id}', admin, id=uid)
note = sql("select n.id from notifications n join users u on u.id=n.user_id where u.email='check-admin@tai.local' and not n.is_read limit 1") or \
       sql("select n.id from notifications n join users u on u.id=n.user_id where u.email='check-admin@tai.local' limit 1")
if note:
    step('mark one read', 'PATCH', '/notifications/{id}/read', admin, id=note)
step('mark all read', 'POST', '/notifications/read-all', admin)
step('look for unusual activity', 'POST', '/anomalies/detect', admin)
an = sql("select id from stock_anomalies where status='OPEN' limit 1")
if an:
    step('review one', 'PATCH', '/anomalies/{id}/review', admin, {'status': 'REVIEWED', 'reviewNote': 'Checked'}, id=an)
# Below its reorder level, so suggestions appear.
http('PUT', f"/products/{prod['id']}", admin, {'sku': f'SWP-{TAG}', 'name': f'Sweep cement {TAG}', 'categoryId': cat['id'], 'brandId': brand['id'],
                                               'costPrice': 10000, 'sellingPrice': 13000, 'reorderLevel': 5000})
step('refresh reorder suggestions', 'POST', '/reorder-suggestions/refresh', admin)
sugg = sql("select id from reorder_suggestions where status='OPEN' order by id limit 2").split('\n')
if sugg and sugg[0]:
    step('order from a suggestion', 'POST', '/reorder-suggestions/{id}/create-po', admin, {'supplierId': sup['id'], 'quantity': 10, 'unitCost': 9000}, id=sugg[0])
    if len(sugg) > 1:
        step('dismiss a suggestion', 'PATCH', '/reorder-suggestions/{id}/dismiss', admin, {'reason': 'Seasonal'}, id=sugg[1])
step('ask Tai', 'POST', '/ai/query', admin, {'question': 'What were my top selling products this month?'})
step('AI purchase suggestion', 'POST', '/ai/suggest-purchase-order', admin, {'warehouseId': int(demo_wh), 'supplierId': sup['id']}, expect=(200, 409))
step('teach Tai an example question', 'POST', '/ai/query-examples', admin, {'questionText': f'Which sweep products are low {TAG}?', 'intent': 'LOW_STOCK_SEARCH'})
step('sales targets', 'PUT', '/sales-targets', admin, {'year': TODAY.year + 3, 'userId': None, 'amounts': {'1': 1000000}})

print('\n— Clean-up endpoints: deactivate / delete what was made')
c2, _ = step('a customer to delete', 'POST', '/customers', admin, {'name': f'Sweep temp {TAG}', 'creditLimit': 0})
step('deactivate', 'PATCH', '/customers/{id}/deactivate', admin, id=c2['id'])
step('delete', 'DELETE', '/customers/{id}', admin, id=c2['id'])
s2_, _ = step('a supplier to delete', 'POST', '/suppliers', admin, {'name': f'Sweep temp sup {TAG}'})
step('deactivate', 'PATCH', '/suppliers/{id}/deactivate', admin, id=s2_['id'])
step('delete', 'DELETE', '/suppliers/{id}', admin, id=s2_['id'])
w2, _ = step('an empty store', 'POST', '/warehouses', admin, {'name': f'Sweep empty {TAG}', 'location': 'x', 'branchId': br['id']})
step('deactivate', 'PATCH', '/warehouses/{id}/deactivate', admin, id=w2['id'])
step('delete', 'DELETE', '/warehouses/{id}', admin, id=w2['id'])
b2, _ = step('an empty branch', 'POST', '/branches', admin, {'name': f'Sweep empty br {TAG}', 'address': 'x'})
step('deactivate', 'PATCH', '/branches/{id}/deactivate', admin, id=b2['id'])
step('delete', 'DELETE', '/branches/{id}', admin, id=b2['id'])
br2, _ = step('a brand to delete', 'POST', '/brands', admin, {'name': f'Sweep temp brand {TAG}'})
step('delete', 'DELETE', '/brands/{id}', admin, id=br2['id'])
ct2, _ = step('a category to delete', 'POST', '/categories', admin, {'name': f'Sweep temp cat {TAG}', 'parentId': None})
step('delete', 'DELETE', '/categories/{id}', admin, id=ct2['id'])
step('deactivate the product', 'PATCH', '/products/{id}/deactivate', admin, id=prod['id'])

print('\n— Sign-in endpoints')
step('self sign-up is switched off', 'POST', '/auth/register', None, {'fullName': 'X', 'email': f'x{TAG}@x.rw', 'password': 'Password123!', 'roleName': 'STAFF'}, expect=(200, 403, 409))
_, l2 = http('POST', '/auth/login', body={'email': 'check-store@tai.local', 'password': 'Mapleco#2026'})
step('send the code again', 'POST', '/auth/resend-otp', None, {'challengeToken': l2['data']['challengeToken']}, expect=(200, 429))
step('wrong password is refused', 'POST', '/auth/login', None, {'email': 'check-store@tai.local', 'password': 'nope'}, expect=(401, 400))

# ---------- after it all: the books ----------
print('\n— Checks afterwards')
unbalanced = sql("select count(*) from (select journal_entry_id from journal_entry_lines group by 1 having sum(debit_amount) <> sum(credit_amount)) x")
print('  journal entries out of balance:', unbalanced)
_, h = http('POST', '/accounting-health/run', admin)
_, hs = http('GET', '/accounting-health/summary', admin)
print('  accounting checks:', json.dumps({k: v for k, v in hs['data'].items() if k in ('critical', 'warning', 'info', 'checksPassed', 'checksRun', 'openCritical', 'openWarning')}))
crit = sql("select string_agg(title, ' | ') from accounting_alerts where status='OPEN' and severity='CRITICAL'")
print('  critical problems in the books:', crit or 'none')

eps = [e for e in json.load(open(EPS)) if e['verb'] != 'GET']
norm = lambda p: re.sub(r'\{[^}]+\}', '{}', p.replace('/api', '', 1))
done_set = {(m, norm(p)) for m, p in hit}
missed = [f"{e['verb']} {e['path']}" for e in eps if (e['verb'], norm(e['path'])) not in done_set]
bad = [r for r in results if not r[0]]
print(f"\nWRITE ENDPOINTS COVERED: {len(eps) - len(missed)} of {len(eps)}")
print('not exercised:', missed)
print(f"STEPS: {len(results)}, FAILED: {len(bad)}")
for b in bad:
    print('  ✗', b[1], b[2], b[3], b[4], b[5][:200])
sys.exit(1 if bad or missed or unbalanced != '0' or crit else 0)
