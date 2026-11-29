"""
Seeds tai_demo_db with 12 months of realistic activity for Mapleco (building materials, 3 shops),
by driving the real API on :8099 as five staff members, one simulated day at a time. After each
day, the rows that day created are dated to that day (the app stamps "today" on some of them).

Usage: python3 seed_demo.py   (normally run by reset-demo.sh)
"""
import datetime as dt
import json
import random
import subprocess
import sys
import time
import urllib.error
import urllib.request

import os
BASE = os.environ.get("TAI_DEMO_API", "http://localhost:8099/api")
DB = "tai_demo_db"
PSQL = [os.environ.get("PSQL", "psql"), "-U", "tai_user", "-d", DB, "-v", "ON_ERROR_STOP=1", "-q"]
START = dt.date(2025, 12, 1)
OPENING = START - dt.timedelta(days=1)
TODAY = dt.date.today()
LAST_CLOSED_MONTH = (TODAY.replace(day=1) - dt.timedelta(days=1)).replace(day=1)  # previous month closes on the 1st
PASSWORD = "Mapleco#2026"
R = random.Random(2026)

problems = []
stats = {"sales": 0, "cancelled_quotes": 0, "purchase_orders": 0, "expenses": 0, "customer_payments": 0,
         "supplier_payments": 0, "returns": 0, "adjustments": 0, "transfers": 0, "bankings": 0}


def log(*a):
    print(*a, flush=True)


# ── HTTP ────────────────────────────────────────────────────────────────────
tokens = {}
emails = {}


def login(who):
    l = raw("POST", "/auth/login", {"email": emails[who], "password": PASSWORD}, None)[1]
    v = raw("POST", "/auth/verify-otp", {"challengeToken": l["data"]["challengeToken"], "code": l["data"]["debugCode"]}, None)[1]
    tokens[who] = v["data"]["accessToken"]


def raw(method, path, body, token):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            status, payload = r.status, r.read()
    except urllib.error.HTTPError as e:
        status, payload = e.code, e.read()
    try:
        return status, json.loads(payload or b"{}")
    except Exception:
        return status, {"raw": payload[:300].decode(errors="replace")}


def api(who, method, path, body=None, ok=(200,), note=None):
    status, payload = raw(method, path, body, tokens.get(who))
    if status == 401:
        login(who)
        status, payload = raw(method, path, body, tokens.get(who))
    if status not in ok:
        problems.append(f"{method} {path} as {who} → {status}: {payload.get('message') if isinstance(payload, dict) else payload}"
                        + (f" ({note})" if note else ""))
        return None
    return payload.get("data") if isinstance(payload, dict) else payload


# ── SQL ─────────────────────────────────────────────────────────────────────
def sql(q):
    out = subprocess.run(PSQL + ["-tAc", q], capture_output=True, text=True)
    if out.returncode != 0:
        raise RuntimeError(out.stderr)
    return out.stdout.strip()


def sql_script(script):
    out = subprocess.run(PSQL, input=script, capture_output=True, text=True)
    if out.returncode != 0:
        raise RuntimeError(out.stderr)


DATED = ["sales", "sale_payments", "sales_returns", "purchase_orders", "supplier_payments", "purchase_returns", "expenses",
         "journal_entries", "stock_adjustments", "notifications", "audit_log", "fixed_assets", "recurring_expenses",
         "opening_balances", "reorder_suggestions", "stock_requests"]


def max_ids():
    q = " union all ".join(f"select '{t}', coalesce(max(id),0) from {t}" for t in DATED)
    return {line.split("|")[0]: int(line.split("|")[1]) for line in sql(q).splitlines()}


def backdate(day, before, hour=8, month_end=False):
    """Everything created since `before` happened on `day`."""
    start = f"timestamp '{day} {hour:02d}:00'"
    parts = []
    for t in DATED:
        parts.append(f"UPDATE {t} SET created_at = {start} + (id - {before[t]}) * interval '75 seconds' WHERE id > {before[t]};")
    if not month_end:
        parts += [
            f"UPDATE sales SET invoice_date = '{day}', updated_at = created_at WHERE id > {before['sales']} AND invoice_date IS NOT NULL;",
            f"UPDATE sales SET updated_at = created_at WHERE id > {before['sales']};",
            f"UPDATE sale_payments SET payment_date = '{day}' WHERE id > {before['sale_payments']} AND payment_date = CURRENT_DATE;",
            f"UPDATE purchase_orders SET updated_at = created_at WHERE id > {before['purchase_orders']};",
            f"UPDATE journal_entries SET entry_date = '{day}' WHERE id > {before['journal_entries']} "
            f"AND source_type NOT IN ('CLOSING', 'DEPRECIATION') AND COALESCE(reference, '') <> 'Opening balances';",
            f"UPDATE journal_entry_lines SET reconciled_date = '{day}' WHERE reconciled_date = CURRENT_DATE;",
            f"UPDATE expenses SET voided_at = created_at WHERE voided_at IS NOT NULL AND id > {before['expenses']};",
        ]
    sql_script("BEGIN;\n" + "\n".join(parts) + "\nCOMMIT;")


# ── Master data ─────────────────────────────────────────────────────────────
STAFF = [
    ("admin", "Patrick Nshimiyimana", "ADMIN"),
    ("manager", "Claudine Mukamana", "MANAGER"),
    ("sales1", "Aline Uwase", "SALESPERSON"),
    ("sales2", "Eric Habimana", "SALESPERSON"),
    ("store", "Jean Bosco Niyonzima", "STOREKEEPER"),
    ("accountant", "Grace Ingabire", "ACCOUNTANT"),
]

