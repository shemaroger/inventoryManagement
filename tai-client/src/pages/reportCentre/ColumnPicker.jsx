import { useEffect, useRef, useState } from 'react'
import { Columns3 } from 'lucide-react'

// Show or hide columns; the choice is saved with the report's view and used in Print/PDF/Excel.
export default function ColumnPicker({ columns, hidden, onChange }) {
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
  const shown = columns.length - hidden.length
  function toggle(key) {
    const next = hidden.includes(key) ? hidden.filter((k) => k !== key) : [...hidden, key]
    if (next.length < columns.length) onChange(next) // at least one column stays
  }
  return (
    <div ref={box} className="relative">
      <button
        type="button"
        onClick={() => setOpen((o) => !o)}
        aria-expanded={open}
        className="inline-flex items-center gap-1.5 rounded-md border border-navy-200 bg-white px-3 py-2 text-sm text-navy-700 hover:bg-navy-50"
      >
        <Columns3 size={15} /> Columns{hidden.length > 0 && ` (${shown} of ${columns.length})`}
      </button>
      {open && (
        <div className="absolute right-0 top-full z-30 mt-1 max-h-80 w-60 overflow-y-auto rounded-md border border-navy-100 bg-white py-1 shadow-lg">
          {columns.map((c) => (
            <label key={c.key} className="flex cursor-pointer items-center gap-2 px-3 py-1.5 text-sm text-navy-700 hover:bg-navy-50">
              <input type="checkbox" checked={!hidden.includes(c.key)} onChange={() => toggle(c.key)} />
              {c.label}
            </label>
          ))}
          {hidden.length > 0 && (
            <button
              type="button"
              onClick={() => onChange([])}
              className="w-full border-t border-navy-100 px-3 py-2 text-left text-sm font-medium text-orange-600 hover:bg-navy-50"
            >
              Show all columns
            </button>
          )}
        </div>
      )}
    </div>
  )
}
