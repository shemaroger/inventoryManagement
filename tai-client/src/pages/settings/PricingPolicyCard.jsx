import { useEffect, useState } from 'react'
import { ShieldCheck } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'

// The company-wide minimum margin. Below it, a sale can't be completed until someone with
// "Approve sales below the minimum margin" approves its prices. Categories and products can set their own.
export default function PricingPolicyCard({ canEdit }) {
  const { showToast } = useToast()
  const [value, setValue] = useState('')
  const [saved, setSaved] = useState(null)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState(null)

  useEffect(() => {
    axiosClient
      .get('/company-settings/pricing')
      .then((res) => {
        const v = String(Number(res.data.data.minMarginPercent))
        setValue(v)
        setSaved(v)
      })
      .catch(() => {})
  }, [])

  async function save(e) {
    e.preventDefault()
    const n = Number(value)
    if (value === '' || !(n >= 0 && n < 100)) {
      setError('Enter a margin from 0 to 99.99%')
      return
    }
    setError(null)
    setSaving(true)
    try {
      const res = await axiosClient.put('/company-settings/pricing', { minMarginPercent: n })
      const v = String(Number(res.data.data.minMarginPercent))
      setValue(v)
      setSaved(v)
      showToast('Minimum margin saved', { type: 'success' })
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to save the minimum margin', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  const n = Number(value)
  const example = value !== '' && n >= 0 && n < 100 ? Math.ceil((10000 / (1 - n / 100)) * 100) / 100 : null

  return (
    <form onSubmit={save} className="space-y-4 rounded-lg border border-navy-100 bg-white p-6 shadow-sm">
      <div>
        <h3 className="flex items-center gap-2 text-lg font-semibold text-navy-800">
          <ShieldCheck size={18} className="text-orange-500" /> Minimum profit margin
        </h3>
        <p className="text-sm text-navy-400">
          A sale priced below this margin can't be completed until a manager approves its prices. Margin is profit ÷ selling price, after discount and
          before VAT. Categories and products can set their own minimum.
        </p>
      </div>
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
        <div className="sm:w-48">
          <Input
            label="Minimum margin %"
            type="number"
            step="0.01"
            min="0"
            max="99.99"
            value={value}
            onChange={(e) => setValue(e.target.value)}
            disabled={!canEdit}
            error={error}
          />
        </div>
        {canEdit && (
          <Button type="submit" loading={saving} disabled={value === saved}>
            Save
          </Button>
        )}
      </div>
      {example !== null && (
        <p className="rounded-md bg-navy-50 px-4 py-3 text-sm text-navy-600">
          {n === 0
            ? 'At 0%, only selling below cost needs approval.'
            : `At ${n}%, goods that cost 10,000 can't go below ${example.toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })} without approval.`}
        </p>
      )}
    </form>
  )
}
