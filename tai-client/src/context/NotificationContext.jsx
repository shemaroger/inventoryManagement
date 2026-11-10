import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import axiosClient from '../api/axiosClient'
import { useToast } from '../components/ui/ToastProvider'

const NotificationContext = createContext(null)
const POLL_MS = 30_000
const TOAST_TYPE = { CRITICAL: 'error', WARNING: 'warning', SUCCESS: 'success', INFO: 'info' }

// Keeps the unread count fresh (every 30s and whenever the tab regains focus) and announces
// anything new: an in-app toast, plus a desktop notification when the tab is in the background
// and the user has allowed them.
export function NotificationProvider({ children }) {
  const navigate = useNavigate()
  const { showToast } = useToast()
  const [unreadCount, setUnreadCount] = useState(0)
  const [latestId, setLatestId] = useState(0)
  const known = useRef(null) // newest id already announced; null until the first check
  const unavailable = useRef(false) // the server has no notifications endpoint (older backend)

  const open = useCallback(
    (n) => {
      if (!n.read) {
        axiosClient.patch(`/notifications/${n.id}/read`).catch(() => {})
        setUnreadCount((c) => Math.max(0, c - 1))
      }
      if (n.link) navigate(n.link)
    },
    [navigate]
  )

  const announce = useCallback(
    async (afterId) => {
      try {
        const res = await axiosClient.get('/notifications', { params: { unreadOnly: true, size: 5 } })
        const fresh = res.data.data.content.filter((n) => n.id > afterId).reverse()
        fresh.slice(-3).forEach((n) => {
          showToast(n.title, {
            type: TOAST_TYPE[n.severity] ?? 'info',
            duration: n.severity === 'CRITICAL' ? 10000 : 6000,
            action: n.link ? { label: 'View', onClick: () => open(n) } : undefined,
          })
          if (document.hidden && 'Notification' in window && window.Notification.permission === 'granted') {
            const desktop = new window.Notification(n.title, { body: n.message, tag: `tai-${n.id}` })
            desktop.onclick = () => {
              window.focus()
              open(n)
              desktop.close()
            }
          }
        })
      } catch {
        // Announcing is best-effort; the bell still shows the count.
      }
    },
    [open, showToast]
  )

  const refresh = useCallback(async () => {
    if (unavailable.current) return
    try {
      const res = await axiosClient.get('/notifications/summary')
      const { unreadCount: count, latestId: newest } = res.data.data
      setUnreadCount(count)
      setLatestId(newest)
      if (known.current !== null && newest > known.current) announce(known.current)
      known.current = Math.max(known.current ?? 0, newest)
    } catch (error) {
      // A backend without notifications answers 404 — stop asking until the page is reloaded.
      // Anything else (offline, a restart in progress) is retried on the next tick.
      if (error.response?.status === 404) unavailable.current = true
    }
  }, [announce])

  useEffect(() => {
    refresh()
    const timer = setInterval(refresh, POLL_MS)
    const onVisible = () => document.visibilityState === 'visible' && refresh()
    document.addEventListener('visibilitychange', onVisible)
    return () => {
      clearInterval(timer)
      document.removeEventListener('visibilitychange', onVisible)
    }
  }, [refresh])

  const markAllRead = useCallback(async () => {
    await axiosClient.post('/notifications/read-all')
    setUnreadCount(0)
  }, [])

  const value = useMemo(
    () => ({ unreadCount, latestId, refresh, open, markAllRead }),
    [unreadCount, latestId, refresh, open, markAllRead]
  )
  return <NotificationContext.Provider value={value}>{children}</NotificationContext.Provider>
}

export function useNotifications() {
  const ctx = useContext(NotificationContext)
  if (!ctx) throw new Error('useNotifications must be used within a NotificationProvider')
  return ctx
}
