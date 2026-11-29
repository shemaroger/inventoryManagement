import { useEffect, useState } from 'react'
import { Outlet, useLocation } from 'react-router-dom'
import { AnimatePresence, motion } from 'framer-motion'
import Sidebar from './Sidebar'
import Topbar from './Topbar'
import BottomNav from './BottomNav'
import ErrorBoundary from './ErrorBoundary'
import CommandPalette from './CommandPalette'
import { NotificationProvider } from '../../context/NotificationContext'

const PAGE_TITLES = {
  '/': 'Dashboard',
  '/products': 'Products',
  '/categories': 'Categories',
  '/brands': 'Brands',
  '/warehouses': 'Warehouses',
  '/stock': 'Stock',
  '/stock-requests': 'Stock Requests',
  '/users': 'Users',
  '/users/new': 'New User',
  '/suppliers': 'Suppliers',
  '/purchase-orders': 'Purchase Orders',
  '/purchase-orders/new': 'New Purchase Order',
  '/sales': 'Sales',
  '/sales/new': 'New Sale',
  '/customers': 'Customers',
  '/returns': 'Returns',
  '/ask': 'Ask Tai',
  '/forecast': 'AI Demand Forecast',
  '/anomalies': 'Activity Review',
  '/reorders': 'Reorder Suggestions',
  '/reports': 'Reports',
  '/audit-log': 'Audit Log',
  '/accounts': 'Chart of Accounts',
  '/journal-entries': 'Journal Entries',
  '/journal-entries/new': 'New Journal Entry',
  '/expenses': 'Expenses',
  '/expenses/regular': 'Regular Expenses',
  '/expenses/report': 'Expense Report',
  '/fixed-assets': 'Fixed Assets',
  '/accounting-health': 'Accounting Health',
  '/opening-balances': 'Opening Balances',
  '/cash/reconciliation': 'Bank Reconciliation',
  '/reports/business': 'Business Report',
  '/reports/daily-records': 'Daily Records',
  '/reports/vat': 'VAT Report',
  '/reports/profit-loss': 'Profit & Loss',
  '/reports/balance-sheet': 'Balance Sheet',
  '/reports/cash-flow': 'Cash Flow',
  '/settings/company': 'Company Profile',
  '/settings/roles': 'Roles & Permissions',
  '/notifications': 'Notifications',
}

// Titles for routes with an id in them, tried in order.
const PATTERN_TITLES = [
  [/^\/sales\/\d+\/edit/, 'Edit Sale'],
  [/^\/sales\/\d+/, 'Sale'],
  [/^\/purchase-orders\/\d+/, 'Purchase Order'],
  [/^\/stock-requests\/\d+/, 'Stock Request'],
  [/^\/customers\/\d+\/statement/, 'Customer Statement'],
  [/^\/accounts\/\d+\/ledger/, 'Ledger'],
  [/^\/users\/\d+\/edit/, 'Edit User'],
  [/^\/users\/\d+/, 'User'],
]

function titleFor(pathname) {
  const path = pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname
  if (PAGE_TITLES[path]) return PAGE_TITLES[path]
  return PATTERN_TITLES.find(([re]) => re.test(path))?.[1] ?? 'Tai'
}

export default function Layout() {
  const location = useLocation()
  const title = titleFor(location.pathname)
  const [sidebarOpen, setSidebarOpen] = useState(false)

  // Close the mobile drawer automatically on every navigation so it never
  // stays open after tapping a link.
  useEffect(() => {
    setSidebarOpen(false)
  }, [location.pathname])

  return (
    <NotificationProvider>
      <div className="flex h-screen bg-navy-50">
        <Sidebar open={sidebarOpen} onClose={() => setSidebarOpen(false)} />
        <div className="flex flex-1 flex-col overflow-hidden">
          <Topbar title={title} onMenuClick={() => setSidebarOpen(true)} />
          <main className="flex-1 overflow-y-auto p-4 pb-20 sm:p-6 lg:pb-6">
            <AnimatePresence mode="wait">
              <motion.div
                key={location.pathname}
                className="tai-stagger"
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -4 }}
                transition={{ duration: 0.18, ease: 'easeOut' }}
              >
                <ErrorBoundary resetKey={location.pathname}>
                  <Outlet />
                </ErrorBoundary>
              </motion.div>
            </AnimatePresence>
          </main>
          <BottomNav onMenuClick={() => setSidebarOpen(true)} />
        </div>
      </div>
      <CommandPalette />
    </NotificationProvider>
  )
}
