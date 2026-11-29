import axiosClient from '../../api/axiosClient'

// Receipts attached to expenses: what can be sent, and sending them.
export const RECEIPT_ACCEPT = 'image/jpeg,image/png,image/webp,image/heic,image/heif,application/pdf'
export const MAX_RECEIPT_BYTES = 10 * 1024 * 1024
export const MAX_RECEIPTS = 10

export const fileSize = (bytes) => (bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`)

// Files that can't be sent, with why — checked in the browser before uploading.
export function receiptProblems(files, already = 0) {
  const problems = []
  if (files.length + already > MAX_RECEIPTS) problems.push(`At most ${MAX_RECEIPTS} receipts per expense`)
  files.forEach((f) => {
    if (!RECEIPT_ACCEPT.split(',').includes(f.type)) problems.push(`${f.name}: only photos and PDF files`)
    else if (f.size > MAX_RECEIPT_BYTES) problems.push(`${f.name} is larger than 10 MB`)
  })
  return problems
}

export async function uploadReceipts(expenseId, files) {
  const body = new FormData()
  files.forEach((f) => body.append('files', f))
  // The client sends JSON by default; for a file the browser must set multipart with its boundary.
  const res = await axiosClient.post(`/expenses/${expenseId}/attachments`, body, { headers: { 'Content-Type': 'multipart/form-data' } })
  return res.data.data
}
