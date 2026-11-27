import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Loader2, Eye, EyeOff, ArrowLeft, MailCheck, AlertTriangle, Info } from 'lucide-react'
import { useAuth } from '../../context/AuthContext'

// Rotating messages on the brand panel.
const SLIDES = [
  { title: 'Every material, accounted for', text: 'Stock across all your warehouses, always up to date.' },
  { title: 'Sell, invoice, get paid', text: 'Quotations to invoices to payments — in a few clicks.' },
  { title: 'Know what to reorder', text: 'Forecasts and reorder alerts before shelves run empty.' },
]

const CODE_LENGTH = 6
const RESEND_COOLDOWN = 30 // seconds — matches the server's limit

function BrandPanel() {
  const [slide, setSlide] = useState(0)
  useEffect(() => {
    const id = setInterval(() => setSlide((s) => (s + 1) % SLIDES.length), 6000)
    return () => clearInterval(id)
  }, [])

  return (
    <aside className="relative hidden overflow-hidden bg-gradient-to-br from-navy-900 via-navy-800 to-navy-600 lg:flex lg:w-[52%] lg:flex-col">
      <div className="pointer-events-none absolute -right-24 -top-24 h-96 w-96 rounded-full bg-orange-500/25 blur-3xl" aria-hidden="true" />
      <div className="pointer-events-none absolute -bottom-32 -left-20 h-96 w-96 rounded-full bg-navy-400/20 blur-3xl" aria-hidden="true" />

      <div className="relative flex items-center gap-3 px-10 pt-10">
        <span className="flex h-12 w-12 items-center justify-center overflow-hidden rounded-full bg-white shadow-md">
          <img src="/logo.png" alt="" className="h-11 w-11 object-contain" />
        </span>
        <div>
          <p className="text-lg font-semibold text-white">Mapleco S.A.R.L</p>
          <p className="text-xs text-navy-200">TAI · Trade, Accounts &amp; Inventory</p>
        </div>
      </div>

      <div className="relative flex flex-1 items-center justify-center px-10">
        <img src="/background.png" alt="Building materials" className="max-h-[52vh] w-full max-w-xl object-contain drop-shadow-2xl" />
      </div>

      <div className="relative px-10 pb-12">
        <div className="min-h-[96px]" aria-live="polite">
          <h2 className="text-3xl font-bold leading-tight text-white xl:text-4xl">{SLIDES[slide].title}</h2>
          <p className="mt-3 max-w-md text-base text-navy-100">{SLIDES[slide].text}</p>
        </div>
        <div className="mt-6 flex items-center gap-2">
          {SLIDES.map((s, i) => (
            <button
              key={s.title}
              type="button"
              onClick={() => setSlide(i)}
              aria-label={`Show message ${i + 1}`}
              aria-current={i === slide}
              className={`h-1.5 rounded-full transition-all duration-300 motion-reduce:transition-none ${i === slide ? 'w-8 bg-orange-400' : 'w-2.5 bg-white/40 hover:bg-white/70'}`}
            />
          ))}
        </div>
      </div>
    </aside>
  )
}

function Field({ label, children, htmlFor }) {
  return (
    <div className="space-y-1.5">
      <label htmlFor={htmlFor} className="block text-sm font-medium text-navy-700">
        {label}
      </label>
      {children}
    </div>
  )
}

const inputClass =
  'w-full rounded-xl border border-navy-200 bg-white px-4 py-3 text-sm text-navy-900 shadow-sm transition-colors placeholder:text-navy-300 focus:border-orange-500 focus:outline-none focus:ring-2 focus:ring-orange-500/20'

function ErrorBox({ children }) {
  return (
    <div role="alert" className="flex items-start gap-2 rounded-xl border border-red-200 bg-red-50 px-3.5 py-2.5 text-sm text-red-700">
      <AlertTriangle size={16} className="mt-0.5 shrink-0" />
      <span>{children}</span>
    </div>
  )
}

