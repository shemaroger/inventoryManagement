import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { AnimatePresence, motion } from 'framer-motion'
import { ChevronDown, ChevronRight, LogOut, Menu, MoreVertical, Plus, Search, Settings } from 'lucide-react'
import { useAuth } from '../../context/AuthContext'
import NotificationBell from '../notifications/NotificationBell'
import { QUICK_ACTIONS, locate, openCommandPalette } from './navigation'

const isMac = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.platform)

function useDismiss(open, setOpen) {
  const ref = useRef(null)
  useEffect(() => {
    if (!open) return
    const onDown = (e) => ref.current && !ref.current.contains(e.target) && setOpen(false)
    const onKey = (e) => e.key === 'Escape' && setOpen(false)
    document.addEventListener('mousedown', onDown)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [open, setOpen])
  return ref
}

function Breadcrumbs({ title }) {
  const { pathname } = useLocation()
  const place = locate(pathname)
  const crumbs = []
  // "Sales › Sales" reads as a stutter — skip the group when the page has the same name.
  if (place?.group && place.group !== place.item.label) crumbs.push({ label: place.group })
  if (place?.item) crumbs.push({ label: place.item.label, to: pathname !== place.item.to ? place.item.to : null })
  if (!place || pathname !== place.item.to) crumbs.push({ label: title })
  const current = crumbs[crumbs.length - 1]

  return (
    <nav aria-label="Breadcrumb" className="min-w-0 flex-1">
      {/* Phones: just where you are. */}
      <p key={current.label} className="animate-tai-fade-in truncate text-base font-semibold text-navy-900 sm:hidden">
        {current.label}
      </p>
      <ol key={pathname} className="animate-tai-fade-in hidden min-w-0 items-center gap-1.5 text-sm sm:flex">
        {crumbs.map((c, i) => {
          const last = i === crumbs.length - 1
          return (
            <li key={`${c.label}-${i}`} className={`flex min-w-0 items-center gap-1.5 ${last ? '' : 'shrink-0'}`}>
              {i > 0 && <ChevronRight size={14} className="shrink-0 text-navy-300" aria-hidden="true" />}
              {c.to ? (
                <Link to={c.to} className="truncate text-navy-500 transition-colors hover:text-navy-900">
                  {c.label}
                </Link>
              ) : (
                <span className={`truncate ${last ? 'font-semibold text-navy-900' : 'text-navy-500'}`} aria-current={last ? 'page' : undefined}>
                  {c.label}
                </span>
              )}
            </li>
          )
        })}
      </ol>
    </nav>
  )
}

function QuickCreate() {
  const { can } = useAuth()
  const navigate = useNavigate()
  const [open, setOpen] = useState(false)
  const ref = useDismiss(open, setOpen)
  const actions = QUICK_ACTIONS.filter((a) => can(a.perm))
  if (actions.length === 0) return null

  return (
    <div ref={ref} className="relative">
      <button
        type="button"
        onClick={() => setOpen((o) => !o)}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label="Create new"
        className="flex h-9 items-center gap-1.5 rounded-full bg-orange-500 px-2.5 text-sm font-semibold text-white shadow-sm transition-all duration-150 hover:bg-orange-600 active:scale-[0.97] sm:px-3.5"
      >
        <Plus size={17} strokeWidth={2.4} />
        <span className="hidden sm:inline">New</span>
        <ChevronDown size={14} className={`hidden transition-transform duration-150 sm:block ${open ? 'rotate-180' : ''}`} />
      </button>
      <AnimatePresence>
        {open && (
          <motion.div
            role="menu"
            initial={{ opacity: 0, y: -6, scale: 0.98 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: -4, scale: 0.98 }}
            transition={{ duration: 0.12 }}
            className="fixed inset-x-3 top-[4.5rem] z-50 origin-top-right overflow-hidden rounded-2xl border border-navy-100 bg-white p-1.5 shadow-xl sm:absolute sm:inset-x-auto sm:right-0 sm:top-11 sm:w-72"
          >
            <p className="px-3 pb-1 pt-2 text-[11px] font-semibold uppercase tracking-wider text-navy-400">Create</p>
            {actions.map((a) => {
              const Icon = a.icon
              return (
                <button
                  key={a.to}
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setOpen(false)
                    navigate(a.to)
                  }}
                  className="flex w-full items-center gap-3 rounded-xl px-3 py-2.5 text-left transition-colors hover:bg-navy-50"
                >
                  <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-orange-50 text-orange-600">
                    <Icon size={16} />
                  </span>
                  <span className="min-w-0">
                    <span className="block text-sm font-medium text-navy-800">{a.label}</span>
                    <span className="block truncate text-xs text-navy-400">{a.hint}</span>
                  </span>
                </button>
              )
            })}
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  )
}

// The signed-in user's card, matching the one at the foot of the sidebar. Phones show just the avatar.
function AccountMenu() {
  const { user, logout } = useAuth()
  const [open, setOpen] = useState(false)
  const ref = useDismiss(open, setOpen)
  const initials = (user?.fullName || '?').split(/\s+/).slice(0, 2).map((w) => w[0]).join('').toUpperCase()
  const roles = (user?.roles || []).map((r) => r.charAt(0) + r.slice(1).toLowerCase()).join(', ')

  return (
    <div ref={ref} className="relative">
      <button
        type="button"
        onClick={() => setOpen((o) => !o)}
        aria-label="Account menu"
        aria-expanded={open}
        className="flex items-center gap-2.5 rounded-full transition-all active:scale-[0.98] md:h-11 md:rounded-xl md:bg-navy-800 md:py-1 md:pl-1.5 md:pr-1.5 md:shadow-sm md:ring-1 md:ring-navy-700 md:hover:bg-navy-700"
      >
        <span className="relative flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-orange-400 to-orange-600 text-xs font-semibold text-white shadow-sm">
          {initials}
          <span className="absolute -bottom-0.5 -right-0.5 h-3 w-3 rounded-full bg-green-500 ring-2 ring-white md:ring-navy-800" aria-hidden="true" />
        </span>
        <span className="hidden min-w-0 max-w-[10rem] text-left md:block">
          <span className="block truncate text-sm font-semibold capitalize leading-tight text-white">{user?.fullName}</span>
          <span className="block truncate text-xs leading-tight text-navy-300">{roles || user?.email}</span>
        </span>
        <MoreVertical size={16} className="hidden shrink-0 text-navy-300 md:block" aria-hidden="true" />
      </button>
      <AnimatePresence>
        {open && (
          <motion.div
            role="menu"
            initial={{ opacity: 0, y: -6, scale: 0.98 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: -4, scale: 0.98 }}
            transition={{ duration: 0.12 }}
            className="absolute right-0 top-12 z-50 w-64 origin-top-right overflow-hidden rounded-2xl border border-navy-100 bg-white shadow-xl"
          >
            <div className="border-b border-navy-100 px-4 py-3">
              <p className="truncate text-sm font-semibold capitalize text-navy-900">{user?.fullName}</p>
              <p className="truncate text-xs text-navy-400">{user?.email}</p>
              {roles && <p className="mt-1.5 inline-block rounded-full bg-navy-50 px-2 py-0.5 text-[11px] font-medium text-navy-600">{roles}</p>}
            </div>
            <div className="p-1.5">
              <Link
                to="/settings/company"
                role="menuitem"
                onClick={() => setOpen(false)}
                className="flex items-center gap-2.5 rounded-xl px-3 py-2 text-sm text-navy-700 hover:bg-navy-50"
              >
                <Settings size={16} className="text-navy-400" /> Settings
              </Link>
              <button
                type="button"
                role="menuitem"
                onClick={logout}
                className="flex w-full items-center gap-2.5 rounded-xl px-3 py-2 text-sm text-red-600 hover:bg-red-50"
              >
                <LogOut size={16} /> Log out
              </button>
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  )
}

export default function Topbar({ title, onMenuClick }) {
  return (
    <header className="relative z-20 flex h-16 shrink-0 items-center gap-2 border-b border-navy-100 bg-white/95 px-3 shadow-[0_1px_2px_rgba(11,28,48,0.04)] backdrop-blur sm:gap-3 sm:px-6">
      <button
        type="button"
        onClick={onMenuClick}
        className="rounded-full p-2 text-navy-600 transition-colors hover:bg-navy-50 lg:hidden"
        aria-label="Open menu"
      >
        <Menu size={22} />
      </button>

      <Breadcrumbs title={title} />

      <button
        type="button"
        onClick={openCommandPalette}
        className="group hidden h-9 w-64 items-center gap-2 rounded-full border border-navy-100 bg-navy-50/60 px-3 text-sm text-navy-400 transition-colors hover:border-navy-200 hover:bg-white xl:flex 2xl:w-72"
        aria-label="Search pages and actions"
      >
        <Search size={16} className="shrink-0" />
        <span className="flex-1 truncate text-left">Search…</span>
        <kbd className="shrink-0 rounded-md border border-navy-200 bg-white px-1.5 py-0.5 text-[10px] font-medium text-navy-400">
          {isMac ? '⌘K' : 'Ctrl K'}
        </kbd>
      </button>
      <button
        type="button"
        onClick={openCommandPalette}
        className="rounded-full p-2 text-navy-600 transition-colors hover:bg-navy-50 xl:hidden"
        aria-label="Search pages and actions"
      >
        <Search size={20} />
      </button>

      <QuickCreate />
      <span className="mx-0.5 hidden h-6 w-px bg-navy-100 sm:block" aria-hidden="true" />
      <NotificationBell />
      <AccountMenu />
    </header>
  )
}