NEW_CUSTOMERS = [
    ("Walk-in Customer", "Retail", 0, None),
    ("Gasabo Hardware Center", "Retail", 600000, "Kimironko, Gasabo"),
    ("Kicukiro Building Materials", "Retail", 800000, "Sonatubes, Kicukiro"),
    ("Rubavu Construction Ltd", "Wholesale", 2500000, "Gisenyi, Rubavu"),
    ("Nyagatare Builders Group", "Wholesale", 1800000, "Nyagatare town"),
    ("Rwamagana Hardware & Paints", "Retail", 400000, "Rwamagana"),
    ("Bugesera Roofing Experts", "Contractor", 1200000, "Nyamata, Bugesera"),
    ("Kayonza Contractors Ltd", "Wholesale", 2000000, "Kayonza"),
    ("Remera Home Finishes", "Retail", 300000, "Remera, Gasabo"),
    ("Muhanga Steel Fabricators", "Contractor", 1500000, "Muhanga"),
    ("Rusizi Lakeside Builders", "Wholesale", 1600000, "Kamembe, Rusizi"),
    ("Kibagabaga Villas Project", "Contractor", 3000000, "Kibagabaga, Gasabo"),
    ("Jean Claude Mugabo", "Retail", 0, "Kanombe"),
    ("Diane Uwimana", "Retail", 0, "Gikondo"),
    ("Emmanuel Nkurunziza", "Retail", 0, "Nyamirambo"),
    ("Gisenyi Beach Hotels Ltd", "Contractor", 2500000, "Gisenyi, Rubavu"),
    ("CHUK Renovation Works", "Contractor", 2000000, "Nyarugenge"),
    ("Nyarugenge Paint House", "Retail", 500000, "Nyarugenge"),
]
NEW_SUPPLIERS = [("SteelRwa Industries", "Jabana, Gasabo"), ("Ruliba Clays Ltd", "Ruliba, Nyarugenge")]

# product id → (supplier name, retail qty range, popularity)
PRODUCTS = {
    1: ("Cimerwa Cement Ltd", (5, 40), 10), 2: ("Cimerwa Cement Ltd", (5, 40), 14), 85: ("Cimerwa Cement Ltd", (5, 30), 5),
    3: ("Rwanda Steel Works", (10, 60), 6), 4: ("SteelRwa Industries", (10, 60), 5), 5: ("Rwanda Steel Works", (10, 80), 4),
    6: ("Ruliba Clays Ltd", (100, 700), 6), 7: ("Ruliba Clays Ltd", (100, 900), 5),
    8: ("Eastern Africa Roofing Co.", (10, 50), 6), 9: ("Eastern Africa Roofing Co.", (4, 16), 3),
    10: ("Rwanda Trading House Ltd", (1, 5), 3), 11: ("Rwanda Trading House Ltd", (1, 5), 3),
    12: ("Rwanda Trading House Ltd", (2, 15), 3), 13: ("Rwanda Trading House Ltd", (2, 15), 3),
    14: ("Kigali Building Supplies", (1, 3), 2), 15: ("Kigali Building Supplies", (2, 8), 2),
    16: ("Kigali Building Supplies", (1, 2), 1), 17: ("Kigali Building Supplies", (2, 8), 4),
    18: ("Kigali Building Supplies", (2, 8), 3), 19: ("Rwanda Trading House Ltd", (10, 60), 4),
}
SEASON = {1: 1.0, 2: 1.0, 3: 0.8, 4: 0.7, 5: 0.75, 6: 1.15, 7: 1.25, 8: 1.3, 9: 1.2, 10: 0.95, 11: 0.9, 12: 1.1}
WH_SHARE = None  # filled from warehouses: Kigali 60%, others 20%

state = {
    "cash": 0.0, "bank": 0.0,
    "owed": {},          # customer id → owed estimate
    "credit_sales": [],  # dicts: id, customer, due, owed
    "recent_sales": [],  # dicts: id, date, lines, payment, total, customer
    "po_owed": [],       # dicts: id, received_on, owed, paid_after
    "partial_pos": [],   # dicts: id, line_id, remaining
}


def money(x):
    return round(x + 0.0, 2)


# ── Setup (day before the first day) ──────────────────────────────────────────
def setup():
    # Staff accounts with their roles.
    for key, name, role in STAFF:
        email = f"{name.split()[0].lower()}.{name.split()[-1].lower()}@mapleco-demo.rw"
        emails[key] = email
        status, reg = raw("POST", "/auth/register", {"fullName": name, "email": email, "password": PASSWORD, "roleName": "STAFF"}, None)
        uid = reg.get("data", {}).get("userId") if status == 200 else int(sql(f"select id from users where email = '{email}'"))
        sql_script(f"delete from user_roles where user_id = {uid}; insert into user_roles (user_id, role_id) select {uid}, id from roles where name = '{role}';")
        login(key)
    log("staff ready:", ", ".join(n for _, n, _ in STAFF))

    ids = {}
    ids["accounts"] = {a["code"]: a["id"] for a in api("admin", "GET", "/accounts")}
    ids["warehouses"] = {w["name"]: w["id"] for w in api("admin", "GET", "/warehouses") if w["active"]}
    ids["payment_accounts"] = {a["method"]: a["id"] for a in api("admin", "GET", "/payment-accounts") if a["active"]}

    for name, address in NEW_SUPPLIERS:
        api("manager", "POST", "/suppliers", {"name": name, "address": address, "phone": "+2507" + str(R.randint(10000000, 99999999))}, ok=(200, 409))
    ids["suppliers"] = {s["name"]: s["id"] for s in api("admin", "GET", "/suppliers")}

    existing = {c["name"] for c in api("admin", "GET", "/customers")}
    for name, cat, limit, address in NEW_CUSTOMERS:
        if name in existing:
            continue
        api("sales1", "POST", "/customers", {"name": name, "customerCategory": cat, "creditLimit": limit, "address": address,
                                            "phone": "+2507" + str(R.randint(10000000, 99999999))})
    ids["customers"] = {c["name"]: c for c in api("admin", "GET", "/customers") if c["active"]}
    ids["products"] = {p["id"]: p for p in api("admin", "GET", "/products?size=500")["content"] if p["active"]}
    ids["categories"] = {c["code"]: c["id"] for c in api("admin", "GET", "/expenses/categories")}
    return ids


