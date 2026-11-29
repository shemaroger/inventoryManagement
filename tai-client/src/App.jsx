import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom'
import { MotionConfig } from 'framer-motion'
import { AuthProvider } from './context/AuthContext'
import { ToastProvider } from './components/ui/ToastProvider'
import ProtectedRoute from './routes/ProtectedRoute'
import Layout from './components/layout/Layout'
import Login from './pages/auth/Login'
import Dashboard from './pages/dashboard/Dashboard'
import UsersList from './pages/users/UsersList'
import UserFormPage from './pages/users/UserFormPage'
import UserDetailPage from './pages/users/UserDetailPage'
import CategoriesList from './pages/categories/CategoriesList'
import ProductsList from './pages/products/ProductsList'
import BrandsList from './pages/brands/BrandsList'
import StockPage from './pages/stock/StockPage'
import WarehousesList from './pages/warehouses/WarehousesList'
import SuppliersList from './pages/suppliers/SuppliersList'
import PurchaseOrdersList from './pages/purchaseOrders/PurchaseOrdersList'
import PurchaseOrderFormPage from './pages/purchaseOrders/PurchaseOrderFormPage'
import PurchaseOrderDetailPage from './pages/purchaseOrders/PurchaseOrderDetailPage'
import CustomersList from './pages/customers/CustomersList'
import CustomerStatementPage from './pages/customers/CustomerStatementPage'
import SalesList from './pages/sales/SalesList'
import SaleFormPage from './pages/sales/SaleFormPage'
import SaleDetailPage from './pages/sales/SaleDetailPage'
import ReturnsPage from './pages/returns/ReturnsPage'
import StockRequestsList from './pages/stockRequests/StockRequestsList'
import StockRequestDetailPage from './pages/stockRequests/StockRequestDetailPage'
import AskPage from './pages/ask/AskPage'
import ForecastPage from './pages/forecast/ForecastPage'
import AnomaliesList from './pages/anomalies/AnomaliesList'
import AuditLogList from './pages/audit/AuditLogList'
import CompanyProfilePage from './pages/settings/CompanyProfilePage'
import RolesPermissionsPage from './pages/settings/RolesPermissionsPage'
import OwnerReportPage from './pages/reports/OwnerReportPage'
import ReordersList from './pages/reorders/ReordersList'
import DailyRecordsPage from './pages/reports/DailyRecordsPage'
import AccountsList from './pages/accounts/AccountsList'
import AccountLedgerPage from './pages/accounts/AccountLedgerPage'
import JournalEntriesList from './pages/journalEntries/JournalEntriesList'
import JournalEntryFormPage from './pages/journalEntries/JournalEntryFormPage'
import ExpensesPage from './pages/expenses/ExpensesPage'
import FixedAssetsPage from './pages/fixedAssets/FixedAssetsPage'
import AccountingHealthPage from './pages/accountingHealth/AccountingHealthPage'
import OpeningBalancesPage from './pages/openingBalances/OpeningBalancesPage'
import BankReconciliationPage from './pages/cash/BankReconciliationPage'
import VatReportPage from './pages/vat/VatReportPage'
import ProfitLossPage from './pages/financials/ProfitLossPage'
import CashFlowPage from './pages/financials/CashFlowPage'
import BalanceSheetPage from './pages/financials/BalanceSheetPage'
import ReportsIndexPage from './pages/reportCentre/ReportsIndexPage'
import ReportPage from './pages/reportCentre/ReportPage'
import NotificationsPage from './pages/notifications/NotificationsPage'

