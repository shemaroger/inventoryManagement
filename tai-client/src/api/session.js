// Where the signed-in session lives. "Remember me" keeps it in localStorage (survives closing the
// browser); otherwise sessionStorage (gone when the browser is closed). Everything that reads or
// clears the session goes through here so the two stores never disagree.
const TOKEN_KEY = 'tai_token'
const USER_KEY = 'tai_user'

function stores() {
  const list = []
  try {
    list.push(window.localStorage)
  } catch {
    // storage blocked (private mode etc.)
  }
  try {
    list.push(window.sessionStorage)
  } catch {
    // storage blocked
  }
  return list
}

function read(key) {
  for (const store of stores()) {
    const value = store.getItem(key)
    if (value) return value
  }
  return null
}

export function getToken() {
  return read(TOKEN_KEY)
}

export function getStoredUser() {
  const raw = read(USER_KEY)
  try {
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

export function saveSession(token, user, remember) {
  clearSession()
  const store = remember ? window.localStorage : window.sessionStorage
  store.setItem(TOKEN_KEY, token)
  store.setItem(USER_KEY, JSON.stringify(user))
}

// Replaces the stored user details (e.g. refreshed permissions), keeping the token where it is.
export function updateStoredUser(user) {
  for (const store of stores()) {
    if (store.getItem(TOKEN_KEY)) store.setItem(USER_KEY, JSON.stringify(user))
  }
}

export function clearSession() {
  for (const store of stores()) {
    store.removeItem(TOKEN_KEY)
    store.removeItem(USER_KEY)
  }
}
