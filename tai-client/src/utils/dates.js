// Dates as the business sees them (Kigali time), as YYYY-MM-DD. Date#toISOString converts to
// UTC first, which in UTC+2 turns the 1st of a month into the last day of the previous one and,
// between midnight and 02:00, "today" into yesterday.
export function isoDate(d) {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

export const todayIso = () => isoDate(new Date())

export function firstOfMonthIso() {
  const d = new Date()
  return isoDate(new Date(d.getFullYear(), d.getMonth(), 1))
}