def opening_balances(ids):
    kgl, msz, huy = ids["warehouses"]["Kigali"], ids["warehouses"]["Musanze"], ids["warehouses"]["Huye"]
    stock = []
    for pid, p in ids["products"].items():
        rl = float(p["reorderLevel"])
        for wh, mult in ((kgl, 6), (msz, 3), (huy, 2.5)):
            qty = max(int(rl * mult * R.uniform(0.9, 1.2)), 5)
            stock.append({"productId": pid, "warehouseId": wh, "quantity": qty})
    momo, bank = ids["payment_accounts"]["MOBILE_MONEY"], ids["payment_accounts"]["BANK_TRANSFER"]
    body = {"asOfDate": str(OPENING), "cash": 3200000, "banks": [{"paymentAccountId": momo, "amount": 1450000},
                                                                 {"paymentAccountId": bank, "amount": 12600000}],
            "stock": stock, "notes": "Stock counted on 30 Nov 2025; cash counted; MoMo and BK balances from statements."}
    ob = api("accountant", "POST", "/opening-balances", body)
    state["cash"], state["bank"] = 3200000.0, 14050000.0
    log(f"opening balances: capital {ob['capital']:,}")


EXISTING_ASSETS = [
    ("Toyota Dyna 3-ton truck RAE 512 B", "VEHICLES", "2023-05-20", 18500000, 60, 3000000),
    ("Office computers (4) and printer", "COMPUTERS", "2024-09-10", 3200000, 36, 0),
    ("Warehouse shelving and racks — Kigali", "FURNITURE", "2024-02-01", 4500000, 60, 0),
    ("Forklift Toyota 2.5t (used)", "MACHINERY", "2024-11-15", 9800000, 72, 1500000),
    ("Motorcycle Bajaj Boxer (old)", "VEHICLES", "2021-03-12", 1400000, 48, 0),
]


def months_between(a, b):
    return (b.year - a.year) * 12 + (b.month - a.month)


def existing_assets(ids):
    """Registered as already owned; their schedules then continue from December 2025."""
    created = {}
    for name, cat, acq, cost, life, residual in EXISTING_ASSETS:
        acq_d = dt.date.fromisoformat(acq)
        first = (acq_d.replace(day=1) + dt.timedelta(days=32)).replace(day=1)
        elapsed = max(0, months_between(first, START))
        depreciable = cost - residual
        opening = min(depreciable, round(depreciable / life * elapsed, 2))
        a = api("accountant", "POST", "/fixed-assets", {"name": name, "category": cat, "acquisitionDate": acq, "amountPaid": cost,
                                                       "usefulLifeMonths": life, "residualValue": residual, "funding": "EXISTING",
                                                       "openingDepreciation": opening, "location": "Kigali"})
        remaining = max(1, life - elapsed)
        sql_script(f"UPDATE fixed_assets SET depreciation_start = '{START}', depreciation_months = {remaining}, "
                   f"depreciation_base = opening_depreciation WHERE id = {a['id']};")
        created[name] = a["id"]
    return created


RECURRING = [
    # name, category code, amount, variable, frequency, weekdays, start, method, payee, has_vat
    ("Kigali warehouse rent", "5300", 600000, False, "MONTHLY", None, "2025-12-01", "BANK_TRANSFER", "Nyarutarama Properties Ltd", False),
    ("Musanze shop rent", "5300", 250000, False, "MONTHLY", None, "2025-12-05", "MOBILE_MONEY", "Musanze Plaza", False),
    ("Huye shop rent", "5300", 220000, False, "MONTHLY", None, "2025-12-05", "MOBILE_MONEY", "Huye Commercial House", False),
    ("Staff salaries", "5310", 2850000, False, "MONTHLY", None, "2025-12-28", "BANK_TRANSFER", "Staff payroll", False),
    ("Casual loaders", "5345", 18000, False, "DAILY", [1, 2, 3, 4, 5, 6], "2025-12-01", "CASH", "Daily loaders", False),
    ("Electricity (REG)", "5320", 95000, True, "MONTHLY", None, "2025-12-10", "MOBILE_MONEY", "REG", True),
    ("Water (WASAC)", "5320", 28000, True, "MONTHLY", None, "2025-12-12", "MOBILE_MONEY", "WASAC", True),
    ("Internet and phones", "5360", 65000, False, "MONTHLY", None, "2025-12-03", "MOBILE_MONEY", "MTN Rwanda", True),
    ("Security guards", "5410", 180000, False, "MONTHLY", None, "2025-12-30", "BANK_TRANSFER", "Intersec Security", False),
    ("Truck and forklift insurance", "5420", 480000, False, "YEARLY", None, "2026-01-15", "BANK_TRANSFER", "Sanlam Rwanda", False),
    ("Trading licence (RRA)", "5380", 120000, False, "YEARLY", None, "2026-03-31", "BANK_TRANSFER", "Kigali City / RRA", False),
]


def recurring(ids):
    out = []
    for name, code, amount, variable, freq, weekdays, start, method, payee, vat in RECURRING:
        body = {"name": name, "categoryId": ids["categories"][code], "amount": amount, "variableAmount": variable, "hasVat": vat,
                "frequency": freq, "weekdays": weekdays, "startDate": start, "paidMethod": method, "payee": payee,
                "paidAccountId": ids["payment_accounts"].get(method)}
        r = api("accountant", "POST", "/recurring-expenses", body)
        out.append((r["id"], name, freq, dt.date.fromisoformat(start), weekdays, amount, variable, method))
    return out


