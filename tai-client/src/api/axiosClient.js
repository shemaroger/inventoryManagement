import axios from 'axios'
import { getToken, clearSession } from './session'

const axiosClient = axios.create({
  baseURL: '/api',
  headers: {
    'Content-Type': 'application/json'
  }
})

// Attach the JWT (if we have one) to every outgoing request
axiosClient.interceptors.request.use((config) => {
  const token = getToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

// If the backend ever returns 401 (expired/invalid token), clear it and
// send the user back to login instead of leaving them stuck on a broken page.
// Not for the sign-in calls themselves: there a 401 means "wrong email or password", and
// reloading the login page would wipe that message before anyone could read it.
axiosClient.interceptors.response.use(
  (response) => response,
  (error) => {
    const isAuthCall = error.config?.url?.startsWith('/auth/')
    if (error.response?.status === 401 && !isAuthCall) {
      clearSession()
      window.location.href = '/login'
    }
    return Promise.reject(error)
  }
)

export default axiosClient
