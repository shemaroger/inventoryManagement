// Each report remembers how the user last left it (period, filters, sort), per user and per
// device, so it opens the same way next time. Stored as the page's query string.
const keyFor = (userId, report) => `tai_report_view:${userId ?? 'anon'}:${report}`

export function loadReportView(userId, report) {
  try {
    return localStorage.getItem(keyFor(userId, report)) || ''
  } catch {
    return ''
  }
}

export function saveReportView(userId, report, query) {
  try {
    if (query) localStorage.setItem(keyFor(userId, report), query)
    else localStorage.removeItem(keyFor(userId, report))
  } catch {
    // Private windows: just not remembered.
  }
}