def occurs(t, day):
    _, _, freq, start, weekdays, *_ = t
    if day < start:
        return False
    if freq == "DAILY":
        return day.isoweekday() in weekdays
    if freq == "MONTHLY":
        import calendar
        return day.day == min(start.day, calendar.monthrange(day.year, day.month)[1])
    if freq == "YEARLY":
        return day.month == start.month and day.day == start.day
    return False


# ── A day of business ─────────────────────────────────────────────────────────
def stock_levels(ids):
    levels = {}
    for wh in ids["warehouses"].values():
        for s in api("store", "GET", f"/stock/warehouse/{wh}") or []:
            levels[(s["productId"], wh)] = float(s["quantity"])
    return levels


def pay_from(amount, prefer_bank=True):
    """Which way an outgoing payment goes, given rough balances."""
    if prefer_bank and state["bank"] > amount + 1500000:
        return "BANK_TRANSFER"
    if state["cash"] > amount + 300000:
        return "CASH"
    if state["bank"] > amount + 500000:
        return "BANK_TRANSFER"
    return None


def spend(method, amount):
    if method == "CASH":
        state["cash"] -= amount
    else:
        state["bank"] -= amount


def receive_money(method, amount):
    if method == "CASH":
        state["cash"] += amount
    else:
        state["bank"] += amount


def acct(ids, method):
    return ids["payment_accounts"].get(method) if method != "CASH" else None


def restock(ids, day, levels):
    kgl = ids["warehouses"]["Kigali"]
    # Finish partial deliveries first.
    still = []
    for p in state["partial_pos"]:
        if api("store", "POST", f"/purchase-orders/{p['id']}/receive", {"lines": [{"lineId": p["line_id"], "quantityReceived": p["remaining"]}]}):
            for o in state["po_owed"]:
                if o["id"] == p["id"]:
                    o["owed"] += p["remaining"] * p["unit_cost"] * 1.18
        else:
            still.append(p)
    state["partial_pos"] = still

    by_supplier = {}
    for (pid, wh), qty in levels.items():
        p = ids["products"].get(pid)
        if not p:
            continue
        rl = float(p["reorderLevel"])
        if qty >= rl * (3 if wh == kgl else 1.5):
            continue
        target = rl * (8 if wh == kgl else 3.5)
        need = int(target - qty)
        if need <= 0:
            continue
        # Branches are topped up from Kigali when Kigali has plenty.
        if wh != kgl and levels.get((pid, kgl), 0) > rl * 5 + need:
            if api("store", "POST", "/stock/transfers", {"productId": pid, "sourceWarehouseId": kgl, "destinationWarehouseId": wh,
                                                          "quantity": need, "reason": "Branch top-up"}):
                levels[(pid, kgl)] -= need
                levels[(pid, wh)] = qty + need
                stats["transfers"] += 1
            continue
        by_supplier.setdefault((PRODUCTS.get(pid, ("Kigali Building Supplies",))[0], wh), []).append((pid, need))

    for (supplier, wh), items in by_supplier.items():
        lines = []
        value = 0
        for pid, need in items:
            base = float(ids["products"][pid]["costPrice"])
            drift = 1 + 0.003 * months_between(START, day) + R.uniform(-0.03, 0.03)
            unit = int(round(base * drift / 10.0)) * 10
            lines.append({"productId": pid, "quantityOrdered": need, "unitCost": unit})
            value += need * unit
        gross = value * 1.18
        method = None
        if R.random() < 0.3:
            method = pay_from(gross)
        body = {"supplierId": ids["suppliers"][supplier], "warehouseId": wh, "orderDate": str(day),
                "paymentType": "CASH" if method else "CREDIT", "paidMethod": method, "paidAccountId": acct(ids, method) if method else None,
                "notes": "Restock", "lines": lines}
        po = api("manager", "POST", "/purchase-orders", body)
        if not po:
            continue
        api("manager", "PATCH", f"/purchase-orders/{po['id']}/submit")
        partial_line = po["lines"][0] if (len(po["lines"]) > 1 or float(po["lines"][0]["quantityOrdered"]) > 20) and R.random() < 0.12 else None
        recv = []
        received_value = 0
        for l in po["lines"]:
            q = float(l["quantityOrdered"])
            if partial_line and l["id"] == partial_line["id"]:
                part = int(q * 0.6)
                state["partial_pos"].append({"id": po["id"], "line_id": l["id"], "remaining": q - part, "unit_cost": float(l["unitCost"])})
                q = part
            if q > 0:
                recv.append({"lineId": l["id"], "quantityReceived": q})
                received_value += q * float(l["unitCost"])
        if recv and api("store", "POST", f"/purchase-orders/{po['id']}/receive", {"lines": recv}):
            for r_ in recv:
                pid = next(l["productId"] for l in po["lines"] if l["id"] == r_["lineId"])
                levels[(pid, wh)] = levels.get((pid, wh), 0) + r_["quantityReceived"]
            owed = received_value * 1.18
            # Iron sheets sometimes arrive dented: a few go back to the supplier.
            sheets = next((l for l in po["lines"] if l["productId"] == 8 and any(r_["lineId"] == l["id"] for r_ in recv)), None)
            if sheets and not method and R.random() < 0.35:
                back = R.randint(2, 4)
                ret = api("store", "POST", f"/purchase-orders/{po['id']}/returns", {"returnDate": str(day), "refundMethod": "ACCOUNT_CREDIT",
                          "reason": "Dented iron sheets on delivery", "lines": [{"purchaseOrderLineId": sheets["id"], "quantity": back}]})
                if ret:
                    owed -= float(ret.get("totalAmount") or 0)
                    levels[(8, wh)] = levels.get((8, wh), 0) - back
                    stats["returns"] += 1
            if method:
                spend(method, received_value * 1.18)
            else:
                state["po_owed"].append({"id": po["id"], "owed": owed, "pay_on": day + dt.timedelta(days=R.randint(21, 40))})
        stats["purchase_orders"] += 1
        # Cost prices move with what was paid (moving average): refresh what we know.
    for pid in {pid for items in by_supplier.values() for pid, _ in items}:
        p = api("admin", "GET", f"/products/{pid}")
        if p:
            ids["products"][pid] = p


