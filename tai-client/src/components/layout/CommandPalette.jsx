import { useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { AnimatePresence, motion } from 'framer-motion'
import { ArrowRight, CornerDownLeft, Search } from 'lucide-react'
import { useAuth } from '../../context/AuthContext'
import { OPEN_PALETTE_EVENT, QUICK_ACTIONS, flatPages, visibleSections } from './navigation'

// ⌘K / Ctrl+K from anywhere: jump to any page or start a common task by typing a few letters.
export default function CommandPalette() {
  const { can } = useAuth()
  const navigate = useNavigate()
  const [open, setOpen] = useState(false)
  const [query, setQuery] = useState('')
  const [active, setActive] = useState(0)
  const inputRef = useRef(null)
  const listRef = useRef(null)

  useEffect(() => {
    // Every opening starts from a clean search.
    const show = () => {
      setQuery('')
      setActive(0)
      setOpen(true)
    }
    const onKey = (e) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        setOpen((o) => {
          if (!o) {
            setQuery('')
            setActive(0)
          }
          return !o
        })
      }
    }
    const onOpen = () => show()
    window.addEventListener('keydown', onKey)
    window.addEventListener(OPEN_PALETTE_EVENT, onOpen)
    return () => {
      window.removeEventListener('keydown', onKey)
      window.removeEventListener(OPEN_PALETTE_EVENT, onOpen)
    }
  }, [])

  useEffect(() => {
    if (open) requestAnimationFrame(() => inputRef.current?.focus())
  }, [open])

  const pages = useMemo(() => flatPages(visibleSections(can)), [can])
  const actions = useMemo(() => QUICK_ACTIONS.filter((a) => can(a.perm)), [can])

  const q = query.trim().toLowerCase()
  const results = useMemo(() => {
    const match = (text) => text.toLowerCase().includes(q)
    const a = actions.filter((x) => !q || match(x.label) || match(x.hint)).map((x) => ({ ...x, kind: 'Actions' }))
    const p = pages.filter((x) => !q || match(x.label) || match(x.group ?? '')).map((x) => ({ ...x, kind: 'Pages' }))
    return [...a, ...p]
  }, [actions, pages, q])

  useEffect(() => {
    listRef.current?.querySelector(`[data-index="${active}"]`)?.scrollIntoView({ block: 'nearest' })
  }, [active])

  const go = (item) => {
    setOpen(false)
    navigate(item.to)
  }

  const onKeyDown = (e) => {
    if (e.key === 'ArrowDown') {
      e.preventDefault()
      setActive((i) => Math.min(i + 1, results.length - 1))
    } else if (e.key === 'ArrowUp') {
      e.preventDefault()
      setActive((i) => Math.max(i - 1, 0))
    } else if (e.key === 'Enter' && results[active]) {
      e.preventDefault()
      go(results[active])
    } else if (e.key === 'Escape') {
      setOpen(false)
    }
  }

  return (
    <AnimatePresence>
      {open && (
        <div className="fixed inset-0 z-[60] flex items-start justify-center px-3 pt-[10vh] sm:pt-[14vh]">
          <motion.div
            className="absolute inset-0 bg-navy-900/40 backdrop-blur-[2px]"
            onClick={() => setOpen(false)}
            aria-hidden="true"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.15 }}
          />
          <motion.div
            role="dialog"
            aria-modal="true"
            aria-label="Search Tai"
            className="relative w-full max-w-xl overflow-hidden rounded-2xl bg-white shadow-2xl ring-1 ring-navy-100"
            initial={{ opacity: 0, y: -8, scale: 0.98 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: -6, scale: 0.98 }}
            transition={{ type: 'spring', stiffness: 420, damping: 34 }}
          >
            <div className="flex items-center gap-3 border-b border-navy-100 px-4">
              <Search size={18} className="shrink-0 text-navy-400" aria-hidden="true" />
              <input
                ref={inputRef}
                value={query}
                onChange={(e) => {
                  setQuery(e.target.value)
                  setActive(0)
                }}
                onKeyDown={onKeyDown}
                placeholder="Search pages and actions…"
                aria-label="Search pages and actions"
                className="h-14 w-full bg-transparent text-[15px] text-navy-900 placeholder:text-navy-300 focus:outline-none"
              />
              <kbd className="hidden shrink-0 rounded-md border border-navy-200 px-1.5 py-0.5 text-[10px] font-medium text-navy-400 sm:inline">Esc</kbd>
            </div>

            <div ref={listRef} className="max-h-[min(24rem,60vh)] overflow-y-auto p-2">
              {results.length === 0 ? (
                <p className="px-3 py-10 text-center text-sm text-navy-400">No pages or actions match “{query}”.</p>
              ) : (
                results.map((item, index) => {
                  const Icon = item.icon
                  const showHeading = index === 0 || results[index - 1].kind !== item.kind
                  const selected = index === active
                  return (
                    <div key={`${item.kind}-${item.to}`}>
                      {showHeading && (
                        <p className="px-3 pb-1 pt-3 text-[11px] font-semibold uppercase tracking-wider text-navy-400 first:pt-1">{item.kind}</p>
                      )}
                      <button
                        type="button"
                        data-index={index}
                        onMouseMove={() => setActive(index)}
                        onClick={() => go(item)}
                        className={`flex w-full items-center gap-3 rounded-xl px-3 py-2.5 text-left transition-colors duration-100 ${
                          selected ? 'bg-navy-50' : ''
                        }`}
                      >
                        <span
                          className={`flex h-8 w-8 shrink-0 items-center justify-center rounded-lg ${
                            item.kind === 'Actions' ? 'bg-orange-50 text-orange-600' : 'bg-navy-50 text-navy-500'
                          } ${selected && item.kind === 'Pages' ? 'bg-white ring-1 ring-navy-100' : ''}`}
                        >
                          {Icon && <Icon size={16} />}
                        </span>
                        <span className="min-w-0 flex-1">
                          <span className="block truncate text-sm font-medium text-navy-800">{item.label}</span>
                          <span className="block truncate text-xs text-navy-400">{item.kind === 'Actions' ? item.hint : item.group}</span>
                        </span>
                        {selected ? (
                          <CornerDownLeft size={15} className="shrink-0 text-navy-400" aria-hidden="true" />
                        ) : (
                          <ArrowRight size={15} className="shrink-0 text-navy-200" aria-hidden="true" />
                        )}
                      </button>
                    </div>
                  )
                })
              )}
            </div>

            <div className="hidden items-center gap-4 border-t border-navy-100 bg-navy-50/60 px-4 py-2 text-[11px] text-navy-400 sm:flex">
              <span><kbd className="font-sans font-semibold">↑↓</kbd> to move</span>
              <span><kbd className="font-sans font-semibold">Enter</kbd> to open</span>
              <span className="ml-auto"><kbd className="font-sans font-semibold">⌘K</kbd> anytime</span>
            </div>
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  )
}
