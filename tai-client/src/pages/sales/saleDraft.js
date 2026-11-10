// Unsaved sale forms are kept in this browser as drafts, so leaving the page and coming back
// picks up where you left off. One draft per user for a new quotation, one per sale being edited.
// Storage can be unavailable (private mode), so every access is guarded.
export const saleDraftKey = (userId, saleId) => `tai.saleDraft.${userId ?? 'me'}.${saleId ?? 'new'}`

export function readDraft(key) {
  try {
    const raw = localStorage.getItem(key)
    return raw ? JSON.parse(raw) : null
  } catch {
    return null
  }
}

export function writeDraft(key, value) {
  try {
    if (value) localStorage.setItem(key, JSON.stringify(value))
    else localStorage.removeItem(key)
  } catch {
    /* storage unavailable — the form still works, just without a draft */
  }
}