def pick_customer(ids):
    cs = ids["customers"]
    r = R.random()
    if r < 0.35:
        return cs["Walk-in Customer"]
    if r < 0.5:
        return cs[R.choice(["Jean Claude Mugabo", "Diane Uwimana", "Emmanuel Nkurunziza", "shema roger"])]
    trade = [c for c in cs.values() if c["name"] not in ("Walk-in Customer", "Jean Claude Mugabo", "Diane Uwimana", "Emmanuel Nkurunziza", "shema roger")]
    return R.choice(trade)


def sell(ids, day, levels, open_quote=False):
    customer = pick_customer(ids)
    wholesale = customer.get("customerCategory") in ("Wholesale", "Contractor")
    whs = list(ids["warehouses"].values())
    wh = R.choices(whs, weights=[0.6, 0.2, 0.2])[0]
    pids = list(PRODUCTS.keys())
    weights = [PRODUCTS[p][2] for p in pids]
    lines, seen = [], set()
    for _ in range(R.choices([1, 2, 3, 4], weights=[45, 30, 17, 8])[0]):
        pid = R.choices(pids, weights=weights)[0]
        if pid in seen or pid not in ids["products"]:
            continue
        lo, hi = PRODUCTS[pid][1]
        qty = R.randint(lo, hi) * (R.choice([1, 2, 2, 3]) if wholesale else 1)
        available = levels.get((pid, wh), 0)
        if available < 1:
            continue
        qty = min(qty, int(available))
        if qty <= 0:
            continue
        seen.add(pid)
        discount = R.choice([0, 0, 2, 3, 5]) if wholesale else 0
        lines.append({"productId": pid, "quantity": qty, "unitPrice": float(ids["products"][pid]["sellingPrice"]), "discountPercent": discount})
    if not lines:
        return
    net = sum(l["quantity"] * l["unitPrice"] * (1 - l["discountPercent"] / 100) for l in lines)
    total = money(net * 1.18)

    cid = customer["id"]
    limit = float(customer.get("creditLimit") or 0)
    owed = state["owed"].get(cid, 0)
    momo, bank = ids["payment_accounts"]["MOBILE_MONEY"], ids["payment_accounts"]["BANK_TRANSFER"]
    payment = "CASH"
    if limit > 0:
        r = R.random()
        if wholesale and r < 0.55:
            payment = "CREDIT"
        elif wholesale and r < 0.8:
            payment = "PARTIAL"
        elif not wholesale and r < 0.2:
            payment = "CREDIT"
    on_account = total if payment == "CREDIT" else (total * R.uniform(0.4, 0.7) if payment == "PARTIAL" else 0)
    if owed + on_account > limit:
        payment, on_account = "CASH", 0

    method_of = lambda: R.choices(["CASH", "MOBILE_MONEY", "BANK_TRANSFER"], weights=[50, 35, 15])[0]
    body = {"customerId": cid, "warehouseId": wh, "saleDate": str(day), "lines": lines}
    paid_now = []
    if payment == "CASH":
        body["paymentType"] = "CASH"
        if total > 150000 and R.random() < 0.2:  # paid partly by MoMo, the rest in cash
            momo_part = int(total * R.uniform(0.3, 0.7) / 1000) * 1000
            body["paidWith"] = [{"method": "MOBILE_MONEY", "accountId": momo, "amount": momo_part}, {"method": "CASH"}]
            paid_now = [("MOBILE_MONEY", momo_part), ("CASH", total - momo_part)]
        else:
            m = method_of()
            body["paidWith"] = [{"method": m, "accountId": momo if m == "MOBILE_MONEY" else bank if m == "BANK_TRANSFER" else None}]
            paid_now = [(m, total)]
    elif payment == "PARTIAL":
        body["paymentType"] = "CREDIT"
        now = int((total - on_account) / 1000) * 1000
        m = R.choice(["CASH", "MOBILE_MONEY", "BANK_TRANSFER"])
        body["paidWith"] = [{"method": m, "accountId": momo if m == "MOBILE_MONEY" else bank if m == "BANK_TRANSFER" else None, "amount": now}]
        paid_now = [(m, now)]
        on_account = total - now
    else:
        body["paymentType"] = "CREDIT"

    seller = R.choice(["sales1", "sales2"])
    sale = api(seller, "POST", "/sales", body, note=f"{day}")
    if not sale:
        return
    if open_quote:
        if R.random() < 0.5:
            api(seller, "PATCH", f"/sales/{sale['id']}/confirm")
        return
    if R.random() < 0.04:
        api(seller, "PATCH", f"/sales/{sale['id']}/cancel")
        stats["cancelled_quotes"] += 1
        return
    api(seller, "PATCH", f"/sales/{sale['id']}/confirm")
    done = api(seller, "PATCH", f"/sales/{sale['id']}/complete", ok=(200, 409))
    if not done:
        api(seller, "PATCH", f"/sales/{sale['id']}/cancel", ok=(200, 409))
        return
    stats["sales"] += 1
    for l in lines:
        levels[(l["productId"], wh)] -= l["quantity"]
    for m, amount in paid_now:
        receive_money(m, amount)
    if on_account > 0:
        state["owed"][cid] = owed + on_account
        state["credit_sales"].append({"id": sale["id"], "customer": cid, "owed": on_account,
                                      "due": day + dt.timedelta(days=R.randint(14, 45))})
    state["recent_sales"].append({"id": sale["id"], "day": day, "lines": done.get("lines", []) if isinstance(done, dict) else [],
                                  "payment": payment, "total": total, "customer": cid, "wh": wh, "paid_with": paid_now})
    state["recent_sales"] = [s for s in state["recent_sales"] if (day - s["day"]).days <= 10]


