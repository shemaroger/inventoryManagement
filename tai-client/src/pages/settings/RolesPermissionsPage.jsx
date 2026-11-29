import { useEffect, useMemo, useState } from 'react'
import { KeyRound, Plus, Lock, Trash2 } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Modal from '../../components/ui/Modal'
import { ErrorState } from '../../components/ui/ListStates'

// Groups for display only — the server owns the list of permissions; anything not listed here
// lands in "Other" so a newly added permission still shows up.
const GROUPS = [
  { label: 'Inventory', codes: ['PRODUCT_VIEW', 'PRODUCT_CREATE', 'PRODUCT_UPDATE', 'PRODUCT_DELETE', 'CATALOG_MANAGE', 'STOCK_ADJUST', 'STOCK_RECEIVE', 'STOCK_REQUEST_CREATE', 'STOCK_REQUEST_APPROVE', 'RETURN_PROCESS'] },
  { label: 'Sales', codes: ['SALE_VIEW', 'SALE_CREATE', 'SALE_REVERSE', 'SALE_CREDIT_OVERRIDE', 'SALE_PRICE_APPROVE', 'CUSTOMER_MANAGE', 'PAYMENT_RECORD'] },
  { label: 'Purchasing', codes: ['PURCHASE_VIEW', 'PURCHASE_MANAGE', 'SUPPLIER_PAYMENT_RECORD'] },
  { label: 'Expenses', codes: ['EXPENSE_VIEW', 'EXPENSE_RECORD'] },
  { label: 'Accounting', codes: ['ACCOUNTING_VIEW', 'ACCOUNT_MANAGE', 'JOURNAL_POST', 'PERIOD_CLOSE', 'CASH_MANAGE', 'ASSET_MANAGE'] },
  { label: 'Reports', codes: ['REPORT_VIEW', 'FINANCIAL_REPORT_VIEW'] },
  { label: 'Administration', codes: ['USER_VIEW', 'USER_MANAGE', 'USER_INVITE', 'ROLE_MANAGE', 'SETTINGS_MANAGE', 'AUDIT_VIEW'] },
]

const SYSTEM_ROLES = ['ADMIN', 'MANAGER', 'STAFF', 'STOREKEEPER', 'SALESPERSON', 'ACCOUNTANT']

const titleCase = (name) => name.charAt(0) + name.slice(1).toLowerCase().replace(/_/g, ' ')

