import {
  LayoutDashboard,
  Sparkles,
  Boxes,
  ShoppingCart,
  Truck,
  BrainCircuit,
  Landmark,
  FileBarChart,
  ShieldCheck,
  Receipt,
  PackagePlus,
  BookOpenCheck,
  UserPlus,
  Wallet,
  ReceiptText,
  PackageSearch,
  Banknote,
  Target,
  Scale,
} from 'lucide-react'
import { REPORT_MENU, reportPath } from '../../pages/reportCentre/reportMenu'

const REPORT_ICONS = { 'Sales reports': ReceiptText, 'Stock & purchase reports': PackageSearch, 'Money reports': Banknote, Performance: Target }

// The app's menu, shared by the sidebar, the header breadcrumbs and the ⌘K search.
// Sections hold rows; a row is either a single link or a group whose children open beneath it.
// `perm` is a permission code (or a list, any of which is enough).
export const NAV_SECTIONS = [
  {
    section: 'Overview',
    rows: [
      { to: '/', label: 'Dashboard', icon: LayoutDashboard, end: true },
      { to: '/ask', label: 'Ask Tai', icon: Sparkles, perm: 'PRODUCT_VIEW' },
    ],
  },
  {
    section: 'Operations',
    rows: [
      {
        group: 'Inventory',
        icon: Boxes,
        items: [
          { to: '/products', label: 'Products', perm: 'PRODUCT_VIEW' },
          { to: '/categories', label: 'Categories', perm: 'PRODUCT_VIEW' },
          { to: '/brands', label: 'Brands', perm: 'PRODUCT_VIEW' },
          { to: '/warehouses', label: 'Warehouses', perm: 'PRODUCT_VIEW' },
          { to: '/stock', label: 'Stock', perm: 'PRODUCT_VIEW' },
          { to: '/stock-requests', label: 'Stock Requests', badgeKey: 'stockRequests', perm: ['STOCK_REQUEST_CREATE', 'STOCK_REQUEST_APPROVE', 'PURCHASE_MANAGE'] },
        ],
      },
      {
        group: 'Sales',
        icon: ShoppingCart,
        items: [
          { to: '/sales', label: 'Sales', perm: 'SALE_VIEW' },
          { to: '/customers', label: 'Customers', perm: 'SALE_VIEW' },
          { to: '/returns', label: 'Returns', perm: ['SALE_VIEW', 'PURCHASE_VIEW'] },
        ],
      },
      {
        group: 'Purchasing',
        icon: Truck,
        items: [
          { to: '/purchase-orders', label: 'Purchase Orders', perm: 'PURCHASE_VIEW' },
          { to: '/suppliers', label: 'Suppliers', perm: 'PURCHASE_VIEW' },
        ],
      },
    ],
  },
  {
    section: 'Planning & Finance',
    rows: [
      {
        group: 'Planning',
        icon: BrainCircuit,
        items: [
          { to: '/forecast', label: 'Forecast', perm: 'PRODUCT_VIEW' },
          { to: '/reorders', label: 'Reorders', badgeKey: 'reorders', perm: 'PRODUCT_VIEW' },
        ],
      },
      // Its own entry, not under Accounting: shops record what they spend without accounting access.
      {
        group: 'Expenses',
        icon: Wallet,
        items: [
          { to: '/expenses', label: 'Expenses', perm: ['EXPENSE_VIEW', 'EXPENSE_RECORD'], end: true },
          { to: '/expenses/regular', label: 'Regular expenses', perm: ['EXPENSE_VIEW', 'EXPENSE_RECORD'] },
          { to: '/expenses/report', label: 'Report', perm: ['EXPENSE_VIEW', 'EXPENSE_RECORD'] },
        ],
      },
      {
        group: 'Accounting',
        icon: Landmark,
        items: [
          { to: '/accounting-health', label: 'Accounting Health', badgeKey: 'accountingAlerts', perm: 'ACCOUNTING_VIEW' },
          { to: '/accounts', label: 'Chart of Accounts', perm: 'ACCOUNTING_VIEW' },
          { to: '/opening-balances', label: 'Opening Balances', perm: 'ACCOUNTING_VIEW' },
          { to: '/journal-entries', label: 'Journal Entries', perm: 'ACCOUNTING_VIEW' },
          { to: '/fixed-assets', label: 'Fixed Assets', perm: 'ACCOUNTING_VIEW' },
          { to: '/cash/reconciliation', label: 'Bank Reconciliation', perm: 'ACCOUNTING_VIEW' },
        ],
      },
    ],
  },
  {
    // Every report has one place: here. Expense report stays under Expenses.
    section: 'Reports',
    rows: [
      { to: '/reports', label: 'All reports', icon: FileBarChart, perm: 'REPORT_VIEW', end: true },
      ...REPORT_MENU.map((g) => ({
        group: g.group,
        icon: REPORT_ICONS[g.group],
        items: g.items.map(([key, label]) => ({ to: reportPath(key), label, perm: g.perm })),
      })),
      {
        group: 'Financial statements',
        icon: Scale,
        items: [
          { to: '/reports/business', label: 'Business Report', perm: 'FINANCIAL_REPORT_VIEW' },
          { to: '/reports/daily-records', label: 'Daily Records', perm: 'FINANCIAL_REPORT_VIEW' },
          { to: '/reports/profit-loss', label: 'Profit & Loss', perm: 'FINANCIAL_REPORT_VIEW' },
          { to: '/reports/balance-sheet', label: 'Balance Sheet', perm: 'FINANCIAL_REPORT_VIEW' },
          { to: '/reports/cash-flow', label: 'Cash Flow', perm: 'FINANCIAL_REPORT_VIEW' },
          { to: '/reports/vat', label: 'VAT Report', perm: 'FINANCIAL_REPORT_VIEW' },
        ],
      },
    ],
  },
  {
    section: 'Admin',
    rows: [
      {
        group: 'Administration',
        icon: ShieldCheck,
        items: [
          { to: '/users', label: 'Users', perm: 'USER_VIEW' },
          { to: '/settings/roles', label: 'Roles & Permissions', perm: 'ROLE_MANAGE' },
          { to: '/anomalies', label: 'Activity Review', perm: 'AUDIT_VIEW' },
          { to: '/audit-log', label: 'Audit Log', perm: 'AUDIT_VIEW' },
        ],
      },
    ],
  },
]