def collect(ids, day):
    momo, bank = ids["payment_accounts"]["MOBILE_MONEY"], ids["payment_accounts"]["BANK_TRANSFER"]
    keep = []
    for cs in state["credit_sales"]:
        if day < cs["due"] or R.random() < 0.35:
            keep.append(cs)
            continue
        amount = money(cs["owed"] if R.random() < 0.8 else cs["owed"] * R.uniform(0.4, 0.7))
        m = R.choices(["MOBILE_MONEY", "BANK_TRANSFER", "CASH"], weights=[45, 40, 15])[0]
        body = {"amount": amount, "paymentDate": str(day), "paymentMethod": m, "accountId": momo if m == "MOBILE_MONEY" else bank if m == "BANK_TRANSFER" else None}
        if api(R.choice(["sales1", "sales2", "accountant"]), "POST", f"/sales/{cs['id']}/payments", body, ok=(200, 409)):
            stats["customer_payments"] += 1
            receive_money(m, amount)
            cs["owed"] = money(cs["owed"] - amount)
            state["owed"][cs["customer"]] = state["owed"].get(cs["customer"], 0) - amount
            if cs["owed"] > 1:
                cs["due"] = day + dt.timedelta(days=R.randint(10, 25))
                keep.append(cs)
        else:
            cs["owed"] = 0  # settled some other way (e.g. a return credited the account)
    state["credit_sales"] = keep


def pay_suppliers(ids, day):
    keep = []
    for o in state["po_owed"]:
        if day < o["pay_on"]:
            keep.append(o)
            continue
        amount = money(o["owed"])
        m = pay_from(amount)
        if m is None:
            o["pay_on"] = day + dt.timedelta(days=7)
            keep.append(o)
            continue
        if m == "BANK_TRANSFER" and R.random() < 0.2 and amount < 2000000:
            m = "MOBILE_MONEY"
        body = {"amount": amount, "paymentDate": str(day), "paymentMethod": m, "accountId": acct(ids, m), "notes": "Settlement"}
        if api("accountant", "POST", f"/purchase-orders/{o['id']}/payments", body, ok=(200, 409)):
            spend(m, amount)
            stats["supplier_payments"] += 1
        # 409: already settled by a return credit — nothing more to pay
    state["po_owed"] = keep


def expense(ids, day, code, description, payee, lo, hi, method, vat=False):
    amount = int(R.uniform(lo, hi) / 100) * 100
    m = method if method != "AUTO" else (pay_from(amount, prefer_bank=False) or "BANK_TRANSFER")
    body = {"expenseDate": str(day), "categoryId": ids["categories"][code], "description": description, "payee": payee,
            "amount": amount, "vatAmount": round(amount * 18 / 118, 2) if vat else 0, "paidMethod": m, "paidAccountId": acct(ids, m),
            "reference": f"R-{R.randint(10000, 99999)}"}
    if api("accountant", "POST", "/expenses", body):
        spend(m, amount)
        stats["expenses"] += 1


def daily_expenses(ids, day):
    wd = day.isoweekday()
    if wd in (2, 5):
        expense(ids, day, "5335", "Fuel — delivery truck", R.choice(["SP Remera", "Engen Kicukiro", "Merez Gikondo"]), 35000, 75000, "CASH")
    if wd == 3 and R.random() < 0.5:
        expense(ids, day, "5335", "Fuel — forklift and motorcycle", "SP Remera", 15000, 30000, "CASH")
    if wd in (1, 4) and R.random() < 0.6:
        expense(ids, day, "5330", "Moto and taxi transport — deliveries and bank runs", R.choice(["Moto rider", "Yego Cabs"]), 10000, 40000, "CASH")
    if day.day in (8, 22) and R.random() < 0.6:
        expense(ids, day, "5350", "Receipt books, printer paper, pens", "Librairie Caritas", 15000, 60000, "CASH")
    if day.day == 14 and R.random() < 0.7:
        expense(ids, day, "5340", "Truck service and repairs", R.choice(["Toyota Rwanda", "Gikondo Garage"]), 80000, 420000, "MOBILE_MONEY", vat=True)
    if day.day == 28:
        expense(ids, day, "5370", "Bank charges", "Bank of Kigali", 8000, 18000, "BANK_TRANSFER")
        expense(ids, day, "5370", "Mobile money charges", "MTN Rwanda", 3000, 9000, "MOBILE_MONEY")
    if day.day == 18 and day.month in (1, 4, 7, 10):
        expense(ids, day, "5390", "Radio adverts and flyers", R.choice(["Radio 10", "Kiss FM", "Print House Kigali"]), 150000, 350000, "MOBILE_MONEY", vat=True)
        expense(ids, day, "5400", "Quarterly bookkeeping and tax filing", "Kigali Audit Partners", 300000, 300001, "BANK_TRANSFER", vat=True)
    if day.day == 20 and R.random() < 0.4:
        expense(ids, day, "5430", "Shop repairs — doors, locks, painting", "Local fundi", 60000, 200000, "CASH")
    if day.day == 2:
        expense(ids, day, "5410", "Cleaning materials", "Simba Supermarket", 20000, 35000, "CASH")
    if wd == 6 and R.random() < 0.3:
        expense(ids, day, "5490", "Staff lunch on busy Saturday", "Local restaurant", 25000, 60000, "CASH")


