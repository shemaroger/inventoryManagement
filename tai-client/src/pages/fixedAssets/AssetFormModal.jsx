import { useEffect, useState } from 'react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Modal from '../../components/ui/Modal'
import Select from '../../components/ui/Select'
import ReceivingAccountSelect from '../sales/ReceivingAccountSelect'
import { accountsFor, useReceivingAccounts } from '../sales/receivingAccounts'
import { lifeLabel, money, todayIso } from './assetFormat'

const emptyForm = () => ({
  funding: 'PAID',
  name: '',
  category: '',
  serialNumber: '',
  location: '',
  assignedTo: '',
  supplier: '',
  invoiceReference: '',
  acquisitionDate: todayIso(),
  amountPaid: '',
  hasVat: false,
  vatAmount: '',
  lifeYears: '',
  residualValue: '',
  paidMethod: 'CASH',
  paidAccountId: '',
  openingDepreciation: '',
  notes: '',
})

const vatIn = (amount) => Math.round((Number(amount) * 18) / 118 * 100) / 100

// The form filled in from an existing asset — to edit it, or as the start of a similar one.
function fromAsset(a, duplicate) {
  return {
    ...emptyForm(),
    funding: a.funding,
    name: duplicate ? `${a.name} (copy)` : a.name,
    category: a.category,
    serialNumber: duplicate ? '' : a.serialNumber || '',
    location: a.location || '',
    assignedTo: a.assignedTo || '',
    supplier: a.supplier || '',
    invoiceReference: duplicate ? '' : a.invoiceReference || '',
    acquisitionDate: duplicate ? todayIso() : a.acquisitionDate,
    amountPaid: String(Number(a.amountPaid)),
    hasVat: Number(a.vatAmount) > 0,
    vatAmount: Number(a.vatAmount) > 0 ? String(Number(a.vatAmount)) : '',
    lifeYears: a.usefulLifeMonths ? String(a.usefulLifeMonths / 12) : '',
    residualValue: Number(a.residualValue) > 0 ? String(Number(a.residualValue)) : '',
    paidMethod: a.paidMethod || 'CASH',
    paidAccountId: a.paidAccountId ? String(a.paidAccountId) : '',
    openingDepreciation: !duplicate && a.funding === 'EXISTING' && Number(a.openingDepreciation) > 0 ? String(Number(a.openingDepreciation)) : '',
    notes: duplicate ? '' : a.notes || '',
  }
}

