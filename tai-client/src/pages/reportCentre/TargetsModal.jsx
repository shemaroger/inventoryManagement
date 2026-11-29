import { useEffect, useState } from 'react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Modal from '../../components/ui/Modal'
import Select from '../../components/ui/Select'

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']

// A year of monthly sales targets (including VAT) for the business or one salesperson.
export default function TargetsModal({ open, onClose, onSaved, year, sellers, initialUserId }) {
  const { showToast } = useToast()
  const [userId, setUserId] = useState(initialUserId)
  const [amounts, setAmounts] = useState({})
  const [saving, setSaving] = useState(false)
  const [loaded, setLoaded] = useState(false)

  useEffect(() => {
    if (open) setUserId(initialUserId)
  }, [open, initialUserId])

  useEffect(() => {
    if (!open) return
    setLoaded(false)
    axiosClient
      .get('/sales-targets', { params: { year } })
      .then((res) => {
        const mine = res.data.data.filter((t) => String(t.userId ?? '') === String(userId ?? ''))
        setAmounts(Object.fromEntries(mine.map((t) => [t.month, String(Number(t.amount))])))
      })
      .catch(() => setAmounts({}))
      .finally(() => setLoaded(true))
  }, [open, year, userId])

  function fillAll() {
    const first = MONTHS.map((_, i) => amounts[i + 1]).find((v) => v)
    if (first) setAmounts(Object.fromEntries(MONTHS.map((_, i) => [i + 1, first])))
  }

  async function save() {
    setSaving(true)
    try {
      await axiosClient.put('/sales-targets', {
        year,
        userId: userId ? Number(userId) : null,
        amounts: Object.fromEntries(
          Object.entries(amounts)
            .filter(([, v]) => v !== '' && Number(v) > 0)
            .map(([m, v]) => [m, Number(v)]),
        ),
      })
      showToast('Targets saved', { type: 'success' })
      onSaved()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not save the targets', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  const total = Object.values(amounts).reduce((s, v) => s + (Number(v) || 0), 0)

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={`Sales targets for ${year}`}
      size="lg"
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button onClick={save} loading={saving} disabled={!loaded}>
            Save targets
          </Button>
        </>
      }
    >
      <div className="space-y-4">
        <Select label="Target for" value={userId} onChange={(e) => setUserId(e.target.value)}>
          <option value="">The whole business</option>
          {sellers.map((s) => (
            <option key={s.id} value={s.id}>
              {s.name}
            </option>
          ))}
        </Select>
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
          {MONTHS.map((m, i) => (
            <label key={m} className="space-y-1 text-sm">
              <span className="block font-medium text-navy-700">{m}</span>
              <input
                type="number"
                min="0"
                step="1000"
                value={amounts[i + 1] ?? ''}
                onChange={(e) => setAmounts((a) => ({ ...a, [i + 1]: e.target.value }))}
                placeholder="No target"
                className="w-full rounded-md border border-navy-200 px-3 py-2 text-sm tabular-nums focus:border-orange-400 focus:outline-none focus:ring-1 focus:ring-orange-400"
              />
            </label>
          ))}
        </div>
        <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
          <button type="button" onClick={fillAll} className="font-medium text-orange-600 hover:text-orange-700">
            Use the first amount for every month
          </button>
          <span className="text-navy-500">
            Year: <span className="font-semibold tabular-nums text-navy-800">{total.toLocaleString(undefined, { maximumFractionDigits: 0 })}</span>{' '}
            RWF
          </span>
        </div>
        <p className="text-xs text-navy-400">Targets are sales including VAT. Leave a month empty for no target.</p>
      </div>
    </Modal>
  )
}