def recurring_due(ids, day, templates):
    for tid, name, freq, start, weekdays, amount, variable, method in templates:
        if not occurs((tid, name, freq, start, weekdays), day):
            continue
        if freq == "DAILY" and R.random() < 0.06:
            api("accountant", "POST", f"/recurring-expenses/{tid}/skip", {"dueDate": str(day), "reason": "No loaders needed that day"})
            continue
        paid = amount
        if variable:
            paid = int(amount * SEASON[day.month] * R.uniform(0.85, 1.2) / 100) * 100
        elif freq == "DAILY" and R.random() < 0.15:
            paid = 24000  # busy day: an extra loader
        body = {"dueDate": str(day), "amount": paid}
        if api("accountant", "POST", f"/recurring-expenses/{tid}/record", body):
            spend(method, paid)
            stats["expenses"] += 1


def customer_return(ids, day):
    candidates = [s for s in state["recent_sales"] if s["lines"] and (day - s["day"]).days >= 1]
    if not candidates:
        return
    s = R.choice(candidates)
    line = R.choice(s["lines"])
    qty = max(1, int(float(line["quantity"]) * R.uniform(0.05, 0.3)))
    damaged = R.random() < 0.3
    if s["payment"] == "CASH":
        refund = R.choice(["CASH", "MOBILE_MONEY"])
    else:
        refund = "ACCOUNT_CREDIT"
    body = {"returnDate": str(day), "refundMethod": refund, "lines": [{"saleLineId": line["id"], "quantity": qty, "condition": "DAMAGED" if damaged else "RESTOCK"}],
            "reason": "Damaged on delivery" if damaged else R.choice(["Ordered too many", "Wrong size", "Project changed"])}
    r = api(R.choice(["sales1", "sales2"]), "POST", f"/sales/{s['id']}/returns", body, ok=(200, 409))
    if r:
        stats["returns"] += 1
        amount = float(r.get("totalAmount") or 0)
        if refund == "ACCOUNT_CREDIT":
            for cs in state["credit_sales"]:
                if cs["id"] == s["id"]:
                    cs["owed"] = max(0, cs["owed"] - amount)
            state["owed"][s["customer"]] = state["owed"].get(s["customer"], 0) - amount
        else:
            spend(refund, amount)
        s["lines"] = []  # one return per sale


def stock_events(ids, day, levels):
    kgl = ids["warehouses"]["Kigali"]
    if R.random() < 0.12:
        pid = R.choice([1, 2, 85])
        wh = R.choice(list(ids["warehouses"].values()))
        if levels.get((pid, wh), 0) > 10:
            q = R.randint(1, 3)
            if api("store", "POST", "/stock/adjustments", {"productId": pid, "warehouseId": wh, "adjustmentType": "DAMAGE", "quantity": q,
                                                           "reason": "Bags burst while offloading"}):
                levels[(pid, wh)] -= q
                stats["adjustments"] += 1
    if day.day == 27 and day.month % 3 == 0:
        # Quarterly count in a branch: a small difference found on a couple of items.
        wh = R.choice([w for w in ids["warehouses"].values() if w != kgl])
        for pid in R.sample([p for p in PRODUCTS if (p, wh) in levels], 2):
            system = levels[(pid, wh)]
            counted = max(0, int(system + R.choice([-3, -2, -1, 1, 2])))
            if counted != system and api("store", "POST", "/stock/adjustments", {"productId": pid, "warehouseId": wh, "adjustmentType": "RECOUNT",
                                                                                  "quantity": counted, "reason": "Quarterly stock count"}):
                levels[(pid, wh)] = counted
                stats["adjustments"] += 1


def bank_cash(ids, day):
    # The day's takings go to the bank each evening; a float stays in the drawer.
    if state["cash"] < 1000000:
        return
    amount = int((state["cash"] - 500000) / 10000) * 10000
    body = {"entryDate": str(day), "description": "Cash banked — BK deposit", "reference": f"DEP-{day:%y%m%d}",
            "lines": [{"accountId": ids["accounts"]["1010"], "debitAmount": amount, "creditAmount": 0},
                      {"accountId": ids["accounts"]["1000"], "debitAmount": 0, "creditAmount": amount}]}
    if api("accountant", "POST", "/journal-entries", body):
        state["cash"] -= amount
        state["bank"] += amount
        stats["bankings"] += 1


def pay_vat(ids, day):
    """On the 15th: last month's VAT return, recorded with the app's own VAT payment action
    (VAT payable cleared against input VAT; the rest paid to RRA from the bank, or a credit carried)."""
    end = day.replace(day=1) - dt.timedelta(days=1)
    r = api("accountant", "POST", "/reports/vat/settle", {"startDate": str(end.replace(day=1)), "endDate": str(end), "paymentDate": str(day),
                                                          "method": "BANK_TRANSFER", "accountId": ids["payment_accounts"]["BANK_TRANSFER"]}, ok=(200, 409))
    if r:
        state["bank"] -= float(r.get("settledAmount") or 0)


def reconcile(ids, through):
    ledger = api("accountant", "GET", f"/accounts/{ids['accounts']['1010']}/ledger?endDate={through}")
    for l in (ledger or {}).get("lines", []):
        if not l["reconciled"] and l["date"] <= str(through):
            api("accountant", "PATCH", f"/accounts/ledger-lines/{l['lineId']}/reconcile")


