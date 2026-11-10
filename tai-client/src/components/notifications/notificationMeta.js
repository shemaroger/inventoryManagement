import { AlertOctagon, AlertTriangle, CheckCircle2, Info } from 'lucide-react'

export const SEVERITY = {
  CRITICAL: { icon: AlertOctagon, tone: 'bg-red-50 text-red-600', label: 'Urgent' },
  WARNING: { icon: AlertTriangle, tone: 'bg-orange-50 text-orange-600', label: 'Action needed' },
  SUCCESS: { icon: CheckCircle2, tone: 'bg-green-50 text-green-600', label: 'Update' },
  INFO: { icon: Info, tone: 'bg-navy-50 text-navy-500', label: 'Notice' },
}

export function timeAgo(iso) {
  const then = new Date(iso).getTime()
  if (Number.isNaN(then)) return ''
  const seconds = Math.max(0, Math.round((Date.now() - then) / 1000))
  if (seconds < 60) return 'just now'
  const minutes = Math.round(seconds / 60)
  if (minutes < 60) return `${minutes} min ago`
  const hours = Math.round(minutes / 60)
  if (hours < 24) return `${hours} h ago`
  const days = Math.round(hours / 24)
  if (days < 7) return `${days} d ago`
  return new Date(iso).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })
}
