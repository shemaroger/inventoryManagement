import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import Drawer from '../../components/ui/Drawer'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import ReceivingAccountSelect from '../sales/ReceivingAccountSelect'
import { accountsFor, useReceivingAccounts } from '../sales/receivingAccounts'
import { PAID_BY_LABEL, STATUS, lifeLabel, money, monthLabel, todayIso } from './assetFormat'

function Row({ label, children }) {
  return (
    <div className="flex justify-between gap-4 py-2 text-sm">
      <dt className="text-navy-500">{label}</dt>
      <dd className="text-right text-navy-800">{children}</dd>
    </div>
  )
}

// One asset: its values and depreciation schedule, and everything that can be done with it —
// edit, duplicate, sell or write off (and undo that), or delete one registered by mistake.
export default function AssetDrawer({ assetId, refreshKey, onClose, onChanged, onEdit, onDuplicate, canManage }) {
  const { showToast } = useToast()
  const accounts = useReceivingAccounts()
  const [asset, setAsset] = useState(null)
  const [mode, setMode] = useState(null) // 'dispose' | 'void' | 'reinstate'
  const [form, setForm] = useState({})
  const [errors, setErrors] = useState({})
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    setMode(null)
    setAsset(null)
    if (!assetId) return
    axiosClient
      .get(`/fixed-assets/${assetId}`)
      .then((res) => setAsset(res.data.data))
      .catch(() => showToast('Could not load the asset', { type: 'error' }))
  }, [assetId, refreshKey, showToast])

  function start(next) {
    setMode(next)
    setErrors({})
    if (next === 'dispose') setForm({ disposalDate: todayIso(), proceeds: '', method: 'CASH', accountId: '', reason: '' })
    if (next === 'void' || next === 'reinstate') setForm({ reason: '' })
  }

  const set = (field, value) => setForm((f) => ({ ...f, [field]: value, ...(field === 'method' ? { accountId: '' } : {}) }))
  const sold = Number(form.proceeds) > 0
  const needsAccount = mode === 'dispose' && sold && accountsFor(accounts, form.method, form.accountId).length > 0

  async function submit() {
    const next = {}
    if (mode === 'dispose') {
      if (!form.disposalDate) next.disposalDate = 'Required'
      if (form.proceeds !== '' && Number(form.proceeds) < 0) next.proceeds = "Can't be negative"
      if (!form.reason.trim()) next.reason = 'Say what happened'
      if (needsAccount && !form.accountId) next.accountId = 'Choose which one received it'
    }
    if ((mode === 'void' || mode === 'reinstate') && !form.reason.trim()) next.reason = 'Say why'
    setErrors(next)
    if (Object.keys(next).length) return
    setSaving(true)
    try {
      let res
      if (mode === 'dispose') {
        res = await axiosClient.post(`/fixed-assets/${asset.id}/dispose`, {
          disposalDate: form.disposalDate,
          proceeds: Number(form.proceeds || 0),
          method: sold ? form.method : null,
          accountId: needsAccount ? Number(form.accountId) : null,
          reason: form.reason,
        })
      }
      if (mode === 'void') res = await axiosClient.post(`/fixed-assets/${asset.id}/void`, { reason: form.reason })
      if (mode === 'reinstate') res = await axiosClient.post(`/fixed-assets/${asset.id}/reinstate`, { reason: form.reason })
      setAsset(res.data.data)
      setMode(null)
      showToast(
        mode === 'dispose' ? `${asset.assetNumber} disposed of` : mode === 'void' ? `${asset.assetNumber} deleted` : `${asset.assetNumber} is back in use`,
        { type: 'success' },
      )
      onChanged()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not save', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  const a = asset
  const inUse = a?.status === 'IN_USE'
  const gainBookValue = a && inUse ? Number(a.bookValue) : 0

  const footer =
    a && canManage ? (
      mode ? (
        <div className="flex w-full justify-end gap-2">
          <Button variant="ghost" onClick={() => setMode(null)} disabled={saving}>
            Cancel
          </Button>
          <Button variant={mode === 'reinstate' ? 'primary' : 'danger'} onClick={submit} loading={saving}>
            {mode === 'dispose' ? (sold ? 'Record sale' : 'Write off') : mode === 'void' ? 'Delete asset' : 'Undo it'}
          </Button>
        </div>
      ) : (
        <div className="flex w-full flex-wrap justify-end gap-2">
          {inUse && !a.depreciationCharged && (
            <Button variant="ghost" onClick={() => start('void')}>
              Delete
            </Button>
          )}
          <Button variant="secondary" onClick={() => onDuplicate(a)}>
            Duplicate
          </Button>
          {a.status !== 'VOIDED' && (
            <Button variant="secondary" onClick={() => onEdit(a)}>
              Edit
            </Button>
          )}
          {inUse && (
            <Button variant="secondary" onClick={() => start('dispose')}>
              Sell or write off
            </Button>
          )}
          {a.status === 'DISPOSED' && (
            <Button variant="secondary" onClick={() => start('reinstate')}>
              Undo sale / write-off
            </Button>
          )}
        </div>
      )
    ) : null

  return (
    <Drawer open={Boolean(assetId)} onClose={onClose} title={a ? `${a.assetNumber} · ${a.name}` : 'Fixed asset'} footer={footer}>
      {!a ? (
        <p className="text-sm text-navy-400">Loading…</p>
      ) : (
        <div className="space-y-5">
          <div className="grid grid-cols-3 gap-2 rounded-md bg-navy-50 p-3 text-center">
            <div>
              <p className="text-xs text-navy-500">Cost</p>
              <p className="font-semibold tabular-nums text-navy-800">{money(a.cost)}</p>
            </div>
            <div>
              <p className="text-xs text-navy-500">Depreciated</p>
              <p className="font-semibold tabular-nums text-navy-800">{money(a.accumulatedDepreciation)}</p>
            </div>
            <div>
              <p className="text-xs text-navy-500">{inUse ? 'Book value' : 'Book value now'}</p>
              <p className="font-semibold tabular-nums text-navy-800">{money(a.bookValue)}</p>
            </div>
          </div>

          {mode === 'dispose' && (
            <div className="space-y-3 rounded-md border border-red-100 bg-red-50/40 p-3">
              <Input label="Date" type="date" max={todayIso()} value={form.disposalDate} onChange={(e) => set('disposalDate', e.target.value)} error={errors.disposalDate} />
              <Input
                label="Sold for"
                type="number"
                step="0.01"
                min="0"
                value={form.proceeds}
                onChange={(e) => set('proceeds', e.target.value)}
                placeholder="0 — scrapped, stolen or given away"
                error={errors.proceeds}
              />
              {sold && (
                <>
                  <Select label="Money received by" value={form.method} onChange={(e) => set('method', e.target.value)}>
                    <option value="CASH">Cash</option>
                    <option value="MOBILE_MONEY">Mobile money</option>
                    <option value="BANK_TRANSFER">Bank transfer</option>
                  </Select>
                  <ReceivingAccountSelect accounts={accounts} method={form.method} value={form.accountId} onChange={(v) => set('accountId', v)} error={errors.accountId} />
                </>
              )}
              <Input label="What happened?" value={form.reason} onChange={(e) => set('reason', e.target.value)} placeholder="e.g. Sold to a staff member, beyond repair" error={errors.reason} />
              <p className="text-xs text-navy-600">
                Book value about {money(gainBookValue)} (any depreciation not yet posted is added first).{' '}
                {form.proceeds === '' || !sold
                  ? 'Writing it off records the book value as a loss.'
                  : Number(form.proceeds) >= gainBookValue
                    ? `About ${money(Number(form.proceeds) - gainBookValue)} is recorded as a gain.`
                    : `About ${money(gainBookValue - Number(form.proceeds))} is recorded as a loss.`}
              </p>
            </div>
          )}

          {mode === 'void' && (
            <div className="space-y-2 rounded-md border border-red-100 bg-red-50/40 p-3">
              <Input label="Why is it being deleted?" value={form.reason} onChange={(e) => set('reason', e.target.value)} placeholder="e.g. Registered twice" error={errors.reason} />
              <p className="text-xs text-navy-600">
                Its accounting entry is reversed. It stays listed under “Deleted” so the books still explain themselves. Only possible before any depreciation is charged.
              </p>
            </div>
          )}

          {mode === 'reinstate' && (
            <div className="space-y-2 rounded-md border border-navy-200 bg-navy-50 p-3">
              <Input label="Why is the sale or write-off being undone?" value={form.reason} onChange={(e) => set('reason', e.target.value)} placeholder="e.g. The sale fell through" error={errors.reason} />
              <p className="text-xs text-navy-600">The disposal entry is reversed and the asset is back in use, depreciating as before.</p>
            </div>
          )}

          {a.status !== 'IN_USE' && (
            <div className="rounded-md bg-navy-50 px-3 py-2 text-sm text-navy-700">
              <Badge variant={STATUS[a.status][0]}>{STATUS[a.status][1]}</Badge>{' '}
              {a.status === 'DISPOSED' ? (
                <>
                  {a.disposalDate} · {Number(a.disposalProceeds) > 0 ? `sold for ${money(a.disposalProceeds)}` : 'written off'} · {a.disposalReason}
                  <span className={`block text-xs ${Number(a.gainOrLoss) >= 0 ? 'text-green-700' : 'text-red-600'}`}>
                    {Number(a.gainOrLoss) >= 0 ? 'Gain' : 'Loss'} of {money(Math.abs(Number(a.gainOrLoss)))}
                  </span>
                </>
              ) : (
                a.voidReason
              )}
            </div>
          )}

          <dl className="divide-y divide-navy-100">
            <Row label="Kind">{a.categoryLabel}</Row>
            {a.serialNumber && <Row label="Serial / plate">{a.serialNumber}</Row>}
            {a.location && <Row label="Location">{a.location}</Row>}
            {a.assignedTo && <Row label="Used by">{a.assignedTo}</Row>}
            <Row label={a.funding === 'PAID' ? 'Bought' : 'Originally bought'}>
              {a.acquisitionDate}
              {a.funding === 'EXISTING' && <span className="block text-xs text-navy-500">already owned when registered</span>}
            </Row>
            {a.funding === 'PAID' && (
              <Row label="Paid">
                {money(a.amountPaid)} · {PAID_BY_LABEL[a.paidMethod]}
                {a.paidAccountLabel && <span className="block text-xs text-navy-500">from {a.paidAccountLabel}</span>}
                {Number(a.vatAmount) > 0 && <span className="block text-xs text-navy-500">VAT reclaimed {money(a.vatAmount)}</span>}
              </Row>
            )}
            {a.supplier && <Row label="Bought from">{a.supplier}</Row>}
            {a.invoiceReference && <Row label="Invoice no.">{a.invoiceReference}</Row>}
            <Row label="Useful life">{lifeLabel(a.usefulLifeMonths)}</Row>
            {Number(a.residualValue) > 0 && <Row label="Worth at end of life">{money(a.residualValue)}</Row>}
            {a.depreciationFrom && (
              <Row label="Depreciation">
                {money(a.monthlyDepreciation)} a month
                <span className="block text-xs text-navy-500">
                  {monthLabel(a.depreciationFrom)} – {monthLabel(a.depreciationUntil)}
                </span>
              </Row>
            )}
            {a.notes && <Row label="Notes">{a.notes}</Row>}
          </dl>

          {a.schedule?.length > 0 && (
            <div>
              <p className="mb-1 text-sm font-semibold text-navy-700">Depreciation by month</p>
              <table className="w-full text-sm">
                <thead className="text-xs text-navy-500">
                  <tr>
                    <th className="py-1 text-left font-medium">Month</th>
                    <th className="py-1 text-right font-medium">Charged</th>
                    <th className="py-1 text-right font-medium">Book value</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-navy-50">
                  {a.schedule.map((r) => (
                    <tr key={r.month} className={r.posted ? '' : 'text-navy-400'}>
                      <td className="py-1">
                        {monthLabel(r.month)} {!r.posted && <span className="text-xs">(to come)</span>}
                      </td>
                      <td className="py-1 text-right tabular-nums">{money(r.amount)}</td>
                      <td className="py-1 text-right tabular-nums">{money(r.bookValue)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          <div className="flex flex-wrap gap-4 text-sm">
            {a.acquisitionEntryId && (
              <Link to={`/journal-entries?entry=${a.acquisitionEntryId}`} className="font-medium text-orange-600 hover:text-orange-700">
                Purchase entry →
              </Link>
            )}
            {a.disposalEntryId && (
              <Link to={`/journal-entries?entry=${a.disposalEntryId}`} className="font-medium text-orange-600 hover:text-orange-700">
                Disposal entry →
              </Link>
            )}
          </div>
        </div>
      )}
    </Drawer>
  )
}