// mode: 'create', 'edit' or 'duplicate' (a new asset starting from `asset`).
export default function AssetFormModal({ open, mode = 'create', asset, onClose, onSaved, categories }) {
  const { showToast } = useToast()
  const accounts = useReceivingAccounts()
  const [form, setForm] = useState(emptyForm)
  const [errors, setErrors] = useState({})
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (open) {
      setForm(asset && mode !== 'create' ? fromAsset(asset, mode === 'duplicate') : emptyForm())
      setErrors({})
    }
  }, [open, asset, mode])

  const editing = mode === 'edit' && asset
  // Once depreciation is charged (or it's sold/deleted) the posted values are fixed; the useful
  // life and end value can still change while it's in use.
  const valuesLocked = editing && (asset.status !== 'IN_USE' || asset.depreciationCharged)
  const estimatesLocked = editing && asset.status !== 'IN_USE'

  const category = categories.find((c) => c.code === form.category)
  const isLand = form.category === 'LAND'
  const bought = form.funding === 'PAID'

  function set(field, value) {
    setForm((f) => {
      const next = { ...f, [field]: value }
      if (field === 'category') {
        const c = categories.find((x) => x.code === value)
        next.lifeYears = c?.defaultLifeMonths ? String(c.defaultLifeMonths / 12) : ''
      }
      if ((field === 'amountPaid' || field === 'hasVat') && next.hasVat && (f.vatAmount === '' || Number(f.vatAmount) === vatIn(f.amountPaid))) {
        next.vatAmount = next.amountPaid ? String(vatIn(next.amountPaid)) : ''
      }
      if (field === 'paidMethod') next.paidAccountId = ''
      return next
    })
  }

  const needsAccount = bought && accountsFor(accounts, form.paidMethod, form.paidAccountId).length > 0
  const cost = Number(form.amountPaid || 0) - (bought && form.hasVat ? Number(form.vatAmount || 0) : 0)
  const lifeMonths = isLand ? null : Math.round(Number(form.lifeYears || 0) * 12)
  const monthly = lifeMonths ? Math.max(cost - Number(form.residualValue || 0), 0) / lifeMonths : 0

  async function save(e) {
    e.preventDefault()
    const next = {}
    if (!form.name.trim()) next.name = 'Required'
    if (!form.category) next.category = 'Choose the kind of asset'
    if (!form.acquisitionDate) next.acquisitionDate = 'Required'
    else if (form.acquisitionDate > todayIso()) next.acquisitionDate = "Can't be in the future"
    if (!(Number(form.amountPaid) > 0)) next.amountPaid = bought ? 'Enter what was paid' : 'Enter what it cost'
    if (bought && form.hasVat && !(Number(form.vatAmount) >= 0 && Number(form.vatAmount) < Number(form.amountPaid))) next.vatAmount = 'Must be less than the amount'
    if (!isLand && !(lifeMonths > 0)) next.lifeYears = 'How many years will it be used?'
    if (Number(form.residualValue || 0) >= cost && cost > 0) next.residualValue = 'Must be less than its cost'
    if (needsAccount && !valuesLocked && !form.paidAccountId) next.paidAccountId = 'Choose which one it was paid from'
    setErrors(next)
    if (Object.keys(next).length) return
    setSaving(true)
    try {
      const body = {
        name: form.name,
        category: form.category,
        serialNumber: form.serialNumber || null,
        location: form.location || null,
        assignedTo: form.assignedTo || null,
        supplier: form.supplier || null,
        invoiceReference: form.invoiceReference || null,
        acquisitionDate: form.acquisitionDate,
        amountPaid: Number(form.amountPaid),
        vatAmount: bought && form.hasVat ? Number(form.vatAmount) || 0 : 0,
        usefulLifeMonths: isLand ? null : lifeMonths,
        residualValue: Number(form.residualValue || 0),
        funding: form.funding,
        paidMethod: bought ? form.paidMethod : null,
        paidAccountId: bought && form.paidAccountId ? Number(form.paidAccountId) : null,
        openingDepreciation: !bought && form.openingDepreciation !== '' ? Number(form.openingDepreciation) : null,
        notes: form.notes || null,
      }
      const res = editing ? await axiosClient.put(`/fixed-assets/${asset.id}`, body) : await axiosClient.post('/fixed-assets', body)
      showToast(editing ? `${res.data.data.assetNumber} saved` : `${res.data.data.assetNumber} registered`, { type: 'success' })
      onSaved(res.data.data)
      onClose()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not save the asset', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title={editing ? `Edit ${asset.assetNumber}` : mode === 'duplicate' ? 'Register a similar asset' : 'Register fixed asset'}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="asset-form" loading={saving}>
            {editing ? 'Save changes' : 'Register'}
          </Button>
        </>
      }
    >
      <form id="asset-form" onSubmit={save} className="space-y-4">
        {editing && (
          <p className="rounded-md bg-navy-50 px-3 py-2 text-xs text-navy-600">
            {asset.status !== 'IN_USE'
              ? 'This asset is no longer in use — only its name and details can change.'
              : valuesLocked
                ? 'Depreciation has been charged, so the price, dates and payment are fixed. The useful life and end-of-life value can still change: what is left is spread over the remaining months.'
                : 'Nothing has been depreciated yet, so everything can change — the purchase entry is reversed and posted again, corrected.'}
          </p>
        )}
        <fieldset disabled={valuesLocked} className="grid grid-cols-1 gap-2 disabled:opacity-60 sm:grid-cols-2" role="radiogroup" aria-label="How it was acquired">
          {[
            ['PAID', 'Bought now', 'Paid in cash, by mobile money or bank'],
            ['EXISTING', 'Already owned', 'The business had it before using TAI'],
          ].map(([value, title, hint]) => (
            <label
              key={value}
              className={`cursor-pointer rounded-md border p-3 text-sm ${form.funding === value ? 'border-orange-500 bg-orange-50' : 'border-navy-200'}`}
            >
              <input type="radio" className="sr-only" checked={form.funding === value} onChange={() => set('funding', value)} />
              <span className="block font-semibold text-navy-800">{title}</span>
              <span className="text-xs text-navy-500">{hint}</span>
            </label>
          ))}
        </fieldset>

        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <Input label="Name" value={form.name} onChange={(e) => set('name', e.target.value)} placeholder="e.g. Toyota Hilux RAD 123 A" error={errors.name} />
          <Select label="Kind of asset" value={form.category} onChange={(e) => set('category', e.target.value)} error={errors.category} disabled={valuesLocked}>
            <option value="">Choose…</option>
            {categories.map((c) => (
              <option key={c.code} value={c.code}>
                {c.label}
              </option>
            ))}
          </Select>
          <Input label="Serial / plate number" value={form.serialNumber} onChange={(e) => set('serialNumber', e.target.value)} placeholder="Optional" />
          <Input label="Location" value={form.location} onChange={(e) => set('location', e.target.value)} placeholder="Optional — e.g. Kigali warehouse" />
          <Input label="Used by" value={form.assignedTo} onChange={(e) => set('assignedTo', e.target.value)} placeholder="Optional — person or department" />
          <Input
            label={bought ? 'Date bought' : 'Date originally bought'}
            type="date"
            max={todayIso()}
            value={form.acquisitionDate}
            onChange={(e) => set('acquisitionDate', e.target.value)}
            error={errors.acquisitionDate}
            disabled={valuesLocked}
          />
        </div>

        <fieldset className="space-y-3 rounded-md border border-navy-100 p-3">
          <legend className="px-1 text-sm font-semibold text-navy-700">Value</legend>
          <fieldset disabled={valuesLocked} className="grid grid-cols-1 gap-4 disabled:opacity-60 sm:grid-cols-2">
            <Input
              label={bought ? 'Amount paid' : 'What it cost'}
              type="number"
              step="0.01"
              min="0"
              value={form.amountPaid}
              onChange={(e) => set('amountPaid', e.target.value)}
              error={errors.amountPaid}
            />
            {bought && (
              <label className="flex items-center gap-2 text-sm text-navy-700 sm:pt-7">
                <input type="checkbox" checked={form.hasVat} onChange={(e) => set('hasVat', e.target.checked)} />
                VAT invoice (EBM) — claim the 18% back
              </label>
            )}
            {bought && form.hasVat && (
              <Input label="VAT included" type="number" step="0.01" min="0" value={form.vatAmount} onChange={(e) => set('vatAmount', e.target.value)} error={errors.vatAmount} />
            )}
          </fieldset>
          {isLand ? (
            <p className="text-xs text-navy-500">Land keeps its value — it isn't depreciated.</p>
          ) : (
            <fieldset disabled={estimatesLocked} className="grid grid-cols-1 gap-4 disabled:opacity-60 sm:grid-cols-2">
              <Input
                label="Useful life (years)"
                type="number"
                step="0.5"
                min="0"
                value={form.lifeYears}
                onChange={(e) => set('lifeYears', e.target.value)}
                error={errors.lifeYears}
              />
              <Input
                label="Worth at the end of its life"
                type="number"
                step="0.01"
                min="0"
                value={form.residualValue}
                onChange={(e) => set('residualValue', e.target.value)}
                placeholder="0"
                error={errors.residualValue}
              />
              {!bought && (
                <Input
                  label="Depreciation already taken"
                  type="number"
                  step="0.01"
                  min="0"
                  value={form.openingDepreciation}
                  onChange={(e) => set('openingDepreciation', e.target.value)}
                  placeholder="Leave empty — worked out from the date"
                  disabled={valuesLocked}
                />
              )}
            </fieldset>
          )}
          {!isLand && cost > 0 && lifeMonths > 0 && (
            <p className="text-xs text-navy-500">
              Cost <span className="font-semibold text-navy-800">{money(cost)}</span> over {lifeLabel(lifeMonths)} ≈{' '}
              <span className="font-semibold text-navy-800">{money(monthly)}</span> a month
              {category?.defaultLifeMonths && lifeMonths !== category.defaultLifeMonths && ` (usual for ${category.label.toLowerCase()}: ${lifeLabel(category.defaultLifeMonths)})`}
              {!bought && ' — from the original purchase date; what it has lost so far is counted as already depreciated.'}
            </p>
          )}
        </fieldset>

        {bought && (
          <fieldset disabled={valuesLocked} className="grid grid-cols-1 gap-4 disabled:opacity-60 sm:grid-cols-2">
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
            <Input label="Bought from" value={form.supplier} onChange={(e) => set('supplier', e.target.value)} placeholder="Optional" />
            <Input label="Invoice no." value={form.invoiceReference} onChange={(e) => set('invoiceReference', e.target.value)} placeholder="Optional" />
          </fieldset>
        )}
        <Input label="Notes" value={form.notes} onChange={(e) => set('notes', e.target.value)} placeholder="Optional" />
      </form>
    </Modal>
  )
}
