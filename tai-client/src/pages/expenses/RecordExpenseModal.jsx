import { useEffect, useState } from 'react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Modal from '../../components/ui/Modal'
import Select from '../../components/ui/Select'
import ReceivingAccountSelect from '../sales/ReceivingAccountSelect'
import { accountsFor, useReceivingAccounts } from '../sales/receivingAccounts'
import { money, today, vatIn } from './expenseFormat'

const emptyForm = () => ({
  expenseDate: today(),
  categoryId: '',
  description: '',
  payee: '',
  amount: '',
  hasVat: false,
  vatAmount: '',
  paidMethod: 'CASH',
  paidAccountId: '',
  reference: '',
  notes: '',
})

export default function RecordExpenseModal({ open, onClose, onSaved, categories }) {
  const { showToast } = useToast()
  const accounts = useReceivingAccounts()
  const [form, setForm] = useState(emptyForm)
  const [errors, setErrors] = useState({})
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (open) {
      setForm(emptyForm())
      setErrors({})
    }
  }, [open])

  function update(field, value) {
    setForm((f) => {
      const next = { ...f, [field]: value }
      // Keep the VAT in step with the amount until someone types their own.
      if ((field === 'amount' || field === 'hasVat') && next.hasVat && (f.vatAmount === '' || Number(f.vatAmount) === vatIn(f.amount))) {
        next.vatAmount = next.amount ? String(vatIn(next.amount)) : ''
      }
      if (field === 'paidMethod') next.paidAccountId = ''
      return next
    })
  }

  const needsAccount = accountsFor(accounts, form.paidMethod, form.paidAccountId).length > 0

  function validate() {
    const next = {}
    if (!form.expenseDate) next.expenseDate = 'Required'
    else if (form.expenseDate > today()) next.expenseDate = "Can't be in the future"
    if (!form.categoryId) next.categoryId = 'Choose what it was for'
    if (!form.description.trim()) next.description = 'Required'
    if (!(Number(form.amount) > 0)) next.amount = 'Enter the amount paid'
    if (form.hasVat && !(Number(form.vatAmount) >= 0 && Number(form.vatAmount) < Number(form.amount))) {
      next.vatAmount = 'Must be less than the amount paid'
    }
    if (needsAccount && !form.paidAccountId) {
      next.paidAccountId = form.paidMethod === 'MOBILE_MONEY' ? 'Choose the number it was paid from' : 'Choose the account it was paid from'
    }
    setErrors(next)
    return Object.keys(next).length === 0
  }

  async function save(addAnother) {
    if (!validate()) return
    setSaving(true)
    try {
      const res = await axiosClient.post('/expenses', {
        expenseDate: form.expenseDate,
        categoryId: Number(form.categoryId),
        description: form.description,
        payee: form.payee || null,
        amount: Number(form.amount),
        vatAmount: form.hasVat ? Number(form.vatAmount) || 0 : 0,
        paidMethod: form.paidMethod,
        paidAccountId: needsAccount ? Number(form.paidAccountId) : null,
        reference: form.reference || null,
        notes: form.notes || null,
      })
      showToast(`${res.data.data.expenseNumber} recorded`, { type: 'success' })
      onSaved(res.data.data)
      if (addAnother) {
        // Same day and payment method, fresh everything else — for entering a pile of receipts.
        setForm((f) => ({ ...emptyForm(), expenseDate: f.expenseDate, paidMethod: f.paidMethod, paidAccountId: f.paidAccountId }))
        setErrors({})
      } else {
        onClose()
      }
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not record the expense', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  const net = Number(form.amount || 0) - (form.hasVat ? Number(form.vatAmount || 0) : 0)

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title="Record expense"
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button variant="secondary" onClick={() => save(true)} disabled={saving}>
            Save and add another
          </Button>
          <Button type="submit" form="expense-form" loading={saving}>
            Save
          </Button>
        </>
      }
    >
      <form
        id="expense-form"
        onSubmit={(e) => {
          e.preventDefault()
          save(false)
        }}
        className="space-y-4"
      >
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Input label="Date" type="date" max={today()} value={form.expenseDate} onChange={(e) => update('expenseDate', e.target.value)} error={errors.expenseDate} />
          <Select label="Category" value={form.categoryId} onChange={(e) => update('categoryId', e.target.value)} error={errors.categoryId}>
            <option value="">Choose…</option>
            {categories.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </Select>
        </div>
        <Input
          label="What was it for?"
          value={form.description}
          onChange={(e) => update('description', e.target.value)}
          placeholder="e.g. Fuel for the delivery truck"
          error={errors.description}
        />
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Input label="Paid to" value={form.payee} onChange={(e) => update('payee', e.target.value)} placeholder="Optional — e.g. SP Remera, landlord" />
          <Input label="Receipt / invoice no." value={form.reference} onChange={(e) => update('reference', e.target.value)} placeholder="Optional" />
        </div>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Input
            label="Amount paid"
            type="number"
            step="0.01"
            min="0"
            value={form.amount}
            onChange={(e) => update('amount', e.target.value)}
            error={errors.amount}
            placeholder="0.00"
          />
          <div className="space-y-2 sm:pt-7">
            <label className="flex items-center gap-2 text-sm text-navy-700">
              <input type="checkbox" checked={form.hasVat} onChange={(e) => update('hasVat', e.target.checked)} />
              VAT invoice (EBM) — claim the 18% back
            </label>
          </div>
        </div>
        {form.hasVat && (
          <div className="grid grid-cols-1 gap-4 rounded-md bg-navy-50 p-3 sm:grid-cols-2">
            <Input
              label="VAT included"
              type="number"
              step="0.01"
              min="0"
              value={form.vatAmount}
              onChange={(e) => update('vatAmount', e.target.value)}
              error={errors.vatAmount}
            />
            <p className="self-end pb-2 text-xs text-navy-500">
              Expense <span className="font-semibold tabular-nums text-navy-800">{money(net)}</span> + VAT reclaimed{' '}
              <span className="tabular-nums">{money(form.vatAmount)}</span>
            </p>
          </div>
        )}

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Select label="Paid by" value={form.paidMethod} onChange={(e) => update('paidMethod', e.target.value)}>
            <option value="CASH">Cash</option>
            <option value="MOBILE_MONEY">Mobile money</option>
            <option value="BANK_TRANSFER">Bank transfer</option>
          </Select>
          <ReceivingAccountSelect
            accounts={accounts}
            method={form.paidMethod}
            value={form.paidAccountId}
            onChange={(v) => update('paidAccountId', v)}
            error={errors.paidAccountId}
            paying
          />
        </div>
        <Input label="Notes" value={form.notes} onChange={(e) => update('notes', e.target.value)} placeholder="Optional" />
        <p className="text-xs text-navy-500">
          Cash comes out of the Cash account; mobile money and bank transfers out of Bank.
        </p>
      </form>
    </Modal>
  )
}
