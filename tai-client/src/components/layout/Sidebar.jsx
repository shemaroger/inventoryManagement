import { useEffect, useMemo, useRef, useState } from 'react'
import { NavLink, useLocation } from 'react-router-dom'
import { AnimatePresence, motion } from 'framer-motion'
import { Bell, Settings, Search, ChevronDown, MoreVertical, LogOut, PanelLeftClose, PanelLeftOpen, X } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useNotifications } from '../../context/NotificationContext'
import { matchesPath, openCommandPalette, visibleSections } from './navigation'

const RAIL_KEY = 'tai_sidebar_rail'
const OPEN_GROUPS_KEY = 'tai_sidebar_open_groups'
const isMac = typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.platform)

function readStorage(key, fallback) {
  try {
    const raw = localStorage.getItem(key)
    return raw ? JSON.parse(raw) : fallback
  } catch {
    return fallback
  }
}

function initials(name) {
  return (name || '?')
    .split(/\s+/)
    .slice(0, 2)
    .map((w) => w[0])
    .join('')
    .toUpperCase()
}

function CountBadge({ count, urgent = false }) {
  if (!count) return null
  return (
    <span
      className={`ml-auto min-w-5 rounded-full px-1.5 py-0.5 text-center text-[11px] font-semibold leading-none tabular-nums ${
        urgent ? 'bg-orange-500 text-white' : 'bg-white/10 text-navy-100'
      }`}
    >
      {count}
    </span>
  )
}

// Orange marker on the left edge of the current top-level row.
function ActiveMarker() {
  return <span className="absolute -left-4 top-1/2 h-5 w-1 -translate-y-1/2 rounded-r-full bg-orange-500" aria-hidden="true" />
}

