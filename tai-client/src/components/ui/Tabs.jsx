import { useEffect, useId, useRef } from 'react'
import { motion, useReducedMotion } from 'framer-motion'

// Underlined tab bar: one row that scrolls sideways on narrow screens, with the orange
// underline sliding to the selected tab and the selected tab kept in view.
export default function Tabs({ tabs, value, onChange, iconSize = 16 }) {
  const layoutId = `tabs-underline-${useId()}`
  const reduceMotion = useReducedMotion()
  const buttons = useRef({})
  const mounted = useRef(false)

  useEffect(() => {
    if (!mounted.current) {
      mounted.current = true
      return
    }
    buttons.current[value]?.scrollIntoView({
      block: 'nearest',
      inline: 'nearest',
      behavior: reduceMotion ? 'auto' : 'smooth',
    })
  }, [value, reduceMotion])

  return (
    <div
      role="tablist"
      className="flex gap-1 overflow-x-auto border-b border-navy-100 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden"
    >
      {tabs.map((tab) => {
        const Icon = tab.icon
        const active = tab.key === value
        return (
          <button
            key={tab.key}
            ref={(el) => {
              buttons.current[tab.key] = el
            }}
            type="button"
            role="tab"
            aria-selected={active}
            onClick={() => onChange(tab.key)}
            className={`relative flex shrink-0 items-center gap-2 whitespace-nowrap px-4 py-2.5 text-sm font-medium transition-colors duration-150 ${
              active ? 'text-orange-600' : 'text-navy-400 hover:text-navy-600'
            }`}
          >
            {Icon && <Icon size={iconSize} aria-hidden="true" />}
            {tab.label}
            {active && (
              <motion.span
                layoutId={layoutId}
                className="absolute inset-x-0 -bottom-px h-0.5 rounded-full bg-orange-500"
                transition={{ type: 'spring', stiffness: 500, damping: 40 }}
              />
            )}
          </button>
        )
      })}
    </div>
  )
}