// Six single-digit boxes; typing advances, Backspace goes back, pasting a whole code fills them all.
function CodeInput({ value, onChange, disabled }) {
  const refs = useRef([])
  const digits = Array.from({ length: CODE_LENGTH }, (_, i) => value[i] || '')

  const setAt = (index, digit) => {
    const next = digits.slice()
    next[index] = digit
    onChange(next.join('').slice(0, CODE_LENGTH))
  }

  return (
    <div className="flex justify-between gap-2" role="group" aria-label="Verification code">
      {digits.map((d, i) => (
        <input
          key={i}
          ref={(el) => (refs.current[i] = el)}
          value={d}
          disabled={disabled}
          inputMode="numeric"
          autoComplete={i === 0 ? 'one-time-code' : 'off'}
          maxLength={1}
          autoFocus={i === 0}
          aria-label={`Digit ${i + 1}`}
          onChange={(e) => {
            const digit = e.target.value.replace(/\D/g, '').slice(-1)
            setAt(i, digit)
            if (digit && i < CODE_LENGTH - 1) refs.current[i + 1]?.focus()
          }}
          onKeyDown={(e) => {
            if (e.key === 'Backspace' && !digits[i] && i > 0) refs.current[i - 1]?.focus()
            if (e.key === 'ArrowLeft' && i > 0) refs.current[i - 1]?.focus()
            if (e.key === 'ArrowRight' && i < CODE_LENGTH - 1) refs.current[i + 1]?.focus()
          }}
          onPaste={(e) => {
            const pasted = e.clipboardData.getData('text').replace(/\D/g, '').slice(0, CODE_LENGTH)
            if (!pasted) return
            e.preventDefault()
            onChange(pasted)
            refs.current[Math.min(pasted.length, CODE_LENGTH - 1)]?.focus()
          }}
          className="h-14 w-full min-w-0 rounded-xl border border-navy-200 bg-white text-center text-xl font-semibold text-navy-900 shadow-sm focus:border-orange-500 focus:outline-none focus:ring-2 focus:ring-orange-500/20"
        />
      ))}
    </div>
  )
}

