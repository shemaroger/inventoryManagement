import { useEffect, useState } from 'react'
import { Bell, CheckCheck, Inbox, Mail } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useNotifications } from '../../context/NotificationContext'
import NotificationItem from '../../components/notifications/NotificationItem'
import Tabs from '../../components/ui/Tabs'
import Button from '../../components/ui/Button'
import Skeleton from '../../components/ui/Skeleton'
import { EmptyState, ErrorState } from '../../components/ui/ListStates'
import { TablePagination } from '../../components/ui/Table'

const TABS = [
  { key: 'all', label: 'All', icon: Inbox },
  { key: 'unread', label: 'Unread', icon: Bell },
]

export default function NotificationsPage() {
  const { unreadCount, latestId, open, markAllRead } = useNotifications()
  const [tab, setTab] = useState('all')
  const [page, setPage] = useState(0)
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    let cancelled = false
    axiosClient
      .get('/notifications', { params: { unreadOnly: tab === 'unread', page, size: 20 } })
      .then((res) => {
        if (cancelled) return
        setData(res.data.data)
        setError(null)
      })
      .catch(() => !cancelled && setError('Could not load notifications.'))
    return () => {
      cancelled = true
    }
  }, [tab, page, latestId])

  const switchTab = (key) => {
    setTab(key)
    setPage(0)
    setData(null)
  }

  const handleMarkAll = async () => {
    await markAllRead()
    setData((d) => (d ? { ...d, content: tab === 'unread' ? [] : d.content.map((n) => ({ ...n, read: true })) } : d))
  }

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Notifications</h2>
          <p className="text-navy-400">Restocking alerts, approvals and orders that need your attention.</p>
        </div>
        <Button variant="secondary" onClick={handleMarkAll} disabled={unreadCount === 0} className="self-start sm:self-auto">
          <CheckCheck size={16} /> Mark all read
        </Button>
      </div>

      <Tabs tabs={TABS} value={tab} onChange={switchTab} />

      {error && <ErrorState message={error} />}

      <div className="overflow-hidden rounded-2xl border border-navy-100 bg-white shadow-sm">
        {data === null && !error ? (
          <div className="divide-y divide-navy-100">
            {Array.from({ length: 4 }).map((_, i) => (
              <div key={i} className="flex gap-3 px-5 py-4">
                <Skeleton className="h-8 w-8 rounded-full" />
                <div className="flex-1 space-y-2">
                  <Skeleton className="h-4 w-2/3" />
                  <Skeleton className="h-3 w-full" />
                </div>
              </div>
            ))}
          </div>
        ) : data && data.content.length === 0 ? (
          <EmptyState
            icon={tab === 'unread' ? CheckCheck : Bell}
            title={tab === 'unread' ? "You're all caught up" : 'No notifications yet'}
            description="Tai tells you here — and by email — when stock runs low, a request needs approval, or an order is placed."
          />
        ) : (
          data && (
            <>
              <div className="divide-y divide-navy-100">
                {data.content.map((n) => (
                  <NotificationItem
                    key={n.id}
                    notification={n}
                    onOpen={(item) => {
                      setData((d) => ({ ...d, content: d.content.map((x) => (x.id === item.id ? { ...x, read: true } : x)) }))
                      open(item)
                    }}
                  />
                ))}
              </div>
              {data.totalPages > 1 && <TablePagination page={page} totalPages={data.totalPages} onPageChange={setPage} />}
            </>
          )
        )}
      </div>

      <p className="flex items-center gap-2 text-xs text-navy-400">
        <Mail size={14} /> Each notification is also emailed to you, so you won't miss anything while away from Tai.
      </p>
    </div>
  )
}
