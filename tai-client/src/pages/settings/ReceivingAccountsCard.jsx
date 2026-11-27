import { useEffect, useState } from 'react'
import { Landmark, Pencil, Plus, Smartphone } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import ReceivingAccountModal from './ReceivingAccountModal'

// The mobile money numbers and bank accounts the company receives money into. Sales and
// payments made by mobile money or bank transfer pick one of these.
export default function ReceivingAccountsCard({ canEdit }) {
  const [accounts, setAccounts] = useState([])
  const [loading, setLoading] = useState(true)
  const [editing, setEditing] = useState(null) // null = closed, {} = new, account = edit

  function load() {
    return axiosClient
      .get('/payment-accounts')
      .then((res) => setAccounts(res.data.data))
      .catch(() => {})
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    load()
  }, [])

  function open(account) {
    setEditing(account || {})
  }

  return (
    <div className="space-y-4 rounded-lg border border-navy-100 bg-white p-6 shadow-sm">
      <div className="flex items-start justify-between gap-3">
        <div>
          <h3 className="text-lg font-semibold text-navy-800">Receiving accounts</h3>
          <p className="text-sm text-navy-400">
            The company's mobile money numbers and bank accounts. Sales and payments say which one received the money;
            expenses say which one it was paid from.
          </p>
        </div>
        {canEdit && (
          <Button onClick={() => open(null)} className="shrink-0">
            <Plus size={16} /> Add
          </Button>
        )}
      </div>

      {loading ? (
        <p className="text-sm text-navy-400">Loading…</p>
      ) : accounts.length === 0 ? (
        <p className="rounded-md bg-navy-50 px-4 py-3 text-sm text-navy-500">
          None yet. Until one is added, mobile money and bank payments are recorded without saying which number or account
          received them.
        </p>
      ) : (
        <ul className="divide-y divide-navy-100 rounded-md border border-navy-100">
          {accounts.map((a) => {
            const Icon = a.method === 'MOBILE_MONEY' ? Smartphone : Landmark
            return (
              <li key={a.id} className="flex items-center gap-3 px-4 py-3">
                <Icon size={18} className="shrink-0 text-navy-400" aria-hidden="true" />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-medium text-navy-800">
                    {a.provider} · <span className="tabular-nums">{a.accountNumber}</span>
                  </p>
                  <p className="truncate text-xs text-navy-400">
                    {a.method === 'MOBILE_MONEY' ? 'Mobile money' : 'Bank account'}
                    {a.accountName && ` · ${a.accountName}`}
                  </p>
                </div>
                {!a.active && <Badge>Not in use</Badge>}
                {canEdit && (
                  <button
                    type="button"
                    onClick={() => open(a)}
                    className="rounded p-1.5 text-navy-400 hover:bg-navy-50 hover:text-navy-700"
                    aria-label={`Edit ${a.label}`}
                  >
                    <Pencil size={16} />
                  </button>
                )}
              </li>
            )
          })}
        </ul>
      )}

      <ReceivingAccountModal
        open={editing !== null}
        account={editing?.id ? editing : null}
        onClose={() => setEditing(null)}
        onSaved={() => {
          setEditing(null)
          load()
        }}
      />
    </div>
  )
}