export default function Sidebar({ open = false, onClose = () => {} }) {
  const { user, logout, can } = useAuth()
  const location = useLocation()
  const menuRef = useRef(null)

  // Desktop only: icon rail vs full width. The mobile drawer is always full width.
  const [rail, setRail] = useState(() => readStorage(RAIL_KEY, false))
  const [openGroups, setOpenGroups] = useState(() => readStorage(OPEN_GROUPS_KEY, []))
  const [menuOpen, setMenuOpen] = useState(false)
  const [counts, setCounts] = useState({})
  const { unreadCount, latestId } = useNotifications()
  const collapsed = rail && !open

  useEffect(() => {
    axiosClient
      .get('/reorder-suggestions/summary')
      .then((res) => setCounts((c) => ({ ...c, reorders: res.data.data.openCount })))
      .catch(() => {})
    axiosClient
      .get('/stock-requests/summary')
      .then((res) => setCounts((c) => ({ ...c, stockRequests: res.data.data.pendingCount })))
      .catch(() => {})
    // Open accounting problems that need attention (not the info-only ones).
    if (can('ACCOUNTING_VIEW')) {
      axiosClient
        .get('/accounting-health/summary')
        .then((res) => setCounts((c) => ({ ...c, accountingAlerts: res.data.data.critical + res.data.data.warning })))
        .catch(() => {})
    }
    // Re-read whenever a new notification lands — it usually means a request was raised, approved,
    // or the accounting checks found something — and when the user's permissions change.
  }, [latestId, can])

  const sections = useMemo(() => visibleSections(can), [can])

  const activeGroup = sections
    .flatMap((s) => s.rows)
    .find((row) => row.group && row.items.some((i) => matchesPath(i, location.pathname)))?.group

  // Landing on a page opens its group, so the current page is always visible in the menu.
  useEffect(() => {
    if (activeGroup) setOpenGroups((g) => (g.includes(activeGroup) ? g : [...g, activeGroup]))
  }, [activeGroup])

  useEffect(() => {
    try {
      localStorage.setItem(OPEN_GROUPS_KEY, JSON.stringify(openGroups))
      localStorage.setItem(RAIL_KEY, JSON.stringify(rail))
    } catch {
      // storage unavailable — the menu still works, it just won't remember its state
    }
  }, [openGroups, rail])

  useEffect(() => {
    if (!menuOpen) return
    const onClick = (e) => !menuRef.current?.contains(e.target) && setMenuOpen(false)
    document.addEventListener('mousedown', onClick)
    return () => document.removeEventListener('mousedown', onClick)
  }, [menuOpen])

  const toggleGroup = (group) => setOpenGroups((g) => (g.includes(group) ? g.filter((x) => x !== group) : [...g, group]))

  const openFromRail = (group) => {
    setRail(false)
    setOpenGroups((g) => (g.includes(group) ? g : [...g, group]))
  }

  const groupCount = (row) => row.items.reduce((sum, i) => sum + (i.badgeKey ? counts[i.badgeKey] || 0 : 0), 0)
  const roleLabel = (user?.roles || []).map((r) => r.charAt(0) + r.slice(1).toLowerCase()).join(', ')

  const rowBase = 'relative flex w-full items-center gap-3 rounded-lg text-sm font-medium transition-colors duration-150 motion-reduce:transition-none'
  const rowPad = collapsed ? 'justify-center p-2.5' : 'px-3 py-2'
  const idle = 'text-navy-200 hover:bg-white/[0.06] hover:text-white'
  const current = 'bg-white/10 text-white'
  const iconClass = (active) => `shrink-0 transition-colors ${active ? 'text-orange-400' : 'text-navy-300 group-hover:text-white'}`

  return (
    <>
      {/* Backdrop, mobile-only: click to dismiss the drawer */}
      <AnimatePresence>
        {open && (
          <motion.div
            className="fixed inset-0 z-30 bg-black/40 lg:hidden"
            onClick={onClose}
            aria-hidden="true"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.18 }}
          />
        )}
      </AnimatePresence>

      <aside
        className={`fixed inset-y-0 left-0 z-40 flex h-screen flex-shrink-0 -translate-x-full flex-col bg-gradient-to-b from-navy-800 to-navy-900 text-white shadow-xl transition-[transform,width] duration-200 ease-in-out motion-reduce:transition-none lg:static lg:translate-x-0 lg:shadow-none ${
          open ? 'translate-x-0' : ''
        } ${collapsed ? 'w-[76px]' : 'w-72'}`}
        aria-label="Main navigation"
      >
        {/* Brand */}
        <div className={`flex h-16 shrink-0 items-center gap-3 border-b border-white/[0.06] ${collapsed ? 'justify-center px-3' : 'px-5'}`}>
          <span className="flex h-9 w-9 shrink-0 items-center justify-center overflow-hidden rounded-xl bg-white shadow-sm ring-1 ring-white/10">
            <img src="/logo.png" alt="" className="h-8 w-8 object-contain" />
          </span>
          {!collapsed && (
            <div className="min-w-0 flex-1">
              <p className="truncate text-[15px] font-semibold leading-tight tracking-tight">Mapleco</p>
              <p className="truncate text-[11px] font-medium uppercase tracking-[0.12em] text-orange-300/90" title="TAI — Trade, Accounts & Inventory">TAI Inventory</p>
            </div>
          )}
          {!collapsed && (
            <button
              type="button"
              onClick={() => setRail(true)}
              className="hidden rounded-lg p-1.5 text-navy-300 transition-colors hover:bg-white/10 hover:text-white lg:inline-flex"
              aria-label="Collapse sidebar"
              title="Collapse sidebar"
            >
              <PanelLeftClose size={18} />
            </button>
          )}
          <button
            type="button"
            onClick={onClose}
            className="rounded-lg p-1.5 text-navy-300 hover:bg-white/10 hover:text-white lg:hidden"
            aria-label="Close menu"
          >
            <X size={20} />
          </button>
        </div>

        {/* Search: opens the ⌘K palette */}
        <div className={`pt-4 ${collapsed ? 'px-3' : 'px-4'}`}>
          <button
            type="button"
            onClick={openCommandPalette}
            className={`group flex w-full items-center gap-2.5 rounded-lg bg-white/[0.06] text-sm text-navy-300 ring-1 ring-white/10 transition-colors hover:bg-white/10 hover:text-white ${
              collapsed ? 'justify-center p-2.5' : 'px-3 py-2'
            }`}
            aria-label="Search pages and actions"
            title={collapsed ? `Search (${isMac ? '⌘K' : 'Ctrl K'})` : undefined}
          >
            <Search size={16} className="shrink-0" />
            {!collapsed && (
              <>
                <span className="flex-1 text-left">Search</span>
                <kbd className="hidden shrink-0 rounded border border-white/15 px-1.5 text-[10px] text-navy-300 sm:inline">{isMac ? '⌘K' : 'Ctrl K'}</kbd>
              </>
            )}
          </button>
        </div>

        {/* Main navigation */}
        <nav className={`flex-1 overflow-y-auto pb-4 [scrollbar-color:rgba(255,255,255,0.15)_transparent] [scrollbar-width:thin] ${collapsed ? 'px-3' : 'px-4'}`}>
          {sections.map((section, sectionIndex) => (
            <div key={section.section} className={sectionIndex === 0 ? 'pt-4' : 'pt-5'}>
              {collapsed ? (
                sectionIndex > 0 && <div className="mx-auto mb-3 h-px w-6 bg-white/10" aria-hidden="true" />
              ) : (
                <p className="px-3 pb-2 text-[11px] font-semibold uppercase tracking-[0.1em] text-navy-400">{section.section}</p>
              )}
              <div className="space-y-0.5">
                {section.rows.map((row) => {
                  const Icon = row.icon

                  if (!row.group) {
                    return (
                      <NavLink
                        key={row.to}
                        to={row.to}
                        end={row.end}
                        title={collapsed ? row.label : undefined}
                        className={({ isActive }) => `group ${rowBase} ${rowPad} ${isActive ? current : idle}`}
                      >
                        {({ isActive }) => (
                          <>
                            {isActive && !collapsed && <ActiveMarker />}
                            <Icon size={18} className={iconClass(isActive)} />
                            {!collapsed && <span className="truncate">{row.label}</span>}
                          </>
                        )}
                      </NavLink>
                    )
                  }

                  const isOpen = openGroups.includes(row.group)
                  const hasActive = row.group === activeGroup
                  const count = groupCount(row)

                  if (collapsed) {
                    return (
                      <button
                        key={row.group}
                        type="button"
                        onClick={() => openFromRail(row.group)}
                        title={row.group}
                        aria-label={row.group}
                        className={`group ${rowBase} ${rowPad} ${hasActive ? current : idle}`}
                      >
                        <Icon size={18} className={iconClass(hasActive)} />
                        {count > 0 && <span className="absolute right-1.5 top-1.5 h-2 w-2 rounded-full bg-orange-500" aria-hidden="true" />}
                      </button>
                    )
                  }

                  return (
                    <div key={row.group}>
                      <button
                        type="button"
                        onClick={() => toggleGroup(row.group)}
                        aria-expanded={isOpen}
                        className={`group ${rowBase} ${rowPad} ${hasActive ? 'text-white' : idle} ${hasActive && !isOpen ? 'bg-white/10' : 'hover:bg-white/[0.06]'}`}
                      >
                        {hasActive && !isOpen && <ActiveMarker />}
                        <Icon size={18} className={iconClass(hasActive)} />
                        <span className="flex-1 truncate text-left">{row.group}</span>
                        {!isOpen && <CountBadge count={count} />}
                        <ChevronDown
                          size={15}
                          className={`shrink-0 text-navy-400 transition-transform duration-150 motion-reduce:transition-none ${isOpen ? 'rotate-180' : ''}`}
                        />
                      </button>
                      <div
                        className={`grid transition-[grid-template-rows] duration-150 ease-in-out motion-reduce:transition-none ${
                          isOpen ? 'grid-rows-[1fr]' : 'grid-rows-[0fr]'
                        }`}
                      >
                        <div className="overflow-hidden">
                          <ul className="relative my-1 ml-[21px] space-y-0.5 border-l border-white/10 pl-3">
                            {row.items.map((item) => (
                              <li key={item.to}>
                                <NavLink
                                  to={item.to}
                                  end={item.end}
                                  tabIndex={isOpen ? undefined : -1}
                                  className={({ isActive }) =>
                                    `relative flex items-center gap-2 rounded-md px-3 py-1.5 text-[13px] transition-colors duration-150 motion-reduce:transition-none ${
                                      isActive ? 'bg-white/10 font-semibold text-white' : 'text-navy-300 hover:bg-white/[0.06] hover:text-white'
                                    }`
                                  }
                                >
                                  {({ isActive }) => (
                                    <>
                                      {isActive && (
                                        <span className="absolute -left-[13px] top-1 bottom-1 w-0.5 rounded-full bg-orange-500" aria-hidden="true" />
                                      )}
                                      <span className="truncate">{item.label}</span>
                                      <CountBadge count={item.badgeKey ? counts[item.badgeKey] : 0} urgent={item.badgeKey === 'stockRequests'} />
                                    </>
                                  )}
                                </NavLink>
                              </li>
                            ))}
                          </ul>
                        </div>
                      </div>
                    </div>
                  )
                })}
              </div>
            </div>
          ))}
        </nav>

        {/* Secondary links */}
        <div className={`space-y-0.5 border-t border-white/[0.06] py-3 ${collapsed ? 'px-3' : 'px-4'}`}>
          <NavLink
            to="/notifications"
            title={collapsed ? 'Notifications' : undefined}
            className={({ isActive }) => `group ${rowBase} ${rowPad} ${isActive ? current : idle}`}
          >
            {({ isActive }) => (
              <>
                {isActive && !collapsed && <ActiveMarker />}
                <Bell size={18} className={iconClass(isActive)} />
                {!collapsed && <span className="truncate">Notifications</span>}
                {!collapsed && <CountBadge count={unreadCount} urgent />}
                {collapsed && unreadCount > 0 && <span className="absolute right-1.5 top-1.5 h-2 w-2 rounded-full bg-orange-500" aria-hidden="true" />}
              </>
            )}
          </NavLink>
          <NavLink
            to="/settings/company"
            title={collapsed ? 'Settings' : undefined}
            className={({ isActive }) => `group ${rowBase} ${rowPad} ${isActive ? current : idle}`}
          >
            {({ isActive }) => (
              <>
                {isActive && !collapsed && <ActiveMarker />}
                <Settings size={18} className={iconClass(isActive)} />
                {!collapsed && <span className="truncate">Settings</span>}
              </>
            )}
          </NavLink>
          {collapsed && (
            <button
              type="button"
              onClick={() => setRail(false)}
              className={`group ${rowBase} ${rowPad} ${idle} hidden lg:flex`}
              aria-label="Expand sidebar"
              title="Expand sidebar"
            >
              <PanelLeftOpen size={18} className="shrink-0 text-navy-300 group-hover:text-white" />
            </button>
          )}
        </div>

        {/* User */}
        <div className={`relative pb-4 ${collapsed ? 'px-3' : 'px-4'}`} ref={menuRef}>
          <div className={`flex items-center gap-3 rounded-xl ${collapsed ? 'justify-center' : 'bg-white/[0.06] p-2.5 ring-1 ring-white/10'}`}>
            <button
              type="button"
              onClick={() => collapsed && setMenuOpen((o) => !o)}
              className="relative flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-orange-400 to-orange-600 text-sm font-semibold text-white shadow-sm"
              aria-label={collapsed ? 'Account menu' : undefined}
              tabIndex={collapsed ? 0 : -1}
            >
              {initials(user?.fullName)}
              <span className="absolute -bottom-0.5 -right-0.5 h-3 w-3 rounded-full bg-green-500 ring-2 ring-navy-900" aria-hidden="true" />
            </button>
            {!collapsed && (
              <>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-semibold capitalize">{user?.fullName}</p>
                  <p className="truncate text-xs text-navy-300">{roleLabel || user?.email}</p>
                </div>
                <button
                  type="button"
                  onClick={() => setMenuOpen((o) => !o)}
                  className="rounded-lg p-1.5 text-navy-300 hover:bg-white/10 hover:text-white"
                  aria-label="Account menu"
                  aria-expanded={menuOpen}
                >
                  <MoreVertical size={16} />
                </button>
              </>
            )}
          </div>

          <AnimatePresence>
            {menuOpen && (
              <motion.div
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: 6 }}
                transition={{ duration: 0.12 }}
                className={`absolute bottom-full z-50 mb-2 w-60 overflow-hidden rounded-xl bg-white text-navy-800 shadow-xl ring-1 ring-navy-100 ${collapsed ? 'left-3' : 'right-4'}`}
                role="menu"
              >
                <div className="border-b border-navy-100 px-4 py-3">
                  <p className="truncate text-sm font-semibold capitalize">{user?.fullName}</p>
                  <p className="truncate text-xs text-navy-400">{user?.email}</p>
                  {roleLabel && <p className="mt-1.5 inline-block rounded-full bg-navy-50 px-2 py-0.5 text-[11px] font-medium text-navy-600">{roleLabel}</p>}
                </div>
                <button
                  type="button"
                  role="menuitem"
                  onClick={logout}
                  className="flex w-full items-center gap-2 px-4 py-2.5 text-sm text-red-600 hover:bg-red-50"
                >
                  <LogOut size={16} /> Log out
                </button>
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </aside>
    </>
  )
}
