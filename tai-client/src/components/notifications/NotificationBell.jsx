import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { AnimatePresence, motion } from 'framer-motion'
import { Bell, BellRing, CheckCheck, Loader2 } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useNotifications } from '../../context/NotificationContext'
import NotificationItem from './NotificationItem'

const desktopSupported = typeof window !== 'undefined' && 'Notification' in window

export default function NotificationBell() {
  const { unreadCount, latestId, open: openNotification, markAllRead } = useNotifications()
  const [open, setOpen] = useState(false)
  const [items, setItems] = useState(null)
  const [desktopPermission, setDesktopPermission] = useState(desktopSupported ? window.Notification.permission : 'denied')
  const wrapper = useRef(null)

  // Load (or reload) the latest few whenever the panel is open and something new arrives.
  useEffect(() => {
    if (!open) return
    let cancelled = false
    axiosClient
      .get('/notifications', { params: { size: 8 } })
      .then((res) => !cancelled && setItems(res.data.data.content))
      .catch(() => !cancelled && setItems([]))
    return () => {
      cancelled = true
    }
  }, [open, latestId])

  useEffect(() => {
    if (!open) return
    const onDown = (e) => wrapper.current && !wrapper.current.contains(e.target) && setOpen(false)
    const onKey = (e) => e.key === 'Escape' && setOpen(false)
    document.addEventListener('mousedown', onDown)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  const handleOpen = (n) => {
    setOpen(false)
    openNotification(n)
  }

  const handleMarkAll = async () => {
    await markAllRead()
    setItems((list) => list?.map((n) => ({ ...n, read: true })) ?? list)
  }

  const enableDesktop = async () => {
    const result = await window.Notification.requestPermission()
    setDesktopPermission(result)
  }

  const label = unreadCount > 0 ? `Notifications, ${unreadCount} unread` : 'Notifications'
  const Icon = unreadCount > 0 ? BellRing : Bell

  return (
    <div ref={wrapper} className="relative">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-label={label}
        aria-expanded={open}
        className="relative rounded-full p-2 text-navy-600 transition-colors hover:bg-navy-50"
      >
        <Icon size={21} />
        {unreadCount > 0 && (
          <span
            key={unreadCount}
            className="animate-tai-scale-in absolute -right-0.5 -top-0.5 flex h-[18px] min-w-[18px] items-center justify-center rounded-full bg-orange-500 px-1 text-[10px] font-bold text-white ring-2 ring-white"
          >
            {unreadCount > 99 ? '99+' : unreadCount}
          </span>
        )}
      </button>

      <AnimatePresence>
        {open && (
          <motion.div
            initial={{ opacity: 0, y: -6, scale: 0.98 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: -4, scale: 0.98 }}
            transition={{ duration: 0.14 }}
            className="fixed inset-x-3 top-[4.5rem] z-50 origin-top-right overflow-hidden rounded-2xl border border-navy-100 bg-white shadow-xl sm:absolute sm:inset-x-auto sm:right-0 sm:top-12 sm:w-[24rem]"
            role="dialog"
            aria-label="Notifications"
          >
            <div className="flex items-center justify-between border-b border-navy-100 px-4 py-3">
              <p className="font-semibold text-navy-800">
                Notifications
                {unreadCount > 0 && <span className="ml-2 rounded-full bg-orange-100 px-2 py-0.5 text-xs font-semibold text-orange-700">{unreadCount} new</span>}
              </p>
              {unreadCount > 0 && (
                <button type="button" onClick={handleMarkAll} className="flex items-center gap-1 text-xs font-medium text-navy-500 hover:text-navy-800">
                  <CheckCheck size={14} /> Mark all read
                </button>
              )}
            </div>

            <div className="max-h-[min(26rem,calc(100vh-12rem))] divide-y divide-navy-100 overflow-y-auto">
              {items === null ? (
                <div className="flex justify-center py-10 text-navy-300">
                  <Loader2 size={20} className="animate-spin" />
                </div>
              ) : items.length === 0 ? (
                <div className="px-6 py-10 text-center">
                  <Bell size={26} className="mx-auto text-navy-200" />
                  <p className="mt-2 text-sm font-medium text-navy-600">You're all caught up</p>
                  <p className="text-xs text-navy-400">Low stock, approvals and orders will show up here.</p>
                </div>
              ) : (
                items.map((n) => <NotificationItem key={n.id} notification={n} onOpen={handleOpen} compact />)
              )}
            </div>

            {desktopSupported && desktopPermission === 'default' && (
              <div className="flex items-center justify-between gap-3 border-t border-navy-100 bg-navy-50/60 px-4 py-2.5">
                <p className="text-xs text-navy-500">Get alerts even when Tai is in another tab.</p>
                <button type="button" onClick={enableDesktop} className="shrink-0 text-xs font-semibold text-orange-600 hover:text-orange-700">
                  Turn on
                </button>
              </div>
            )}

            <Link
              to="/notifications"
              onClick={() => setOpen(false)}
              className="block border-t border-navy-100 py-2.5 text-center text-sm font-medium text-navy-600 transition-colors hover:bg-navy-50"
            >
              View all notifications
            </Link>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  )
}
