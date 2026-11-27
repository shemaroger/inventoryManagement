import { useEffect, useState } from 'react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Modal from '../../components/ui/Modal'
import Select from '../../components/ui/Select'
import ReceivingAccountSelect from '../sales/ReceivingAccountSelect'
import { accountsFor, useReceivingAccounts } from '../sales/receivingAccounts'
import { today } from './expenseFormat'

const DAYS = [
  [1, 'Mon'],
  [2, 'Tue'],
  [3, 'Wed'],
  [4, 'Thu'],
  [5, 'Fri'],
  [6, 'Sat'],
  [7, 'Sun'],
]

const emptyForm = () => ({
  name: '',
  categoryId: '',
  payee: '',
  amount: '',
  variableAmount: false,
  hasVat: false,
  frequency: 'MONTHLY',
  weekdays: [1, 2, 3, 4, 5, 6],
  startDate: today(),
  endDate: '',
  paidMethod: 'CASH',
  paidAccountId: '',
  notes: '',
  active: true,
})

function fromExisting(r) {
  return {
    ...emptyForm(),
    ...r,
    categoryId: String(r.categoryId),
    amount: String(Number(r.amount)),
    weekdays: r.weekdays?.length ? r.weekdays : [1, 2, 3, 4, 5, 6],
    endDate: r.endDate || '',
    paidAccountId: r.paidAccountId ? String(r.paidAccountId) : '',
    payee: r.payee || '',
    notes: r.notes || '',
  }
}

const ordinal = (n) => (n >= 11 && n <= 13 ? `${n}th` : `${n}${{ 1: 'st', 2: 'nd', 3: 'rd' }[n % 10] || 'th'}`)

// What the schedule means, in words, from the chosen start date.
function scheduleHint(form) {
  if (!form.startDate) return ''
  const d = new Date(`${form.startDate}T00:00:00`)
  switch (form.frequency) {
    case 'DAILY':
      return 'Due on each ticked day.'
    case 'WEEKLY':
      return `Due every ${d.toLocaleDateString('en-GB', { weekday: 'long' })}.`
    case 'MONTHLY':
      return `Due on the ${ordinal(d.getDate())} of every month${d.getDate() > 28 ? ' (the last day in shorter months)' : ''}.`
    default:
      return `Due every year on ${d.toLocaleDateString('en-GB', { day: 'numeric', month: 'long' })}.`
  }
}

