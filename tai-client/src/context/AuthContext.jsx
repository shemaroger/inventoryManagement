import { createContext, useContext, useState, useCallback, useEffect } from 'react'
import axiosClient from '../api/axiosClient'
import { getStoredUser, saveSession, clearSession, updateStoredUser } from '../api/session'

const AuthContext = createContext(null)

export function AuthProvider({ children }) {
  const [user, setUser] = useState(() => {
    const parsed = getStoredUser()
    // Sessions saved before permissions existed can't be authorized on the client — make the
    // user sign in once more rather than showing them a menu that doesn't match what they can do.
    if (parsed && !Array.isArray(parsed.permissions)) {
      clearSession()
      return null
    }
    return parsed
  })
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState(null)

  // Permissions are saved at sign-in; refresh them when the app opens and whenever the tab is
  // shown again, so a permission an admin adds or removes takes effect without signing in again.
  const signedIn = Boolean(user)
  useEffect(() => {
    if (!signedIn) return
    let cancelled = false
    const refresh = () =>
      axiosClient
        .get('/auth/session')
        .then((res) => {
          if (cancelled) return
          const { accessToken: _ignored, ...fresh } = res.data.data
          setUser((prev) => {
            if (!prev) return prev
            const next = { ...prev, ...fresh }
            if (JSON.stringify(next) === JSON.stringify(prev)) return prev
            updateStoredUser(next)
            return next
          })
        })
        .catch(() => {})
    refresh()
    const onVisible = () => document.visibilityState === 'visible' && refresh()
    document.addEventListener('visibilitychange', onVisible)
    return () => {
      cancelled = true
      document.removeEventListener('visibilitychange', onVisible)
    }
  }, [signedIn])

  const applySession = useCallback((data, remember) => {
    const { accessToken, ...userData } = data
    saveSession(accessToken, userData, remember)
    setUser(userData)
  }, [])

  // Step 1: verifies credentials and emails a one-time code. Returns the login challenge
  // (no session yet) so the caller can prompt for the code before verifyOtp finishes login.
  const login = useCallback(async (email, password) => {
    setLoading(true)
    setError(null)
    try {
      const res = await axiosClient.post('/auth/login', { email, password })
      return res.data.data
    } catch (err) {
      setError(err.response?.data?.message || 'Login failed')
      return null
    } finally {
      setLoading(false)
    }
  }, [])

  // Step 2: exchanges the emailed code for a real session.
  const verifyOtp = useCallback(async (challengeToken, code, remember = true) => {
    setLoading(true)
    setError(null)
    try {
      const res = await axiosClient.post('/auth/verify-otp', { challengeToken, code })
      applySession(res.data.data, remember)
      return true
    } catch (err) {
      setError(err.response?.data?.message || 'Verification failed')
      return false
    } finally {
      setLoading(false)
    }
  }, [applySession])

  const resendOtp = useCallback(async (challengeToken) => {
    setLoading(true)
    setError(null)
    try {
      const res = await axiosClient.post('/auth/resend-otp', { challengeToken })
      return res.data.data
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to resend code')
      return null
    } finally {
      setLoading(false)
    }
  }, [])

  const logout = useCallback(() => {
    clearSession()
    setUser(null)
  }, [])

  const hasRole = useCallback(
    (role) => user?.roles?.includes(role) ?? false,
    [user]
  )

  // Permission checks mirror the backend's @PreAuthorize codes. `can` accepts one code or several
  // (any of them is enough) — the UI only uses this to hide what the server would refuse anyway.
  const can = useCallback(
    (...codes) => codes.flat().some((code) => user?.permissions?.includes(code)),
    [user]
  )

  return (
    <AuthContext.Provider
      value={{ user, loading, error, login, verifyOtp, resendOtp, logout, hasRole, can }}
    >
      {children}
    </AuthContext.Provider>
  )
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used within an AuthProvider')
  return ctx
}
