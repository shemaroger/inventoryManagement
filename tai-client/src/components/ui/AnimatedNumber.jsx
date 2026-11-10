import { useEffect, useRef, useState } from 'react'
import { animate, useReducedMotion } from 'framer-motion'

// Counts from the previous value to the new one, formatted on every frame.
// Shows the final value straight away for people who prefer reduced motion.
export default function AnimatedNumber({ value, format = (n) => Math.round(n).toLocaleString(), duration = 0.9 }) {
  const target = Number(value ?? 0)
  const reduceMotion = useReducedMotion()
  const [shown, setShown] = useState(0)
  const from = useRef(0)

  useEffect(() => {
    if (reduceMotion) return
    const controls = animate(from.current, target, {
      duration,
      ease: [0.16, 1, 0.3, 1],
      onUpdate: (v) => {
        from.current = v
        setShown(v)
      },
    })
    return () => controls.stop()
  }, [target, duration, reduceMotion])

  return <span className="tabular-nums">{format(reduceMotion ? target : shown)}</span>
}