export default function RecurringExpenseModal({ open, existing, onClose, onSaved, categories }) {
  const { showToast } = useToast()
  const accounts = useReceivingAccounts()
  const [form, setForm] = useState(emptyForm)
  const [errors, setErrors] = useState({})
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (!open) return
    setForm(existing ? fromExisting(existing) : emptyForm())
    setErrors({})
  }, [open, existing])

  const set = (field, value) => setForm((f) => ({ ...f, [field]: value, ...(field === 'paidMethod' ? { paidAccountId: '' } : {}) }))
  const toggleDay = (d) => set('weekdays', form.weekdays.includes(d) ? form.weekdays.filter((x) => x !== d) : [...form.weekdays, d].sort())
  const needsAccount = accountsFor(accounts, form.paidMethod, form.paidAccountId).length > 0

  async function save(e) {
    e.preventDefault()
    const next = {}
    if (!form.name.trim()) next.name = 'Required'
    if (!form.categoryId) next.categoryId = 'Choose what it is for'
    if (!(Number(form.amount) > 0)) next.amount = form.variableAmount ? 'Enter a usual amount' : 'Enter the amount'
    if (form.frequency === 'DAILY' && form.weekdays.length === 0) next.weekdays = 'Tick at least one day'
    if (!form.startDate) next.startDate = 'Required'
    if (form.endDate && form.endDate < form.startDate) next.endDate = "Can't be before the start"
    if (needsAccount && !form.paidAccountId) next.paidAccountId = 'Choose which one it is paid from'
    setErrors(next)
    if (Object.keys(next).length) return
    setSaving(true)
    try {
      const body = {
        name: form.name,
        categoryId: Number(form.categoryId),
        payee: form.payee || null,
        amount: Number(form.amount),
        variableAmount: form.variableAmount,
        hasVat: form.hasVat,
        frequency: form.frequency,
        weekdays: form.frequency === 'DAILY' ? form.weekdays : null,
        startDate: form.startDate,
        endDate: form.endDate || null,
        paidMethod: form.paidMethod,
        paidAccountId: needsAccount ? Number(form.paidAccountId) : null,
        notes: form.notes || null,
        active: form.active,
      }
      const res = existing ? await axiosClient.put(`/recurring-expenses/${existing.id}`, body) : await axiosClient.post('/recurring-expenses', body)
      showToast(existing ? 'Regular expense updated' : 'Regular expense added', { type: 'success' })
      onSaved(res.data.data)
      onClose()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not save it', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title={existing ? `Edit “${existing.name}”` : 'New regular expense'}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="recurring-form" loading={saving}>
            Save
          </Button>
        </>
      }
    >
      <form id="recurring-form" onSubmit={save} className="space-y-4">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Input label="Name" value={form.name} onChange={(e) => set('name', e.target.value)} placeholder="e.g. Warehouse rent, Casual workers" error={errors.name} />
          <Select label="Category" value={form.categoryId} onChange={(e) => set('categoryId', e.target.value)} error={errors.categoryId}>
            <option value="">Choose…</option>
            {categories.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </Select>
        </div>

        <fieldset className="space-y-3 rounded-md border border-navy-100 p-3">
          <legend className="px-1 text-sm font-semibold text-navy-700">How often</legend>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
            <Select label="Repeats" value={form.frequency} onChange={(e) => set('frequency', e.target.value)}>
              <option value="DAILY">Daily</option>
              <option value="WEEKLY">Weekly</option>
              <option value="MONTHLY">Monthly</option>
              <option value="YEARLY">Yearly</option>
            </Select>
            <Input label={form.frequency === 'DAILY' ? 'From' : 'First due on'} type="date" value={form.startDate} onChange={(e) => set('startDate', e.target.value)} error={errors.startDate} />
            <Input label="Until" type="date" value={form.endDate} onChange={(e) => set('endDate', e.target.value)} error={errors.endDate} placeholder="Optional" />
          </div>
          {form.frequency === 'DAILY' && (
            <div>
              <div className="flex flex-wrap gap-1.5" role="group" aria-label="Days">
                {DAYS.map(([d, label]) => (
                  <button
                    key={d}
                    type="button"
                    onClick={() => toggleDay(d)}
                    aria-pressed={form.weekdays.includes(d)}
                    className={`rounded-md border px-3 py-1.5 text-sm ${form.weekdays.includes(d) ? 'border-orange-500 bg-orange-50 text-orange-700' : 'border-navy-200 text-navy-500'}`}
                  >
                    {label}
                  </button>
                ))}
              </div>
              {errors.weekdays && <p className="mt-1 text-xs text-red-600">{errors.weekdays}</p>}
            </div>
          )}
          <p className="text-xs text-navy-500">{scheduleHint(form)} Leave “Until” empty if it has no end.</p>
        </fieldset>

        <fieldset className="space-y-3 rounded-md border border-navy-100 p-3">
          <legend className="px-1 text-sm font-semibold text-navy-700">Amount</legend>
          <div className="flex flex-wrap gap-4 text-sm text-navy-700">
            <label className="flex items-center gap-2">
              <input type="radio" checked={!form.variableAmount} onChange={() => set('variableAmount', false)} />
              Same amount each time
            </label>
            <label className="flex items-center gap-2">
              <input type="radio" checked={form.variableAmount} onChange={() => set('variableAmount', true)} />
              Changes each time
            </label>
          </div>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <Input
              label={form.variableAmount ? 'Usual amount' : 'Amount'}
              type="number"
              step="0.01"
              min="0"
              value={form.amount}
              onChange={(e) => set('amount', e.target.value)}
              error={errors.amount}
            />
            <label className="flex items-center gap-2 text-sm text-navy-700 sm:pt-7">
              <input type="checkbox" checked={form.hasVat} onChange={(e) => set('hasVat', e.target.checked)} />
              VAT invoice (EBM) — claim the 18% back
            </label>
          </div>
          <p className="text-xs text-navy-500">
            {form.variableAmount
              ? 'Each time it falls due, the last amount paid is suggested; enter what was actually paid.'
              : 'It is suggested as set and can still be changed when recording, e.g. overtime one day.'}
          </p>
        </fieldset>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Input label="Paid to" value={form.payee} onChange={(e) => set('payee', e.target.value)} placeholder="Optional — landlord, REG, WASAC…" />
          <Select label="Paid by" value={form.paidMethod} onChange={(e) => set('paidMethod', e.target.value)}>
            <option value="CASH">Cash</option>
            <option value="MOBILE_MONEY">Mobile money</option>
            <option value="BANK_TRANSFER">Bank transfer</option>
          </Select>
          <ReceivingAccountSelect
            accounts={accounts}
            method={form.paidMethod}
            value={form.paidAccountId}
            onChange={(v) => set('paidAccountId', v)}
            error={errors.paidAccountId}
            paying
          />
        </div>
        <Input label="Notes" value={form.notes} onChange={(e) => set('notes', e.target.value)} placeholder="Optional" />
        {existing && (
          <label className="flex items-center gap-2 text-sm text-navy-700">
            <input type="checkbox" checked={!form.active} onChange={(e) => set('active', !e.target.checked)} />
            Paused — stop listing it as due (e.g. the contract ended)
          </label>
        )}
      </form>
    </Modal>
  )
}
