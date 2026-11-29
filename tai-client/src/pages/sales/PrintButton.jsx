import { useEffect, useRef, useState } from 'react'
import { ChevronDown, Printer, Check } from 'lucide-react'
import { PRINT_FORMATS, savedPrintFormat, savePrintFormat } from './printFormat'

// "Print quotation (POS 80 mm)" in the paper size used last on this device; the arrow picks
// another size, which is then remembered.
export default function PrintButton({ docName, onPrint, loading }) {
  const [format, setFormat] = useState(savedPrintFormat)
  const [open, setOpen] = useState(false)
  const box = useRef(null)

  useEffect(() => {
    if (!open) return
    const close = (e) => !box.current?.contains(e.target) && setOpen(false)
    const esc = (e) => e.key === 'Escape' && setOpen(false)
    document.addEventListener('mousedown', close)
    document.addEventListener('keydown', esc)
    return () => {
      document.removeEventListener('mousedown', close)
      document.removeEventListener('keydown', esc)
    }
  }, [open])

  function choose(key) {
    setFormat(key)
    savePrintFormat(key)
    setOpen(false)
    onPrint(key)
  }

  const current = PRINT_FORMATS.find((f) => f.key === format)
  const base = 'inline-flex items-center gap-2 bg-navy-100 text-sm font-medium text-navy-700 transition-colors hover:bg-navy-200 disabled:opacity-60'
  return (
    <div ref={box} className="relative inline-flex">
      <button type="button" onClick={() => onPrint(format)} disabled={loading} className={`${base} rounded-l-full py-2 pl-4 pr-3`}>
        <Printer size={14} className={loading ? 'animate-pulse' : undefined} />
        Print {docName}
        <span className="rounded-full bg-white/70 px-1.5 text-[11px] text-navy-500">{current.short}</span>
      </button>
      <button
        type="button"
        onClick={() => setOpen((o) => !o)}
        disabled={loading}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label="Choose the paper size"
        className={`${base} rounded-r-full border-l border-navy-200 py-2 pl-2 pr-3`}
      >
        <ChevronDown size={14} />
      </button>
      {open && (
        <div role="menu" className="absolute right-0 top-full z-30 mt-1 w-52 rounded-md border border-navy-100 bg-white py-1 shadow-lg">
          {PRINT_FORMATS.map((f) => (
            <button
              key={f.key}
              type="button"
              role="menuitem"
              onClick={() => choose(f.key)}
              className="flex w-full items-center justify-between gap-2 px-3 py-2 text-left text-sm text-navy-700 hover:bg-navy-50"
            >
              {f.label}
              {f.key === format && <Check size={14} className="text-orange-500" />}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