export default function App() {
  return (
    // "user" honors the OS-level prefers-reduced-motion setting across every Framer Motion
    // animation in the app (Modal, Toast, page transitions, dashboard cards, etc.) without
    // needing to check it in each component individually.
    <MotionConfig reducedMotion="user">
      <ToastProvider>
      <AuthProvider>
        <BrowserRouter>
          <Routes>
            <Route path="/login" element={<Login />} />

            <Route
              element={
                <ProtectedRoute>
                  <Layout />
                </ProtectedRoute>
              }
            >
              <Route path="/" element={<Dashboard />} />
              <Route path="/notifications" element={<NotificationsPage />} />
              <Route path="/users" element={<ProtectedRoute perm="USER_VIEW"><UsersList /></ProtectedRoute>} />
              <Route path="/users/new" element={<ProtectedRoute perm="USER_MANAGE"><UserFormPage /></ProtectedRoute>} />
              <Route path="/users/:id" element={<ProtectedRoute perm="USER_VIEW"><UserDetailPage /></ProtectedRoute>} />
              <Route path="/users/:id/edit" element={<ProtectedRoute perm="USER_MANAGE"><UserFormPage /></ProtectedRoute>} />
              <Route path="/categories" element={<ProtectedRoute perm="PRODUCT_VIEW"><CategoriesList /></ProtectedRoute>} />
              <Route path="/products" element={<ProtectedRoute perm="PRODUCT_VIEW"><ProductsList /></ProtectedRoute>} />
              <Route path="/brands" element={<ProtectedRoute perm="PRODUCT_VIEW"><BrandsList /></ProtectedRoute>} />
              <Route path="/stock" element={<ProtectedRoute perm="PRODUCT_VIEW"><StockPage /></ProtectedRoute>} />
              <Route path="/warehouses" element={<ProtectedRoute perm="PRODUCT_VIEW"><WarehousesList /></ProtectedRoute>} />
              <Route path="/suppliers" element={<ProtectedRoute perm="PURCHASE_VIEW"><SuppliersList /></ProtectedRoute>} />
              <Route path="/purchase-orders" element={<ProtectedRoute perm="PURCHASE_VIEW"><PurchaseOrdersList /></ProtectedRoute>} />
              <Route path="/purchase-orders/new" element={<ProtectedRoute perm="PURCHASE_MANAGE"><PurchaseOrderFormPage /></ProtectedRoute>} />
              <Route path="/purchase-orders/:id" element={<ProtectedRoute perm="PURCHASE_VIEW"><PurchaseOrderDetailPage /></ProtectedRoute>} />
              <Route path="/customers" element={<ProtectedRoute perm="SALE_VIEW"><CustomersList /></ProtectedRoute>} />
              <Route path="/customers/:id/statement" element={<ProtectedRoute perm="SALE_VIEW"><CustomerStatementPage /></ProtectedRoute>} />
              <Route path="/sales" element={<ProtectedRoute perm="SALE_VIEW"><SalesList /></ProtectedRoute>} />
              <Route path="/sales/new" element={<ProtectedRoute perm="SALE_CREATE"><SaleFormPage /></ProtectedRoute>} />
              <Route path="/sales/:id/edit" element={<ProtectedRoute perm="SALE_CREATE"><SaleFormPage /></ProtectedRoute>} />
              <Route path="/sales/:id" element={<ProtectedRoute perm="SALE_VIEW"><SaleDetailPage /></ProtectedRoute>} />
              <Route path="/returns" element={<ProtectedRoute perm={['SALE_VIEW', 'PURCHASE_VIEW']}><ReturnsPage /></ProtectedRoute>} />
              <Route path="/stock-requests" element={<ProtectedRoute perm={['STOCK_REQUEST_CREATE', 'STOCK_REQUEST_APPROVE', 'PURCHASE_MANAGE']}><StockRequestsList /></ProtectedRoute>} />
              <Route path="/stock-requests/:id" element={<ProtectedRoute perm={['STOCK_REQUEST_CREATE', 'STOCK_REQUEST_APPROVE', 'PURCHASE_MANAGE']}><StockRequestDetailPage /></ProtectedRoute>} />
              <Route path="/ask" element={<ProtectedRoute perm="PRODUCT_VIEW"><AskPage /></ProtectedRoute>} />
              <Route path="/forecast" element={<ProtectedRoute perm="PRODUCT_VIEW"><ForecastPage /></ProtectedRoute>} />
              <Route path="/anomalies" element={<ProtectedRoute perm="AUDIT_VIEW"><AnomaliesList /></ProtectedRoute>} />
              <Route path="/audit-log" element={<ProtectedRoute perm="AUDIT_VIEW"><AuditLogList /></ProtectedRoute>} />
              <Route path="/settings/company" element={<CompanyProfilePage />} />
              <Route path="/settings/roles" element={<ProtectedRoute perm="ROLE_MANAGE"><RolesPermissionsPage /></ProtectedRoute>} />
              <Route path="/reports/business" element={<ProtectedRoute perm="FINANCIAL_REPORT_VIEW"><OwnerReportPage /></ProtectedRoute>} />
              <Route path="/reorders" element={<ProtectedRoute perm="PRODUCT_VIEW"><ReordersList /></ProtectedRoute>} />
              <Route path="/reports/daily-records" element={<ProtectedRoute perm="FINANCIAL_REPORT_VIEW"><DailyRecordsPage /></ProtectedRoute>} />
              <Route path="/accounts" element={<ProtectedRoute perm="ACCOUNTING_VIEW"><AccountsList /></ProtectedRoute>} />
              <Route path="/accounts/:id/ledger" element={<ProtectedRoute perm="ACCOUNTING_VIEW"><AccountLedgerPage /></ProtectedRoute>} />
              <Route path="/journal-entries" element={<ProtectedRoute perm="ACCOUNTING_VIEW"><JournalEntriesList /></ProtectedRoute>} />
              <Route path="/journal-entries/new" element={<ProtectedRoute perm="JOURNAL_POST"><JournalEntryFormPage /></ProtectedRoute>} />
              <Route path="/expenses" element={<ProtectedRoute perm={['EXPENSE_VIEW', 'EXPENSE_RECORD']}><ExpensesPage /></ProtectedRoute>} />
              <Route path="/expenses/:tab" element={<ProtectedRoute perm={['EXPENSE_VIEW', 'EXPENSE_RECORD']}><ExpensesPage /></ProtectedRoute>} />
              <Route path="/fixed-assets" element={<ProtectedRoute perm="ACCOUNTING_VIEW"><FixedAssetsPage /></ProtectedRoute>} />
              <Route path="/accounting-health" element={<ProtectedRoute perm="ACCOUNTING_VIEW"><AccountingHealthPage /></ProtectedRoute>} />
              <Route path="/opening-balances" element={<ProtectedRoute perm="ACCOUNTING_VIEW"><OpeningBalancesPage /></ProtectedRoute>} />
              <Route path="/cash/expenditures" element={<Navigate to="/expenses" replace />} />
              <Route path="/cash/reconciliation" element={<ProtectedRoute perm="ACCOUNTING_VIEW"><BankReconciliationPage /></ProtectedRoute>} />
              <Route path="/reports/vat" element={<ProtectedRoute perm="FINANCIAL_REPORT_VIEW"><VatReportPage /></ProtectedRoute>} />
              <Route path="/reports/profit-loss" element={<ProtectedRoute perm="FINANCIAL_REPORT_VIEW"><ProfitLossPage /></ProtectedRoute>} />
              <Route path="/reports/cash-flow" element={<ProtectedRoute perm="FINANCIAL_REPORT_VIEW"><CashFlowPage /></ProtectedRoute>} />
              <Route path="/reports/balance-sheet" element={<ProtectedRoute perm="FINANCIAL_REPORT_VIEW"><BalanceSheetPage /></ProtectedRoute>} />
              <Route path="/reports" element={<ProtectedRoute perm="REPORT_VIEW"><ReportsIndexPage /></ProtectedRoute>} />
              <Route path="/reports/r/:key" element={<ProtectedRoute perm="REPORT_VIEW"><ReportPage /></ProtectedRoute>} />
              {/* Analytics' reports now live in Reports. */}
              <Route path="/analytics" element={<Navigate to="/reports" replace />} />
            </Route>
          </Routes>
        </BrowserRouter>
      </AuthProvider>
      </ToastProvider>
    </MotionConfig>
  )
}
