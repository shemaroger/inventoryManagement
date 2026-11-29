import { useEffect, useId, useMemo, useRef, useState } from 'react'
import { ChevronDown } from 'lucide-react'

// A text field with a dropdown of choices: pick one, or type something that isn't listed.
// options: [{ key, label, sub?, group? }]. Typing filters by every word typed. onPick(option)
// runs when a choice is taken; onChange(text) on every keystroke.
export default function Combobox({
  label,
  value,
  onChange,
  onPick,
  options,
  placeholder,
  error,
  emptyText = 'No match — keep typing to use your own',
  maxShown = 60,
  autoFocus,
}) {
  const id = useId()
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState(0)
  const box = useRef(null)
  const list = useRef(null)

  const shown = useMemo(() => {
    const words = (value || '').toLowerCase().split(/\s+/).filter(Boolean)
    const hit = (o) => words.every((w) => `${o.label} ${o.sub ?? ''} ${o.group ?? ''}`.toLowerCase().includes(w))
    // An exact choice already in the box shows the whole list again rather than just itself.
    const exact = options.some((o) => o.label.toLowerCase() === (value || '').trim().toLowerCase())
    return (exact || words.length === 0 ? options : options.filter(hit)).slice(0, maxShown)
  }, [options, value, maxShown])

  useEffect(() => setActive(0), [value, open])

  useEffect(() => {
    if (!open) return
    const close = (e) => !box.current?.contains(e.target) && setOpen(false)
    document.addEventListener('mousedown', close)
    return () => document.removeEventListener('mousedown', close)
  }, [open])

  useEffect(() => {
    list.current?.querySelector(`[data-index="${active}"]`)?.scrollIntoView({ block: 'nearest' })
  }, [active])

  function pick(option) {
    onPick(option)
    setOpen(false)
  }

  function onKeyDown(e) {
    if (e.key === 'ArrowDown') {
      e.preventDefault()
      if (!open) setOpen(true)
      else setActive((a) => Math.min(a + 1, shown.length - 1))
    } else if (e.key === 'ArrowUp') {
      e.preventDefault()
      setActive((a) => Math.max(a - 1, 0))
    } else if (e.key === 'Enter' && open && shown[active]) {
      e.preventDefault()
      pick(shown[active])
    } else if (e.key === 'Escape' && open) {
      e.stopPropagation() // closes the list, not the dialog around it
      setOpen(false)
    } else if (e.key === 'Tab') {
      setOpen(false)
    }
  }

  return (
    <div ref={box} className="relative space-y-1">
      {label && (
        <label htmlFor={id} className="block text-sm font-medium text-navy-700">
          {label}
        </label>
      )}
      <div className="relative">
        <input
          id={id}
          role="combobox"
          aria-expanded={open}
          aria-controls={`${id}-list`}
          aria-autocomplete="list"
          aria-activedescendant={open && shown[active] ? `${id}-opt-${active}` : undefined}
          autoComplete="off"
          autoFocus={autoFocus}
          value={value}
          placeholder={placeholder}
          onChange={(e) => {
            onChange(e.target.value)
            setOpen(true)
          }}
          onFocus={() => setOpen(true)}
          onClick={() => setOpen(true)}
          onKeyDown={onKeyDown}
          className={`w-full rounded-md border bg-white py-2 pl-3 pr-9 text-sm text-navy-800 placeholder:text-navy-300 focus:outline-none focus:ring-2 ${
            error ? 'border-red-400 focus:ring-red-200' : 'border-navy-200 focus:border-orange-400 focus:ring-orange-100'
          }`}
        />
        <button
          type="button"
          tabIndex={-1}
          aria-label={open ? 'Close the list' : 'Show the list'}
          onClick={() => setOpen((o) => !o)}
          className="absolute inset-y-0 right-0 flex items-center px-2.5 text-navy-400 hover:text-navy-700"
        >
          <ChevronDown size={16} className={open ? 'rotate-180 transition-transform' : 'transition-transform'} />
        </button>
      </div>
      {error && <p className="text-xs text-red-600">{error}</p>}
      {open && (
        <ul
          id={`${id}-list`}
          ref={list}
          role="listbox"
          className="absolute left-0 right-0 top-full z-40 mt-1 max-h-72 overflow-y-auto rounded-md border border-navy-100 bg-white py-1 shadow-lg"
        >
          {shown.length === 0 && <li className="px-3 py-2 text-sm text-navy-400">{emptyText}</li>}
          {shown.map((o, i) => {
            const header = o.group && o.group !== shown[i - 1]?.group
            return (
              <li key={o.key} role="presentation">
                {header && <p className="px-3 pb-1 pt-2 text-[11px] font-semibold uppercase tracking-wide text-navy-400">{o.group}</p>}
                <div
                  id={`${id}-opt-${i}`}
                  role="option"
                  aria-selected={i === active}
                  data-index={i}
                  onMouseDown={(e) => e.preventDefault()}
                  onMouseEnter={() => setActive(i)}
                  onClick={() => pick(o)}
                  className={`cursor-pointer px-3 py-1.5 text-sm ${i === active ? 'bg-orange-50 text-navy-900' : 'text-navy-700'}`}
                >
                  <span className="block truncate">{o.label}</span>
                  {o.sub && <span className="block truncate text-xs text-navy-400">{o.sub}</span>}
                </div>
              </li>
            )
          })}
        </ul>
      )}
    </div>
  )
}
