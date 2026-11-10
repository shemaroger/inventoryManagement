import { useEffect, useState } from 'react'
import { RotateCcw } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import Drawer from '../../components/ui/Drawer'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'

// Lines of one journal entry, its reversal links, and — for manual entries and cash expenses —
// the Reverse action.
export default function JournalEntryDrawer({ entryId, onClose, onOpenEntry, onReversed, canPost, sourceVariant }) {
  const [entry, setEntry] = useState(null)
  const [error, setError] = useState(null)
  const [reversing, setReversing] = useState(false)
  const [reason, setReason] = useState('')
  const [reversalDate, setReversalDate] = useState(() => new Date().toISOString().slice(0, 10))
  const [formError, setFormError] = useState(null)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (!entryId) return
    setEntry(null)
    setError(null)
    setReversing(false)
    setReason('')
    setReversalDate(new Date().toISOString().slice(0, 10))
    setFormError(null)
    axiosClient
      .get(`/journal-entries/${entryId}`)
      .then((res) => setEntry(res.data.data))
      .catch((err) => setError(err.response?.data?.message || 'Failed to load entry'))
  }, [entryId])

  async function handleReverse(e) {
    e.preventDefault()
    if (!reason.trim()) {
      setFormError('Say why this entry is being reversed')
      return
    }
    setSaving(true)
    setFormError(null)
    try {
      const res = await axiosClient.post(`/journal-entries/${entryId}/reverse`, { reason: reason.trim(), reversalDate })
      onReversed(res.data.data)
    } catch (err) {
      setFormError(err.response?.data?.message || 'Failed to reverse entry')
    } finally {
      setSaving(false)
    }
  }

  const money = (n) => (Number(n) ? Number(n).toFixed(2) : '')

  return (
    <Drawer open={!!entryId} onClose={onClose} title={entry ? `Journal entry #${entry.id}` : 'Journal entry'}>
      {error && <p className="text-sm text-red-600">{error}</p>}
      {!entry && !error && <div className="h-40 animate-pulse rounded-md bg-navy-100" />}
      {entry && (
        <div className="space-y-4 text-sm">
          <div className="space-y-1">
            <div className="flex flex-wrap items-center gap-2">
              <Badge variant={sourceVariant[entry.sourceType] || 'neutral'}>{entry.sourceType}</Badge>
              <span className="text-navy-500">{entry.entryDate}</span>
            </div>
            <p className="font-medium text-navy-800">{entry.description}</p>
            {entry.reference && <p className="text-navy-500">Ref: {entry.reference}</p>}
            <p className="text-xs text-navy-400">
              Posted by {entry.createdByName || 'the system'} · {new Date(entry.createdAt).toLocaleString()}
            </p>
          </div>

          {entry.reversesEntryId && (
            <p className="rounded-md border border-orange-200 bg-orange-50 px-3 py-2 text-orange-700">
              Reverses{' '}
              <button type="button" onClick={() => onOpenEntry(entry.reversesEntryId)} className="font-medium underline">
                entry #{entry.reversesEntryId}
              </button>
            </p>
          )}
          {entry.reversedByEntryId && (
            <p className="rounded-md border border-orange-200 bg-orange-50 px-3 py-2 text-orange-700">
              Reversed by{' '}
              <button type="button" onClick={() => onOpenEntry(entry.reversedByEntryId)} className="font-medium underline">
                entry #{entry.reversedByEntryId}
              </button>
            </p>
          )}

          <table className="w-full text-left">
            <thead className="text-xs text-navy-500">
              <tr>
                <th className="py-1 font-medium">Account</th>
                <th className="py-1 text-right font-medium">Debit</th>
                <th className="py-1 text-right font-medium">Credit</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-navy-100">
              {entry.lines.map((l) => (
                <tr key={l.id}>
                  <td className="py-1.5 text-navy-700">
                    <span className="font-mono text-xs text-navy-400">{l.accountCode}</span> {l.accountName}
                  </td>
                  <td className="py-1.5 text-right tabular-nums text-navy-800">{money(l.debitAmount)}</td>
                  <td className="py-1.5 text-right tabular-nums text-navy-800">{money(l.creditAmount)}</td>
                </tr>
              ))}
              <tr className="font-medium">
                <td className="py-1.5 text-navy-600">Total</td>
                <td className="py-1.5 text-right tabular-nums text-navy-800">{Number(entry.totalDebit).toFixed(2)}</td>
                <td className="py-1.5 text-right tabular-nums text-navy-800">{Number(entry.totalCredit).toFixed(2)}</td>
              </tr>
            </tbody>
          </table>

          {canPost && entry.reversible && !reversing && (
            <Button variant="ghost" onClick={() => setReversing(true)} className="text-red-600 hover:bg-red-50">
              <RotateCcw size={14} /> Reverse this entry
            </Button>
          )}
          {!entry.reversible && !entry.reversedByEntryId && !entry.reversesEntryId && entry.sourceType !== 'CLOSING' && (
            <p className="text-xs text-navy-400">
              Posted automatically — correct it through its source document (sale, receipt, return or stock adjustment).
            </p>
          )}

          {reversing && (
            <form onSubmit={handleReverse} className="space-y-3 rounded-md border border-navy-100 p-3">
              <p className="text-navy-600">Posts a new entry with every debit and credit swapped. The original stays in the ledger.</p>
              <Input label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={300} placeholder="e.g. Posted to the wrong account" />
              <Input
                label="Reversal date"
                type="date"
                value={reversalDate}
                min={entry.entryDate}
                max={new Date().toISOString().slice(0, 10)}
                onChange={(e) => setReversalDate(e.target.value)}
              />
              {formError && <p className="text-red-600">{formError}</p>}
              <div className="flex justify-end gap-2">
                <Button variant="ghost" type="button" onClick={() => setReversing(false)} disabled={saving}>
                  Cancel
                </Button>
                <Button variant="danger" type="submit" loading={saving}>
                  Reverse entry
                </Button>
              </div>
            </form>
          )}
        </div>
      )}
    </Drawer>
  )
}
