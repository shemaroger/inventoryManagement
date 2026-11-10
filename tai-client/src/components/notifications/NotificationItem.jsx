import { SEVERITY, timeAgo } from './notificationMeta'

// One notification row, shared by the top-bar panel (compact) and the Notifications page.
export default function NotificationItem({ notification: n, onOpen, compact = false }) {
  const meta = SEVERITY[n.severity] ?? SEVERITY.INFO
  const Icon = meta.icon
  return (
    <button
      type="button"
      onClick={() => onOpen(n)}
      className={`group flex w-full items-start gap-3 text-left transition-colors duration-150 hover:bg-navy-50/70 ${
        compact ? 'px-4 py-3' : 'px-4 py-4 sm:px-5'
      } ${n.read ? '' : 'bg-orange-50/40'}`}
    >
      <span className={`mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-full ${meta.tone}`}>
        <Icon size={16} aria-hidden="true" />
      </span>
      <span className="min-w-0 flex-1">
        <span className="flex items-start justify-between gap-2">
          <span className={`text-sm leading-snug ${n.read ? 'font-medium text-navy-700' : 'font-semibold text-navy-900'}`}>{n.title}</span>
          {!n.read && <span className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-orange-500" aria-label="Unread" />}
        </span>
        <span className={`mt-0.5 text-xs leading-relaxed text-navy-500 ${compact ? 'line-clamp-2' : 'block whitespace-pre-line'}`}>
          {n.message}
        </span>
        <span className="mt-1 block text-[11px] text-navy-400">
          {meta.label} · {timeAgo(n.createdAt)}
        </span>
      </span>
    </button>
  )
}
