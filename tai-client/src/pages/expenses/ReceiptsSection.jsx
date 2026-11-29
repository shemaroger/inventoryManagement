import { useEffect, useRef, useState } from 'react'
import { Paperclip, FileText, Image as ImageIcon, Eye, Download, Trash2, Upload } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import { MAX_RECEIPTS, RECEIPT_ACCEPT, fileSize, receiptProblems, uploadReceipts } from './receipts'

// The receipts on one expense: open, download, add more, remove. Files need the login token, so
// they are fetched and shown from a local copy.
export default function ReceiptsSection({ expense, canEdit, onCountChange }) {
  const { showToast } = useToast()
  const [items, setItems] = useState(null)
  const [busy, setBusy] = useState(null) // attachment id or 'upload'
  const input = useRef(null)
  const voided = expense.status === 'VOIDED'

  useEffect(() => {
    let cancelled = false
    setItems(null)
    axiosClient
      .get(`/expenses/${expense.id}/attachments`)
      .then((res) => !cancelled && setItems(res.data.data))
      .catch(() => !cancelled && setItems([]))
    return () => {
      cancelled = true
    }
  }, [expense.id])

  async function fetchFile(a) {
    const res = await axiosClient.get(`/expenses/${expense.id}/attachments/${a.id}`, { responseType: 'blob' })
    return URL.createObjectURL(new Blob([res.data], { type: a.contentType }))
  }

  async function view(a) {
    // Opened first, so the browser doesn't treat it as a pop-up once the file arrives.
    const tab = window.open('', '_blank')
    setBusy(a.id)
    try {
      const url = await fetchFile(a)
      if (tab) tab.location.href = url
      else window.location.assign(url)
      setTimeout(() => URL.revokeObjectURL(url), 60_000)
    } catch {
      tab?.close()
      showToast(`Could not open ${a.fileName}`, { type: 'error' })
    } finally {
      setBusy(null)
    }
  }

  async function download(a) {
    setBusy(a.id)
    try {
      const url = await fetchFile(a)
      const link = document.createElement('a')
      link.href = url
      link.download = a.fileName
      document.body.appendChild(link)
      link.click()
      link.remove()
      setTimeout(() => URL.revokeObjectURL(url), 10_000)
    } catch {
      showToast(`Could not download ${a.fileName}`, { type: 'error' })
    } finally {
      setBusy(null)
    }
  }

  async function remove(a) {
    if (!window.confirm(`Remove ${a.fileName} from ${expense.expenseNumber}?`)) return
    setBusy(a.id)
    try {
      await axiosClient.delete(`/expenses/${expense.id}/attachments/${a.id}`)
      const next = items.filter((x) => x.id !== a.id)
      setItems(next)
      onCountChange?.(next.length)
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not remove the receipt', { type: 'error' })
    } finally {
      setBusy(null)
    }
  }

  async function add(fileList) {
    const files = Array.from(fileList || [])
    if (input.current) input.current.value = ''
    if (files.length === 0) return
    const problems = receiptProblems(files, items?.length ?? 0)
    if (problems.length) {
      showToast(problems.join(' · '), { type: 'error' })
      return
    }
    setBusy('upload')
    try {
      const saved = await uploadReceipts(expense.id, files)
      const next = [...(items ?? []), ...saved]
      setItems(next)
      onCountChange?.(next.length)
      showToast(saved.length === 1 ? 'Receipt attached' : `${saved.length} receipts attached`, { type: 'success' })
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not attach the receipt', { type: 'error' })
    } finally {
      setBusy(null)
    }
  }

  const canAdd = canEdit && !voided && (items?.length ?? 0) < MAX_RECEIPTS

  return (
    <section className="space-y-2">
      <div className="flex items-center justify-between gap-2">
        <h4 className="flex items-center gap-1.5 text-sm font-semibold text-navy-700">
          <Paperclip size={15} className="text-orange-500" /> Receipts {items && items.length > 0 && `(${items.length})`}
        </h4>
        {canAdd && (
          <>
            <input ref={input} type="file" accept={RECEIPT_ACCEPT} multiple className="hidden" onChange={(e) => add(e.target.files)} />
            <Button variant="secondary" onClick={() => input.current?.click()} loading={busy === 'upload'} className="px-3 py-1.5 text-xs">
              <Upload size={14} /> Attach
            </Button>
          </>
        )}
      </div>
      {items === null ? (
        <p className="text-sm text-navy-400">Loading…</p>
      ) : items.length === 0 ? (
        <p className="rounded-md bg-navy-50 px-3 py-2.5 text-sm text-navy-500">
          No receipt attached{canAdd ? ' — attach a photo or PDF of the receipt or invoice.' : '.'}
        </p>
      ) : (
        <ul className="divide-y divide-navy-100 rounded-md border border-navy-100">
          {items.map((a) => {
            const Icon = a.contentType === 'application/pdf' ? FileText : ImageIcon
            return (
              <li key={a.id} className="flex items-center gap-2 px-3 py-2">
                <Icon size={18} className="shrink-0 text-navy-400" aria-hidden="true" />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-medium text-navy-800" title={a.fileName}>
                    {a.fileName}
                  </p>
                  <p className="truncate text-xs text-navy-400">
                    {fileSize(a.sizeBytes)}
                    {a.uploadedByName && ` · ${a.uploadedByName}`} · {new Date(a.uploadedAt).toLocaleDateString()}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => view(a)}
                  disabled={busy !== null}
                  className="rounded p-1.5 text-navy-500 hover:bg-navy-50 hover:text-navy-800"
                  aria-label={`Open ${a.fileName}`}
                >
                  <Eye size={16} />
                </button>
                <button
                  type="button"
                  onClick={() => download(a)}
                  disabled={busy !== null}
                  className="rounded p-1.5 text-navy-500 hover:bg-navy-50 hover:text-navy-800"
                  aria-label={`Download ${a.fileName}`}
                >
                  <Download size={16} />
                </button>
                {canEdit && !voided && (
                  <button
                    type="button"
                    onClick={() => remove(a)}
                    disabled={busy !== null}
                    className="rounded p-1.5 text-red-500 hover:bg-red-50"
                    aria-label={`Remove ${a.fileName}`}
                  >
                    <Trash2 size={16} />
                  </button>
                )}
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}