export default function RolesPermissionsPage() {
  const { showToast } = useToast()
  const [roles, setRoles] = useState([])
  const [permissions, setPermissions] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [selectedId, setSelectedId] = useState(null)
  const [draft, setDraft] = useState(new Set())
  const [saving, setSaving] = useState(false)
  const [newOpen, setNewOpen] = useState(false)
  const [newRole, setNewRole] = useState({ name: '', description: '' })
  const [newError, setNewError] = useState(null)

  async function load(selectName) {
    setLoading(true)
    setError(null)
    try {
      const [rolesRes, permsRes] = await Promise.all([axiosClient.get('/roles'), axiosClient.get('/permissions')])
      const sorted = [...rolesRes.data.data].sort(
        (a, b) => (SYSTEM_ROLES.indexOf(a.name) + 1 || 99) - (SYSTEM_ROLES.indexOf(b.name) + 1 || 99) || a.name.localeCompare(b.name)
      )
      setRoles(sorted)
      setPermissions(permsRes.data.data)
      const pick = sorted.find((r) => r.name === selectName) || sorted.find((r) => r.id === selectedId) || sorted[0]
      if (pick) {
        setSelectedId(pick.id)
        setDraft(new Set(pick.permissions))
      }
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load roles')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    load()
    // Load once on open; load() is redefined each render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const selected = roles.find((r) => r.id === selectedId)
  const isAdminRole = selected?.name === 'ADMIN'
  const dirty = selected && (selected.permissions.length !== draft.size || selected.permissions.some((p) => !draft.has(p)))

  const groups = useMemo(() => {
    const byCode = Object.fromEntries(permissions.map((p) => [p.code, p]))
    const known = new Set(GROUPS.flatMap((g) => g.codes))
    const result = GROUPS.map((g) => ({ label: g.label, items: g.codes.filter((c) => byCode[c]).map((c) => byCode[c]) }))
    const other = permissions.filter((p) => !known.has(p.code))
    if (other.length) result.push({ label: 'Other', items: other })
    return result.filter((g) => g.items.length)
  }, [permissions])

  function selectRole(role) {
    setSelectedId(role.id)
    setDraft(new Set(role.permissions))
  }

  function toggle(code) {
    setDraft((prev) => {
      const next = new Set(prev)
      if (next.has(code)) next.delete(code)
      else next.add(code)
      return next
    })
  }

  async function save() {
    setSaving(true)
    try {
      await axiosClient.put(`/roles/${selected.id}/permissions`, { permissionCodes: [...draft] })
      showToast(`${titleCase(selected.name)} permissions saved — they apply on users' next action`, { type: 'success' })
      await load(selected.name)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to save permissions', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  async function createRole(e) {
    e.preventDefault()
    const name = newRole.name.trim().toUpperCase().replace(/\s+/g, '_')
    if (!/^[A-Z][A-Z0-9_]{1,49}$/.test(name)) {
      setNewError('Use letters, numbers and underscores (e.g. CASHIER)')
      return
    }
    setSaving(true)
    try {
      await axiosClient.post('/roles', { name, description: newRole.description.trim() || null })
      setNewOpen(false)
      setNewRole({ name: '', description: '' })
      showToast(`Role ${titleCase(name)} created — now choose its permissions`, { type: 'success' })
      await load(name)
    } catch (err) {
      setNewError(err.response?.data?.message || 'Failed to create role')
    } finally {
      setSaving(false)
    }
  }

  async function deleteRole() {
    if (!window.confirm(`Delete the ${titleCase(selected.name)} role?`)) return
    try {
      await axiosClient.delete(`/roles/${selected.id}`)
      showToast('Role deleted', { type: 'success' })
      setSelectedId(null)
      await load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to delete role', { type: 'error' })
    }
  }

  if (loading && roles.length === 0) return <div className="h-40 animate-pulse rounded-lg bg-navy-100" />
  if (error) return <ErrorState message={error} />

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Roles & Permissions</h2>
          <p className="text-navy-400">Choose what each role can do. Changes apply to everyone with that role straight away.</p>
        </div>
        <Button
          onClick={() => {
            setNewError(null)
            setNewOpen(true)
          }}
        >
          <Plus size={16} /> New role
        </Button>
      </div>

      <div className="grid gap-6 lg:grid-cols-[16rem_1fr]">
        <nav aria-label="Roles" className="space-y-1">
          {roles.map((role) => (
            <button
              key={role.id}
              type="button"
              onClick={() => selectRole(role)}
              className={`w-full rounded-md px-3 py-2 text-left transition-colors duration-150 ${
                role.id === selectedId ? 'bg-orange-50 text-orange-700' : 'text-navy-600 hover:bg-navy-50'
              }`}
            >
              <span className="flex items-center justify-between gap-2 text-sm font-medium">
                {titleCase(role.name)}
                <span className="text-xs font-normal text-navy-400">{role.permissions.length}</span>
              </span>
              {role.description && <span className="mt-0.5 block text-xs text-navy-400">{role.description}</span>}
            </button>
          ))}
        </nav>

        {selected && (
          <div className="space-y-4 rounded-lg border border-navy-100 bg-white p-5 shadow-sm">
            <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
              <h3 className="flex items-center gap-2 text-lg font-semibold text-navy-800">
                <KeyRound size={18} className="text-navy-400" /> {titleCase(selected.name)}
              </h3>
              <div className="flex gap-2">
                {!SYSTEM_ROLES.includes(selected.name) && (
                  <Button variant="ghost" onClick={deleteRole} className="text-red-600 hover:bg-red-50">
                    <Trash2 size={14} /> Delete role
                  </Button>
                )}
                {!isAdminRole && (
                  <Button onClick={save} loading={saving} disabled={!dirty}>
                    Save changes
                  </Button>
                )}
              </div>
            </div>

            {isAdminRole && (
              <p className="flex items-start gap-2 rounded-md border border-navy-100 bg-navy-50 px-3 py-2 text-sm text-navy-600">
                <Lock size={14} className="mt-0.5 shrink-0" />
                Administrators always have every permission, so nobody can lock themselves out.
              </p>
            )}

            <div className="grid gap-5 md:grid-cols-2">
              {groups.map((group) => (
                <fieldset key={group.label} className="space-y-2">
                  <legend className="mb-1 text-xs font-semibold uppercase tracking-wide text-navy-400">{group.label}</legend>
                  {group.items.map((p) => (
                    <label key={p.code} className="flex cursor-pointer items-start gap-2 rounded-md px-1 py-0.5 hover:bg-navy-50/60">
                      <input
                        type="checkbox"
                        checked={draft.has(p.code)}
                        disabled={isAdminRole}
                        onChange={() => toggle(p.code)}
                        className="mt-0.5 h-4 w-4 rounded border-navy-300 text-orange-500 focus:ring-orange-500"
                      />
                      <span>
                        <span className="block text-sm text-navy-700">{p.description || p.code}</span>
                        <span className="block font-mono text-[11px] text-navy-400">{p.code}</span>
                      </span>
                    </label>
                  ))}
                </fieldset>
              ))}
            </div>
          </div>
        )}
      </div>

      <Modal
        open={newOpen}
        onClose={() => setNewOpen(false)}
        title="New role"
        footer={
          <>
            <Button variant="ghost" onClick={() => setNewOpen(false)} disabled={saving}>
              Cancel
            </Button>
            <Button type="submit" form="new-role-form" loading={saving}>
              Create role
            </Button>
          </>
        }
      >
        <form id="new-role-form" onSubmit={createRole} className="space-y-4">
          <Input
            label="Name"
            value={newRole.name}
            onChange={(e) => setNewRole((r) => ({ ...r, name: e.target.value }))}
            placeholder="e.g. CASHIER"
            error={newError}
          />
          <Input
            label="Description"
            value={newRole.description}
            onChange={(e) => setNewRole((r) => ({ ...r, description: e.target.value }))}
            placeholder="Optional"
          />
        </form>
      </Modal>
    </div>
  )
}
