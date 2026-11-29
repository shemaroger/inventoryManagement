// The reports in the side menu, by group. Each opens /reports/r/<key>; what a report shows and
// which filters it has come from the server (GET /reports/catalog).
const SALES = 'REPORT_VIEW'
const MONEY = 'FINANCIAL_REPORT_VIEW'

export const REPORT_MENU = [
  {
    group: 'Sales reports',
    items: [
      ['sales-history', 'Sales history'],
      ['sales-by-day', 'Daily sales'],
      ['items-sold', 'Items sold & best sellers'],
      ['sales-by-category', 'Sales by category'],
      ['sales-by-customer', 'Sales by customer'],
      ['sales-by-seller', 'Salesperson performance'],
      ['sales-by-branch', 'Sales by branch'],
      ['credit-sales', 'Credit sales'],
      ['quotations', 'Open quotations & orders'],
      ['sales-returns', 'Customer returns'],
      ['cancelled-sales', 'Cancelled & reversed sales'],
      ['price-approvals', 'Below-margin approvals'],
    ],
    perm: SALES,
  },
  {
    group: 'Stock & purchase reports',
    items: [
      ['stock-on-hand', 'Stock on hand'],
      ['stock-summary', 'Stock movement summary'],
      ['stock-movements', 'Item movements'],
      ['dead-stock', 'Slow & dead stock'],
      ['turnover', 'Inventory turnover'],
      ['purchases', 'Purchase orders'],
      ['goods-received', 'Goods received'],
      ['purchases-by-supplier', 'Purchases by supplier'],
      ['purchases-by-product', 'Purchases by product'],
    ],
    perm: SALES,
  },
  {
    group: 'Money reports',
    items: [
      ['money-received', 'Money received'],
      ['money-paid', 'Money paid out'],
      ['cash-book', 'Cashbox & accounts'],
      ['debtors', 'Debtors (who owes you)'],
      ['creditors', 'Creditors (who you owe)'],
      ['customer-payments', 'Payments on account'],
      ['supplier-payments', 'Supplier payments'],
    ],
    perm: MONEY,
  },
  {
    group: 'Performance',
    items: [
      ['sales-trend', 'Sales over time'],
      ['sales-comparison', 'Sales: this year vs last'],
      ['purchase-trend', 'Purchases over time'],
      ['purchase-comparison', 'Purchases: this year vs last'],
      ['sales-targets', 'Sales targets'],
    ],
    perm: SALES,
  },
]

export const reportPath = (key) => `/reports/r/${key}`
