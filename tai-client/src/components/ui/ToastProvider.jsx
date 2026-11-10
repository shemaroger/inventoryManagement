import { createContext, useCallback, useContext, useState } from 'react'
import { AnimatePresence, motion } from 'framer-motion'
import { AlertTriangle, CheckCircle2, Info, XCircle, X } from 'lucide-react'

const ToastContext = createContext(null)

let nextId = 1

const STYLES = {
  success: { box: 'border-green-200 bg-green-50 text-green-700', icon: CheckCircle2 },
  error: { box: 'border-red-200 bg-red-50 text-red-700', icon: XCircle },
  warning: { box: 'border-orange-200 bg-orange-50 text-orange-800', icon: AlertTriangle },
  info: { box: 'border-navy-200 bg-white text-navy-700', icon: Info },
}

export function ToastProvider({ children }) {
  const [toasts, setToasts] = useState([])

  const dismiss = useCallback((id) => {
    setToasts((prev) => prev.filter((t) => t.id !== id))
  }, [])

  const showToast = useCallback(
    (message, { type = 'success', duration = 4000, action } = {}) => {
      const id = nextId++
      setToasts((prev) => [...prev, { id, message, type, action }])
      if (duration > 0) {
        setTimeout(() => dismiss(id), duration)
      }
      return id
    },
    [dismiss]
  )

  return (
    <ToastContext.Provider value={{ showToast, dismiss }}>
      {children}
      <div
        className="fixed inset-x-4 bottom-[calc(1rem+env(safe-area-inset-bottom))] z-[100] flex flex-col items-end gap-2 sm:inset-x-auto sm:right-4"
        aria-live="polite"
      >
        <AnimatePresence>
          {toasts.map((toast) => {
            const style = STYLES[toast.type] ?? STYLES.success
            const Icon = style.icon
            return (
            <motion.div
              key={toast.id}
              layout
              role="status"
              initial={{ opacity: 0, x: 24, scale: 0.95 }}
              animate={{ opacity: 1, x: 0, scale: 1 }}
              exit={{ opacity: 0, x: 24, scale: 0.95, transition: { duration: 0.15 } }}
              transition={{ type: 'spring', stiffness: 420, damping: 30 }}
              className={`flex w-full max-w-sm items-center gap-2 rounded-md border px-4 py-3 text-sm shadow-md ${style.box}`}
            >
              <Icon size={16} aria-hidden="true" className="shrink-0" />
              <span className="min-w-0 flex-1">{toast.message}</span>
              {toast.action && (
                <button
                  type="button"
                  onClick={() => {
                    toast.action.onClick()
                    dismiss(toast.id)
                  }}
                  className="shrink-0 rounded-full px-2 py-0.5 text-xs font-semibold underline-offset-2 hover:underline"
                >
                  {toast.action.label}
                </button>
              )}
              <button
                onClick={() => dismiss(toast.id)}
                aria-label="Dismiss notification"
                className="ml-2 text-current opacity-70 hover:opacity-100"
              >
                <X size={14} />
              </button>
            </motion.div>
            )
          })}
        </AnimatePresence>
      </div>
    </ToastContext.Provider>
  )
}

export function useToast() {
  const ctx = useContext(ToastContext)
  if (!ctx) throw new Error('useToast must be used within a ToastProvider')
  return ctx
}
