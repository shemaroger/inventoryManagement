import { useEffect, useState } from 'react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Modal from '../../components/ui/Modal'
import Select from '../../components/ui/Select'

const emptyForm = { method: 'MOBILE_MONEY', provider: '', accountNumber: '', accountName: '', active: true }

// Adds a mobile money number or bank account the company receives money into, or edits one.
// Used from Settings and straight from the sale form / Record payment.
export default function ReceivingAccountModal({ open, account, defaultMethod, onClose, onSaved }) {
  const { showToast } = useToast()
  const [form, setForm] = useState(emptyForm)
  const [errors, setErrors] = useState({})
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (!open) return
    setForm(account ? { ...account, accountName: account.accountName || '' } : { ...emptyForm, method: defaultMethod || 'MOBILE_MONEY' })
    setErrors({})
  }, [open, account, defaultMethod])

  async function save(e) {
    e.preventDefault()
    e.stopPropagation() // may be opened from inside the sale form
    const next = {}
    if (!form.provider.trim()) next.provider = 'Required'
    if (!form.accountNumber.trim()) next.accountNumber = 'Required'
    setErrors(next)
    if (Object.keys(next).length) return
    setSaving(true)
    try {
      const body = { method: form.method, provider: form.provider, accountNumber: form.accountNumber, accountName: form.accountName || null, active: form.active }
      const res = account?.id ? await axiosClient.put(`/payment-accounts/${account.id}`, body) : await axiosClient.post('/payment-accounts', body)
      showToast(account?.id ? 'Receiving account updated' : 'Receiving account added', { type: 'success' })
      onSaved(res.data.data)
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not save the account', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  const isMomo = form.method === 'MOBILE_MONEY'

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={account?.id ? 'Edit receiving account' : isMomo ? 'Add mobile money number' : 'Add bank account'}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="receiving-account-form" loading={saving}>
            Save
          </Button>
        </>
      }
    >
      <form id="receiving-account-form" onSubmit={save} className="space-y-4">
        <Select label="Type" value={form.method} onChange={(e) => setForm({ ...form, method: e.target.value })}>
          <option value="MOBILE_MONEY">Mobile money number</option>
          <option value="BANK_TRANSFER">Bank account</option>
        </Select>
        <Input
          label={isMomo ? 'Provider' : 'Bank'}
          value={form.provider}
          onChange={(e) => setForm({ ...form, provider: e.target.value })}
          placeholder={isMomo ? 'MTN MoMo, Airtel Money…' : 'Bank of Kigali, Equity…'}
          error={errors.provider}
          autoFocus
        />
        <Input
          label={isMomo ? 'Phone number' : 'Account number'}
          value={form.accountNumber}
          onChange={(e) => setForm({ ...form, accountNumber: e.target.value })}
          placeholder={isMomo ? '0788 123 456' : '100012345678'}
          inputMode={isMomo ? 'tel' : undefined}
          error={errors.accountNumber}
        />
        <Input
          label="Registered name"
          value={form.accountName}
          onChange={(e) => setForm({ ...form, accountName: e.target.value })}
          placeholder="Optional — e.g. Mapleco S.A.R.L"
        />
        {account?.id && (
          <label className="flex items-center gap-2 text-sm text-navy-700">
            <input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} />
            In use — can be chosen on new sales and payments
          </label>
        )}
      </form>
    </Modal>
  )
}
