// The paper the user last printed sales documents on, remembered on this device (a shop's till
// computer has a receipt printer; the office one prints A4).
export const PRINT_FORMATS = [
  { key: 'A4', label: 'A4 page', short: 'A4' },
  { key: 'POS80', label: 'POS receipt 80 mm', short: 'POS 80 mm' },
  { key: 'POS58', label: 'POS receipt 58 mm', short: 'POS 58 mm' },
]
const KEY = 'tai_print_format'

export function savedPrintFormat() {
  try {
    const v = localStorage.getItem(KEY)
    return PRINT_FORMATS.some((f) => f.key === v) ? v : 'A4'
  } catch {
    return 'A4'
  }
}

export function savePrintFormat(format) {
  try {
    localStorage.setItem(KEY, format)
  } catch {
    // Private windows: just not remembered.
  }
}
