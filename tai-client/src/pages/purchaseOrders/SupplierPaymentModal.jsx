import { useEffect, useState } from 'react'
import Modal from '../../components/ui/Modal'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import Button from '../../components/ui/Button'
import ReceivingAccountSelect from '../sales/ReceivingAccountSelect'
import { accountsFor, useReceivingAccounts } from '../sales/receivingAccounts'
import { todayIso } from '../../utils/dates'

const today = () => todayIso()

// Paying a supplier for goods received on a credit purchase order — from Cash, or from Bank for
// mobile money and bank transfers.
export default function SupplierPaymentModal({ open, onClose, onSubmit, saving, owed }) {
  const accounts = useReceivingAccounts()
  const [form, setForm] = useState({ amount: '', paymentDate: today(), paymentMethod: 'CASH', accountId: '', notes: '' })
  const [errors, setErrors] = useState({})

  useEffect(() => {
    if (open) {
      setForm({ amount: owed > 0 ? String(owed) : '', paymentDate: today(), paymentMethod: 'CASH', accountId: '', notes: '' })
      setErrors({})
    }
  }, [open, owed])

  const set = (field, value) => setForm((f) => ({ ...f, [field]: value, ...(field === 'paymentMethod' ? { accountId: '' } : {}) }))
  const needsAccount = accountsFor(accounts, form.paymentMethod, form.accountId).length > 0

  function submit(e) {
    e.preventDefault()
    const next = {}
    if (!(Number(form.amount) > 0)) next.amount = 'Enter the amount paid'
    if (needsAccount && !form.accountId) next.accountId = form.paymentMethod === 'MOBILE_MONEY' ? 'Choose the number it was paid from' : 'Choose the account it was paid from'
    setErrors(next)
    if (Object.keys(next).length) return
    onSubmit({
      amount: Number(form.amount),
      paymentDate: form.paymentDate,
      paymentMethod: form.paymentMethod,
      accountId: needsAccount ? Number(form.accountId) : null,
      notes: form.notes || null,
    })
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Pay supplier"
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="supplier-payment-form" loading={saving}>
            Record payment
          </Button>
        </>
      }
    >
      <form id="supplier-payment-form" onSubmit={submit} className="space-y-4">
        <Input label="Amount" type="number" step="0.01" min="0" value={form.amount} onChange={(e) => set('amount', e.target.value)} error={errors.amount} />
        <Select label="Paid by" value={form.paymentMethod} onChange={(e) => set('paymentMethod', e.target.value)}>
          <option value="CASH">Cash</option>
          <option value="MOBILE_MONEY">Mobile money</option>
          <option value="BANK_TRANSFER">Bank transfer</option>
        </Select>
        <ReceivingAccountSelect accounts={accounts} method={form.paymentMethod} value={form.accountId} onChange={(v) => set('accountId', v)} error={errors.accountId} paying />
        <Input label="Date" type="date" max={today()} value={form.paymentDate} onChange={(e) => set('paymentDate', e.target.value)} />
        <Input label="Notes" value={form.notes} onChange={(e) => set('notes', e.target.value)} placeholder="Optional" />
        <p className="text-xs text-navy-500">Cash comes out of the Cash account; mobile money and bank transfers out of Bank.</p>
      </form>
    </Modal>
  )
}