export default function Login() {
  const { login, verifyOtp, resendOtp, loading, error } = useAuth()
  const navigate = useNavigate()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [remember, setRemember] = useState(true)
  const [showForgot, setShowForgot] = useState(false)
  const [challenge, setChallenge] = useState(null)
  const [code, setCode] = useState('')
  const [resent, setResent] = useState(false)
  const [cooldown, setCooldown] = useState(0)

  useEffect(() => {
    if (cooldown <= 0) return
    const id = setTimeout(() => setCooldown((c) => c - 1), 1000)
    return () => clearTimeout(id)
  }, [cooldown])

  const handleLogin = async (e) => {
    e.preventDefault()
    setResent(false)
    const result = await login(email.trim(), password)
    if (result) {
      setChallenge(result)
      setCode('')
      setCooldown(RESEND_COOLDOWN)
    }
  }

  const handleVerify = async (e) => {
    e?.preventDefault()
    if (code.length !== CODE_LENGTH) return
    const success = await verifyOtp(challenge.challengeToken, code, remember)
    if (success) navigate('/')
  }

  const handleResend = async () => {
    setResent(false)
    const result = await resendOtp(challenge.challengeToken)
    if (result) {
      setChallenge(result)
      setCode('')
      setResent(true)
      setCooldown(RESEND_COOLDOWN)
    }
  }

  const backToCredentials = () => {
    setChallenge(null)
    setCode('')
    setResent(false)
  }

  return (
    <div className="flex min-h-screen bg-white">
      <BrandPanel />

      <main className="flex flex-1 flex-col px-6 py-8 sm:px-12">
        {/* Logo for small screens, where the brand panel is hidden */}
        <div className="flex items-center gap-3 lg:hidden">
          <span className="flex h-11 w-11 items-center justify-center overflow-hidden rounded-full bg-white ring-1 ring-navy-100">
            <img src="/logo.png" alt="" className="h-10 w-10 object-contain" />
          </span>
          <p className="font-semibold text-navy-900">Mapleco S.A.R.L</p>
        </div>

        <div className="mx-auto flex w-full max-w-md flex-1 flex-col justify-center py-10">
          {!challenge ? (
            <>
              <h1 className="text-3xl font-bold tracking-tight text-navy-900">Welcome back to TAI</h1>
              <p className="mt-2 text-sm text-navy-500">Sign in to your account to continue.</p>

              <form onSubmit={handleLogin} className="mt-8 space-y-5" noValidate={false}>
                <Field label="Email" htmlFor="login-email">
                  <input
                    id="login-email"
                    type="email"
                    required
                    autoFocus
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="you@mapleco.rw"
                    autoComplete="username"
                    className={inputClass}
                  />
                </Field>

                <Field label="Password" htmlFor="login-password">
                  <div className="relative">
                    <input
                      id="login-password"
                      type={showPassword ? 'text' : 'password'}
                      required
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder="Enter your password"
                      autoComplete="current-password"
                      className={`${inputClass} pr-12`}
                    />
                    <button
                      type="button"
                      onClick={() => setShowPassword((v) => !v)}
                      className="absolute inset-y-0 right-0 flex w-12 items-center justify-center rounded-r-xl text-navy-400 hover:text-navy-700"
                      aria-label={showPassword ? 'Hide password' : 'Show password'}
                    >
                      {showPassword ? <EyeOff size={18} /> : <Eye size={18} />}
                    </button>
                  </div>
                </Field>

                <div className="flex items-center justify-between text-sm">
                  <label className="flex cursor-pointer items-center gap-2 text-navy-600">
                    <input
                      type="checkbox"
                      checked={remember}
                      onChange={(e) => setRemember(e.target.checked)}
                      className="h-4 w-4 rounded border-navy-300 accent-orange-500 focus:ring-orange-500"
                    />
                    Remember me
                  </label>
                  <button type="button" onClick={() => setShowForgot((v) => !v)} className="font-medium text-orange-600 hover:text-orange-700">
                    Forgot password?
                  </button>
                </div>

                {showForgot && (
                  <p className="flex items-start gap-2 rounded-xl bg-navy-50 px-3.5 py-2.5 text-sm text-navy-600">
                    <Info size={16} className="mt-0.5 shrink-0 text-navy-400" />
                    Passwords are reset by an administrator. Ask them to set a new one for you from the Users page.
                  </p>
                )}

                {error && <ErrorBox>{error}</ErrorBox>}

                <button
                  type="submit"
                  disabled={loading}
                  className="flex w-full items-center justify-center gap-2 rounded-xl bg-navy-900 px-4 py-3 text-sm font-semibold text-white shadow-sm transition-colors hover:bg-navy-700 disabled:opacity-60"
                >
                  {loading && <Loader2 size={16} className="animate-spin" />}
                  Sign in
                </button>
              </form>

              <div className="mt-8 flex items-center gap-3 text-xs text-navy-400">
                <span className="h-px flex-1 bg-navy-100" />
                Protected with a one-time email code
                <span className="h-px flex-1 bg-navy-100" />
              </div>
              <p className="mt-6 text-center text-sm text-navy-500">
                Don't have an account? <span className="font-medium text-navy-700">Ask your administrator.</span>
              </p>
            </>
          ) : (
            <>
              <span className="flex h-12 w-12 items-center justify-center rounded-2xl bg-orange-50 text-orange-600">
                <MailCheck size={24} />
              </span>
              <h1 className="mt-5 text-3xl font-bold tracking-tight text-navy-900">Check your email</h1>
              {challenge.emailSent ? (
                <p className="mt-2 text-sm text-navy-500">
                  We sent a 6-digit code to <span className="font-medium text-navy-800">{challenge.maskedEmail}</span>. It expires in{' '}
                  {Math.round(challenge.expiresInSeconds / 60)} minutes.
                </p>
              ) : (
                <div className="mt-3">
                  <ErrorBox>
                    We couldn't send the code to {challenge.maskedEmail} just now. Wait a moment, then press <strong>Resend code</strong>.
                  </ErrorBox>
                </div>
              )}

              <form onSubmit={handleVerify} className="mt-8 space-y-5">
                <CodeInput value={code} onChange={setCode} disabled={loading} />

                {challenge.debugCode && (
                  <p className="text-center text-xs text-navy-400">
                    Development mode — your code is <span className="font-mono font-semibold text-navy-700">{challenge.debugCode}</span>
                  </p>
                )}
                {error && <ErrorBox>{error}</ErrorBox>}
                {resent && !error && challenge.emailSent && (
                  <p className="rounded-xl bg-navy-50 px-3.5 py-2.5 text-sm text-navy-600">A new code is on its way.</p>
                )}

                <button
                  type="submit"
                  disabled={loading || code.length !== CODE_LENGTH}
                  className="flex w-full items-center justify-center gap-2 rounded-xl bg-navy-900 px-4 py-3 text-sm font-semibold text-white shadow-sm transition-colors hover:bg-navy-700 disabled:opacity-50"
                >
                  {loading && <Loader2 size={16} className="animate-spin" />}
                  Verify and sign in
                </button>
              </form>

              <div className="mt-6 flex items-center justify-between text-sm">
                <button type="button" onClick={backToCredentials} className="flex items-center gap-1 text-navy-500 hover:text-navy-800">
                  <ArrowLeft size={14} /> Use a different account
                </button>
                <button
                  type="button"
                  onClick={handleResend}
                  disabled={loading || cooldown > 0}
                  className="font-medium text-orange-600 hover:text-orange-700 disabled:cursor-not-allowed disabled:text-navy-300"
                >
                  {cooldown > 0 ? `Resend code in ${cooldown}s` : 'Resend code'}
                </button>
              </div>
            </>
          )}
        </div>

        <p className="text-center text-xs text-navy-400">© {new Date().getFullYear()} Mapleco S.A.R.L · Building materials for a stronger tomorrow</p>
      </main>
    </div>
  )
}