ASSET_EVENTS = {
    dt.date(2026, 2, 16): ("buy", {"name": "Laptop HP ProBook — accounts office", "category": "COMPUTERS", "amountPaid": 1062000, "vatAmount": 162000,
                                   "paidMethod": "BANK_TRANSFER", "supplier": "Kigali Tech Hub", "invoiceReference": "KTH-2214", "location": "Kigali",
                                   "assignedTo": "Grace Ingabire"}),
    dt.date(2026, 6, 8): ("buy", {"name": "Motorcycle TVS HLX — Musanze deliveries", "category": "VEHICLES", "amountPaid": 2360000, "vatAmount": 360000,
                                  "paidMethod": "BANK_TRANSFER", "supplier": "Rwanda Motor", "invoiceReference": "RM-0917", "location": "Musanze",
                                  "serialNumber": "RD 418 K"}),
    dt.date(2026, 7, 10): ("dispose", ("Motorcycle Bajaj Boxer (old)", 350000, "Sold to a mechanic — replaced by the TVS")),
    dt.date(2026, 8, 20): ("buy", {"name": "Generator 20kVA — Kigali warehouse", "category": "MACHINERY", "amountPaid": 7080000, "vatAmount": 1080000,
                                   "paidMethod": "BANK_TRANSFER", "supplier": "Power Solutions Ltd", "invoiceReference": "PSL-552", "location": "Kigali"}),
}


def asset_events(ids, day, assets):
    ev = ASSET_EVENTS.get(day)
    if not ev:
        return
    kind, data = ev
    if kind == "buy":
        body = dict(data, acquisitionDate=str(day), funding="PAID", paidAccountId=acct(ids, data["paidMethod"]))
        if api("accountant", "POST", "/fixed-assets", body):
            spend(data["paidMethod"], data["amountPaid"])
    else:
        name, proceeds, reason = data
        if api("accountant", "POST", f"/fixed-assets/{assets[name]}/dispose", {"disposalDate": str(day), "proceeds": proceeds, "method": "CASH", "reason": reason}):
            receive_money("CASH", proceeds)


def price_events(ids, day):
    """Price review on the first day and each quarter: selling price 18–25% above the average cost,
    never lowered (what a shop does as supplier prices creep up)."""
    if not (day == START or (day.day == 1 and day.month in (3, 6, 9))):
        return
    changed = 0
    for pid in list(ids["products"]):
        p = api("manager", "GET", f"/products/{pid}") or ids["products"][pid]
        cost, price = float(p["costPrice"]), float(p["sellingPrice"])
        target = int(cost * R.uniform(1.18, 1.25) / 50) * 50
        if target <= price:
            continue
        body = {k: p.get(k) for k in ("sku", "barcode", "name", "description", "categoryId", "brandId", "unitId", "costPrice", "reorderLevel")}
        body["sellingPrice"] = target
        r = api("manager", "PUT", f"/products/{pid}", body)
        if r:
            ids["products"][pid] = r
            changed += 1
    log(f"{day}: price review — {changed} prices raised")


# ── Month end ───────────────────────────────────────────────────────────────
def month_end(month_start):
    end = (month_start + dt.timedelta(days=32)).replace(day=1) - dt.timedelta(days=1)
    api("accountant", "POST", f"/fixed-assets/depreciation/run?month={month_start:%Y-%m}", ok=(200, 409))
    if month_start <= LAST_CLOSED_MONTH:
        api("accountant", "POST", f"/journal-entries/close-period?startDate={month_start}&endDate={end}")


def main():
    t0 = time.time()
    before = max_ids()
    ids = setup()
    opening_balances(ids)
    assets = existing_assets(ids)
    templates = recurring(ids)
    backdate(OPENING, before, hour=16)
    log(f"setup done in {time.time() - t0:.0f}s; existing assets: {len(assets)}, regular expenses: {len(templates)}")

    day = START
    reconciled_through = None
    while day <= TODAY:
        if day.day == 1 and day > START:
            before = max_ids()
            month_end((day - dt.timedelta(days=1)).replace(day=1))
            backdate(day, before, hour=2, month_end=True)
        before = max_ids()
        levels = stock_levels(ids)
        recurring_due(ids, day, templates)
        if day.isoweekday() != 7:
            if day.isoweekday() in (1, 4):
                restock(ids, day, levels)
            growth = 1 + 0.01 * months_between(START, day)
            n = max(1, int(round(R.gauss(5.5, 1.6) * SEASON[day.month] * growth)))
            recent = (TODAY - day).days <= 12
            for i in range(n):
                sell(ids, day, levels, open_quote=recent and R.random() < 0.08)
            collect(ids, day)
            pay_suppliers(ids, day)
            daily_expenses(ids, day)
            if R.random() < 0.18:
                customer_return(ids, day)
            stock_events(ids, day, levels)
            bank_cash(ids, day)
        price_events(ids, day)
        asset_events(ids, day, assets)
        if day.day == 15 and day > START:
            pay_vat(ids, day)
        if day.day == 6:
            through = day.replace(day=1) - dt.timedelta(days=1)
            if through != reconciled_through:
                reconcile(ids, through)
                reconciled_through = through
        backdate(day, before)
        if day.day == 1 or day == TODAY:
            log(f"{day}: {stats['sales']} sales, {stats['purchase_orders']} POs, {stats['expenses']} expenses, "
                f"cash≈{state['cash']:,.0f} bank≈{state['bank']:,.0f}, problems {len(problems)}, {time.time() - t0:.0f}s")
        day += dt.timedelta(days=1)

    # Today: reorder suggestions, as the morning automation would.
    api("manager", "POST", "/reorder-suggestions/refresh", ok=(200, 409))
    api("manager", "POST", "/stock-requests/generate", ok=(200, 409))
    log("STATS", json.dumps(stats))
    log(f"PROBLEMS {len(problems)}")
    for p in problems[:60]:
        log("  ", p)
    log("LOGINS", json.dumps({k: emails[k] for k in emails}), "password:", PASSWORD)


if __name__ == "__main__":
    main()
