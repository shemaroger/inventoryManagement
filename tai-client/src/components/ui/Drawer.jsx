import { AnimatePresence, motion } from 'framer-motion'
import { X } from 'lucide-react'
import useFocusTrap from './useFocusTrap'

export default function Drawer({ open, onClose, title, children, footer }) {
  const containerRef = useFocusTrap(open, onClose)

  return (
    <AnimatePresence>
      {open && (
        <div className="fixed inset-0 z-50 flex justify-end">
          <motion.div
            className="absolute inset-0 bg-navy-900/40"
            onClick={onClose}
            aria-hidden="true"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.18 }}
          />
          <motion.div
            ref={containerRef}
            role="dialog"
            aria-modal="true"
            aria-labelledby="drawer-title"
            className="relative flex h-full w-full max-w-sm flex-col bg-white shadow-lg"
            initial={{ x: '100%' }}
            animate={{ x: 0 }}
            exit={{ x: '100%' }}
            transition={{ type: 'spring', stiffness: 380, damping: 38 }}
          >
            <div className="flex items-center justify-between border-b border-navy-100 px-6 py-4">
              <h3 id="drawer-title" className="text-lg font-semibold text-navy-800">
                {title}
              </h3>
              <button
                onClick={onClose}
                aria-label="Close panel"
                className="rounded-full p-1 text-navy-400 transition-colors hover:bg-navy-50 hover:text-navy-600"
              >
                <X size={18} />
              </button>
            </div>
            <div className="flex-1 overflow-y-auto px-6 py-4">{children}</div>
            {footer && <div className="flex justify-end gap-2 border-t border-navy-100 px-6 py-4">{footer}</div>}
          </motion.div>
        </div>
      )}
    </AnimatePresence>
  )
}
