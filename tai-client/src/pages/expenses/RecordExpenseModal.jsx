import { useEffect, useMemo, useState } from 'react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Modal from '../../components/ui/Modal'
import Select from '../../components/ui/Select'
import Combobox from '../../components/ui/Combobox'
import ReceivingAccountSelect from '../sales/ReceivingAccountSelect'
import { accountsFor, useReceivingAccounts } from '../sales/receivingAccounts'
import { PAID_BY_LABEL, money, today, vatIn } from './expenseFormat'
import { Paperclip, X } from 'lucide-react'
import { RECEIPT_ACCEPT, fileSize, receiptProblems, uploadReceipts } from './receipts'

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
  const [files, setFiles] = useState([]) // receipts to attach once it's saved
  const [suggestions, setSuggestions] = useState({ items: [], payees: [] })
  const [last, setLast] = useState(null) // the picked expense as it was last time

  useEffect(() => {
    if (!open) return
    setForm(emptyForm())
    setErrors({})
    setFiles([])
    setLast(null)
    // Fresh each time, so what was just recorded is offered next time.
    axiosClient
      .get('/expenses/suggestions')
      .then((res) => setSuggestions(res.data.data))
      .catch(() => {})
  }, [open])

  // "What was it for?" choices: the chosen category's first (or all, grouped by category),
  // the ones used before ahead of the common ones.
  const expenseOptions = useMemo(() => {
    const items = form.categoryId ? suggestions.items.filter((i) => String(i.categoryId) === String(form.categoryId)) : suggestions.items
    const order = new Map(categories.map((c, i) => [c.id, i]))
    return [...items]
      .sort((a, b) => (form.categoryId ? 0 : (order.get(a.categoryId) ?? 99) - (order.get(b.categoryId) ?? 99)) || b.timesUsed - a.timesUsed)
      .map((i) => ({
        key: `${i.categoryId}|${i.description}`,
        label: i.description,
        group: form.categoryId ? undefined : i.categoryName,
        sub: i.timesUsed
          ? `${i.timesUsed}× · last ${money(i.lastAmount)}${i.lastPayee ? ` to ${i.lastPayee}` : ''} · ${PAID_BY_LABEL[i.lastMethod]}`
          : form.categoryId
            ? undefined
            : 'Common expense',
        item: i,
      }))
  }, [suggestions.items, form.categoryId, categories])
  const payeeOptions = useMemo(() => suggestions.payees.map((p) => ({ key: p, label: p })), [suggestions.payees])

  // Picking an expense fills its category, and who was paid and how, as last time.
  function pickExpense({ item }) {
    setLast(item.timesUsed ? item : null)
    setForm((f) => ({
      ...f,
      description: item.description,
      categoryId: String(item.categoryId),
      payee: f.payee || item.lastPayee || '',
      amount: f.amount || (item.lastAmount != null ? String(Number(item.lastAmount)) : ''),
      ...(item.lastMethod ? { paidMethod: item.lastMethod, paidAccountId: item.lastAccountId ? String(item.lastAccountId) : '' } : {}),
    }))
    setErrors((e) => ({ ...e, description: undefined, categoryId: undefined }))
  }

  function addFiles(list) {
    const next = [...files, ...Array.from(list || [])]
    const problems = receiptProblems(next)
    setErrors((e) => ({ ...e, files: problems.length ? problems.join(' · ') : undefined }))
    if (!problems.length) setFiles(next)
  }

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
    if (receiptProblems(files).length) next.files = receiptProblems(files).join(' · ')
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
      const saved = res.data.data
      let attached = 0
      if (files.length) {
        try {
          attached = (await uploadReceipts(saved.id, files)).length
        } catch (err) {
          // The expense is in the books either way; the receipt can be added from it later.
          showToast(
            `${saved.expenseNumber} recorded, but the receipt wasn't attached: ${err.response?.data?.message || 'upload failed'}. Open the expense to attach it.`,
            { type: 'error' },
          )
        }
      }
      showToast(`${saved.expenseNumber} recorded${attached ? ` with ${attached} receipt${attached === 1 ? '' : 's'}` : ''}`, { type: 'success' })
      onSaved({ ...saved, receiptCount: attached })
      setFiles([])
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
        <Combobox
          label="What was it for?"
          value={form.description}
          onChange={(v) => update('description', v)}
          onPick={pickExpense}
          options={expenseOptions}
          placeholder="Choose from the list, or type — e.g. Fuel — delivery truck"
          error={errors.description}
        />
        {last && (
          <p className="-mt-2 text-xs text-navy-500">
            Filled in from last time ({money(last.lastAmount)}
            {last.lastPayee ? ` to ${last.lastPayee}` : ''}, {PAID_BY_LABEL[last.lastMethod]}) — change anything that's different today.
          </p>
        )}
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Input
            label="Date"
            type="date"
            max={today()}
            value={form.expenseDate}
            onChange={(e) => update('expenseDate', e.target.value)}
            error={errors.expenseDate}
          />
          <Select label="Category" value={form.categoryId} onChange={(e) => update('categoryId', e.target.value)} error={errors.categoryId}>
            <option value="">Choose…</option>
            {categories.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </Select>
        </div>
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Combobox
            label="Paid to"
            value={form.payee}
            onChange={(v) => update('payee', v)}
            onPick={(o) => update('payee', o.label)}
            options={payeeOptions}
            placeholder="Optional — e.g. SP Remera, landlord"
            emptyText="Someone new — just type the name"
          />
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

        <div className="space-y-2">
          <p className="text-sm font-medium text-navy-700">Receipts</p>
          <label className="flex cursor-pointer items-center justify-center gap-2 rounded-md border-2 border-dashed border-navy-200 px-3 py-3 text-sm text-navy-600 hover:border-orange-300 hover:bg-orange-50/40">
            <Paperclip size={16} className="text-orange-500" />
            Attach a photo or PDF of the receipt
            <input
              type="file"
              accept={RECEIPT_ACCEPT}
              multiple
              className="sr-only"
              onChange={(e) => {
                addFiles(e.target.files)
                e.target.value = ''
              }}
            />
          </label>
          {errors.files && <p className="text-xs text-red-600">{errors.files}</p>}
          {files.length > 0 && (
            <ul className="divide-y divide-navy-100 rounded-md border border-navy-100">
              {files.map((f, i) => (
                <li key={`${f.name}-${i}`} className="flex items-center gap-2 px-3 py-1.5 text-sm">
                  <span className="min-w-0 flex-1 truncate text-navy-700">{f.name}</span>
                  <span className="shrink-0 text-xs text-navy-400">{fileSize(f.size)}</span>
                  <button
                    type="button"
                    onClick={() => setFiles(files.filter((_, j) => j !== i))}
                    className="rounded p-1 text-navy-400 hover:bg-navy-50 hover:text-red-600"
                    aria-label={`Remove ${f.name}`}
                  >
                    <X size={14} />
                  </button>
                </li>
              ))}
            </ul>
          )}
          <p className="text-xs text-navy-400">Photos (JPG, PNG, HEIC) or PDF, up to 10 MB each. On a phone you can take the photo directly.</p>
        </div>
        <p className="text-xs text-navy-500">Cash comes out of the Cash account; mobile money and bank transfers out of Bank.</p>
      </form>
    </Modal>
  )
}
