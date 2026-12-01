// The reports a user opened last on this device, newest first.
const MAX = 6
const keyFor = (userId) => `tai_recent_reports:${userId ?? 'anon'}`

export function recentReports(userId) {
  try {
    return JSON.parse(localStorage.getItem(keyFor(userId)) || '[]')
  } catch {
    return []
  }
}

export function noteReportOpened(userId, reportKey) {
  try {
    const list = [reportKey, ...recentReports(userId).filter((k) => k !== reportKey)].slice(0, MAX)
    localStorage.setItem(keyFor(userId), JSON.stringify(list))
  } catch {
    // Not remembered in private windows.
  }
}