// "+ New" in the header and the ⌘K search. Only actions with their own page.
export const QUICK_ACTIONS = [
  { to: '/sales/new', label: 'New sale', hint: 'Quote or sell to a customer', icon: Receipt, perm: 'SALE_CREATE' },
  { to: '/purchase-orders/new', label: 'New purchase order', hint: 'Order stock from a supplier', icon: PackagePlus, perm: 'PURCHASE_MANAGE' },
  { to: '/expenses?record=1', label: 'Record expense', hint: 'Rent, fuel, salaries, transport…', icon: Wallet, perm: 'EXPENSE_RECORD' },
  { to: '/journal-entries/new', label: 'New journal entry', hint: 'Post a manual entry', icon: BookOpenCheck, perm: 'JOURNAL_POST' },
  { to: '/users/new', label: 'New user', hint: 'Give someone access to Tai', icon: UserPlus, perm: 'USER_MANAGE' },
]

export function matchesPath(item, pathname) {
  if (item.end) return pathname === item.to
  return pathname === item.to || pathname.startsWith(`${item.to}/`)
}

/** The menu filtered to what this user may open; empty groups and sections are dropped. */
export function visibleSections(can) {
  return NAV_SECTIONS.map((s) => ({
    ...s,
    rows: s.rows
      .map((row) => (row.group ? { ...row, items: row.items.filter((i) => !i.perm || can(i.perm)) } : row))
      .filter((row) => (row.group ? row.items.length > 0 : !row.perm || can(row.perm))),
  })).filter((s) => s.rows.length > 0)
}

/** Every page as a flat list: { to, label, group, icon }. */
export function flatPages(sections) {
  return sections.flatMap((s) =>
    s.rows.flatMap((row) =>
      row.group ? row.items.map((i) => ({ ...i, group: row.group, icon: row.icon })) : [{ ...row, group: s.section }]
    )
  )
}

/** Where a path sits in the menu, e.g. { group: 'Inventory', item: { to: '/stock-requests', … } }. */
export function locate(pathname) {
  for (const s of NAV_SECTIONS) {
    for (const row of s.rows) {
      if (row.group) {
        const item = [...row.items].sort((a, b) => b.to.length - a.to.length).find((i) => matchesPath(i, pathname))
        if (item) return { group: row.group, item }
      } else if (matchesPath(row, pathname)) {
        return { group: null, item: row }
      }
    }
  }
  return null
}

export const OPEN_PALETTE_EVENT = 'tai:open-command-palette'
export const openCommandPalette = () => window.dispatchEvent(new Event(OPEN_PALETTE_EVENT))
