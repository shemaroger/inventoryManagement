import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import Drawer from '../../components/ui/Drawer'
import Input from '../../components/ui/Input'
import { PAID_BY_LABEL, money } from './expenseFormat'
import ReceiptsSection from './ReceiptsSection'

function Row({ label, children }) {
  return (
    <div className="flex justify-between gap-4 py-2 text-sm">
      <dt className="text-navy-500">{label}</dt>
      <dd className="text-right text-navy-800">{children}</dd>
    </div>
  )
}

// One expense in full, with Void for a mistake (its accounting entry is reversed; it stays listed).
export default function ExpenseDrawer({ expense, onClose, onChanged, canVoid, onReceiptsChanged }) {
  const { can } = useAuth()
  const canSeeJournal = can('ACCOUNTING_VIEW')
  const { showToast } = useToast()
  const [voiding, setVoiding] = useState(false)
  const [reason, setReason] = useState('')
  const [reasonError, setReasonError] = useState(null)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    setVoiding(false)
    setReason('')
    setReasonError(null)
  }, [expense?.id])

  async function confirmVoid() {
    if (!reason.trim()) {
      setReasonError('Say why — it stays on record')
      return
    }
    setSaving(true)
    try {
      const res = await axiosClient.post(`/expenses/${expense.id}/void`, { reason })
      showToast(`${expense.expenseNumber} voided`, { type: 'success' })
      onChanged(res.data.data)
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not void the expense', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  const e = expense
  const voided = e?.status === 'VOIDED'

  return (
    <Drawer
      open={Boolean(e)}
      onClose={onClose}
      title={e ? e.expenseNumber : ''}
      footer={
        e && canVoid && !voided ? (
          voiding ? (
            <div className="w-full space-y-3">
              <Input label="Why is it being voided?" value={reason} onChange={(ev) => setReason(ev.target.value)} error={reasonError} placeholder="e.g. Entered twice" autoFocus />
              <div className="flex justify-end gap-2">
                <Button variant="ghost" onClick={() => setVoiding(false)} disabled={saving}>
                  Keep it
                </Button>
                <Button variant="danger" onClick={confirmVoid} loading={saving}>
                  Void expense
                </Button>
              </div>
            </div>
          ) : (
            <Button variant="secondary" onClick={() => setVoiding(true)}>
              Void — it was a mistake
            </Button>
          )
        ) : null
      }
    >
      {e && (
        <div className="space-y-4">
          <div>
            <p className={`text-2xl font-bold tabular-nums ${voided ? 'text-navy-400 line-through' : 'text-navy-800'}`}>{money(e.amount)}</p>
            <p className="text-navy-600">{e.description}</p>
            {voided && (
              <div className="mt-2 rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">
                <Badge variant="danger">Voided</Badge> {e.voidReason}
                <p className="mt-1 text-xs text-red-600">
                  {e.voidedByName && `By ${e.voidedByName} · `}
                  {e.voidedAt && new Date(e.voidedAt).toLocaleString()}
                </p>
              </div>
            )}
          </div>
          <dl className="divide-y divide-navy-100">
            <Row label="Date">{e.expenseDate}</Row>
            <Row label="Category">{e.categoryName}</Row>
            {e.payee && <Row label="Paid to">{e.payee}</Row>}
            <Row label="Paid by">
              {PAID_BY_LABEL[e.paidMethod]}
              {e.paidAccountLabel && <span className="block text-xs text-navy-500">from {e.paidAccountLabel}</span>}
            </Row>
            {e.reference && <Row label="Receipt / invoice no.">{e.reference}</Row>}
            {Number(e.vatAmount) > 0 && (
              <>
                <Row label="Expense before VAT">{money(e.netAmount)}</Row>
                <Row label="VAT reclaimed">{money(e.vatAmount)}</Row>
              </>
            )}
            {e.notes && <Row label="Notes">{e.notes}</Row>}
            <Row label="Recorded by">
              {e.createdByName || '—'}
              {e.createdAt && <span className="block text-xs text-navy-500">{new Date(e.createdAt).toLocaleString()}</span>}
            </Row>
          </dl>
          <ReceiptsSection key={e.id} expense={e} canEdit={canVoid} onCountChange={onReceiptsChanged} />
          {e.journalEntryId && canSeeJournal && (
            <Link to={`/journal-entries?entry=${e.journalEntryId}`} className="inline-block text-sm font-medium text-orange-600 hover:text-orange-700">
              See the accounting entry →
            </Link>
          )}
        </div>
      )}
    </Drawer>
  )
}
