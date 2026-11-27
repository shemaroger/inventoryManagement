import { useEffect, useMemo, useState } from 'react'
import { ArrowDown, ArrowUp, Building, Copy, Download, Eye, Pencil, Plus, TrendingDown } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import TableSearchInput from '../../components/ui/TableSearchInput'
import { SkeletonRows } from '../../components/ui/Skeleton'
import { EmptyState, ErrorState } from '../../components/ui/ListStates'
import { TablePagination } from '../../components/ui/Table'
import usePagedList from '../../hooks/usePagedList'
import AssetFormModal from './AssetFormModal'
import RowActionsMenu from '../../components/ui/RowActionsMenu'
import AssetDrawer from './AssetDrawer'
import { STATUS, money, monthLabel } from './assetFormat'
import { todayIso } from '../../utils/dates'

const COLUMNS = [
  ['assetNumber', 'No.'],
  ['name', 'Asset'],
  ['categoryLabel', 'Kind'],
  ['acquisitionDate', 'Acquired'],
  ['cost', 'Cost', true],
  ['bookValue', 'Book value', true],
  ['status', 'Status'],
]

const csvCell = (v) => {
  const s = v == null ? '' : String(v)
  return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s
}

// The assets shown, as a CSV file Excel opens.
function exportCsv(rows) {
  const header = ['No.', 'Name', 'Kind', 'Serial / plate', 'Location', 'Used by', 'Acquired', 'How', 'Cost', 'Useful life (months)',
    'Depreciation a month', 'Depreciated so far', 'Book value', 'Status', 'Disposed on', 'Sold for']
  const lines = rows.map((a) =>
    [a.assetNumber, a.name, a.categoryLabel, a.serialNumber, a.location, a.assignedTo, a.acquisitionDate,
      a.funding === 'PAID' ? 'Bought' : 'Already owned', a.cost, a.usefulLifeMonths, a.monthlyDepreciation,
      a.accumulatedDepreciation, a.bookValue, STATUS[a.status][1], a.disposalDate, a.disposalProceeds].map(csvCell).join(','),
  )
  const blob = new Blob(['\ufeff' + [header.join(','), ...lines].join('\n')], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `fixed-assets-${todayIso()}.csv`
  link.click()
  URL.revokeObjectURL(url)
}

function Stat({ label, value, hint }) {
  return (
    <div className="rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
      <p className="text-sm text-navy-500">{label}</p>
      <p className="mt-1 text-2xl font-bold tabular-nums text-navy-800">{value}</p>
      {hint && <p className="mt-0.5 text-xs text-navy-400">{hint}</p>}
    </div>
  )
}

// The fixed asset register: what the business owns for long-term use, what it's worth now, and
// the monthly depreciation that brings that value down.
export default function FixedAssetsPage() {
  const { can } = useAuth()
  const canManage = can('ASSET_MANAGE')
  const { showToast } = useToast()

  const [assets, setAssets] = useState([])
  const [summary, setSummary] = useState(null)
  const [categories, setCategories] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [reloadKey, setReloadKey] = useState(0)
  const [status, setStatus] = useState('IN_USE')
  const [category, setCategory] = useState('')
  const [search, setSearch] = useState('')
  const [formMode, setFormMode] = useState(null) // null | 'create' | 'edit' | 'duplicate'
  const [formAsset, setFormAsset] = useState(null)
  const [sort, setSort] = useState({ key: 'acquisitionDate', dir: 'desc' })
  const [openId, setOpenId] = useState(null)
  const [posting, setPosting] = useState(false)

  useEffect(() => {
    axiosClient.get('/fixed-assets/categories').then((res) => setCategories(res.data.data)).catch(() => {})
  }, [])

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    Promise.all([axiosClient.get('/fixed-assets'), axiosClient.get('/fixed-assets/summary')])
      .then(([list, sum]) => {
        if (cancelled) return
        setAssets(list.data.data)
        setSummary(sum.data.data)
        setError(null)
      })
      .catch((err) => !cancelled && setError(err.response?.data?.message || 'Could not load fixed assets'))
      .finally(() => !cancelled && setLoading(false))
    return () => {
      cancelled = true
    }
  }, [reloadKey])

  const reload = () => setReloadKey((k) => k + 1)

  function openForm(mode, asset = null) {
    setFormAsset(asset)
    setFormMode(mode)
  }

  function toggleSort(key) {
    setSort((s) => (s.key === key ? { key, dir: s.dir === 'asc' ? 'desc' : 'asc' } : { key, dir: 'asc' }))
  }

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase()
    const numeric = COLUMNS.find(([k]) => k === sort.key)?.[2]
    const rows = assets.filter(
      (a) =>
        (!status || a.status === status) &&
        (!category || a.category === category) &&
        (!q || [a.name, a.assetNumber, a.serialNumber, a.location, a.assignedTo].some((v) => v && v.toLowerCase().includes(q))),
    )
    const dir = sort.dir === 'asc' ? 1 : -1
    return [...rows].sort((x, y) => {
      const a = x[sort.key]
      const b = y[sort.key]
      if (numeric) return (Number(a) - Number(b)) * dir
      return String(a ?? '').localeCompare(String(b ?? ''), undefined, { numeric: true }) * dir
    })
  }, [assets, status, category, search, sort])
  const { page, setPage, totalPages, pageItems } = usePagedList(filtered, 15)

  async function postDepreciation() {
    setPosting(true)
    try {
      const res = await axiosClient.post('/fixed-assets/depreciation/run', null, { params: { month: summary.pendingMonth } })
      showToast(`Depreciation for ${monthLabel(res.data.data.month)} posted: ${money(res.data.data.total)}`, { type: 'success' })
      reload()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not post depreciation', { type: 'error' })
    } finally {
      setPosting(false)
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Fixed Assets</h2>
          <p className="text-navy-400">Vehicles, computers, furniture, buildings… what they cost, what they're worth now, and their monthly depreciation.</p>
        </div>
        <div className="flex shrink-0 gap-2">
          <Button variant="secondary" onClick={() => exportCsv(filtered)} disabled={filtered.length === 0}>
            <Download size={16} /> Export
          </Button>
          {canManage && (
            <Button onClick={() => openForm('create')}>
              <Plus size={16} /> Register asset
            </Button>
          )}
        </div>
      </div>

      {summary?.pendingMonth && (
        <div className="flex flex-col gap-3 rounded-lg border border-orange-200 bg-orange-50/60 px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
          <p className="flex items-center gap-2 text-sm text-navy-800">
            <TrendingDown size={16} className="text-orange-600" />
            Depreciation for <span className="font-semibold">{monthLabel(summary.pendingMonth)}</span> hasn't been posted yet:{' '}
            <span className="font-semibold tabular-nums">{money(summary.pendingAmount)}</span>
          </p>
          {canManage && (
            <Button onClick={postDepreciation} loading={posting}>
              Post it now
            </Button>
          )}
        </div>
      )}

      {summary && (
        <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
          <Stat label="Assets in use" value={summary.inUse} hint={summary.lastDepreciatedMonth ? `Depreciated to ${monthLabel(summary.lastDepreciatedMonth)}` : 'No depreciation posted yet'} />
          <Stat label="Cost" value={money(summary.cost)} />
          <Stat label="Book value" value={money(summary.bookValue)} hint={`${money(summary.accumulatedDepreciation)} depreciated so far`} />
          <Stat label="Depreciation a month" value={money(summary.monthlyDepreciation)} hint="Posted automatically on the 1st" />
        </div>
      )}

      <div className="flex flex-wrap items-center gap-3">
        <TableSearchInput value={search} onChange={setSearch} placeholder="Search name, number, serial, location…" className="w-full sm:w-72" />
        <select value={status} onChange={(e) => setStatus(e.target.value)} aria-label="Status" className="rounded-md border border-navy-200 bg-white px-3 py-2 text-sm text-navy-700">
          <option value="IN_USE">In use</option>
          <option value="DISPOSED">Disposed</option>
          <option value="VOIDED">Deleted</option>
          <option value="">All</option>
        </select>
        <select value={category} onChange={(e) => setCategory(e.target.value)} aria-label="Kind" className="rounded-md border border-navy-200 bg-white px-3 py-2 text-sm text-navy-700">
          <option value="">All kinds</option>
          {categories.map((c) => (
            <option key={c.code} value={c.code}>
              {c.label}
            </option>
          ))}
        </select>
      </div>

      {error && <ErrorState message={error} />}

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <ul className="divide-y divide-navy-100 sm:hidden">
          {!loading &&
            pageItems.map((a) => (
              <li key={a.id}>
                <button type="button" onClick={() => setOpenId(a.id)} className="flex w-full items-start justify-between gap-3 px-4 py-3 text-left">
                  <div className="min-w-0">
                    <p className="truncate font-medium text-navy-800">{a.name}</p>
                    <p className="truncate text-xs text-navy-500">
                      {a.assetNumber} · {a.categoryLabel}
                    </p>
                  </div>
                  <div className="shrink-0 text-right">
                    <p className="font-medium tabular-nums text-navy-800">{money(a.bookValue)}</p>
                    <Badge variant={STATUS[a.status][0]}>{STATUS[a.status][1]}</Badge>
                  </div>
                </button>
              </li>
            ))}
        </ul>
        <div className="hidden overflow-x-auto sm:block">
          <table className="w-full text-left text-sm">
            <thead className="bg-navy-50 text-navy-500">
              <tr>
                {COLUMNS.map(([key, label, numeric]) => (
                  <th
                    key={key}
                    className={`px-4 py-3 font-medium ${numeric ? 'text-right' : ''}`}
                    aria-sort={sort.key === key ? (sort.dir === 'asc' ? 'ascending' : 'descending') : 'none'}
                  >
                    <button type="button" onClick={() => toggleSort(key)} className="inline-flex items-center gap-1 hover:text-navy-800">
                      {label}
                      {sort.key === key && (sort.dir === 'asc' ? <ArrowUp size={12} /> : <ArrowDown size={12} />)}
                    </button>
                  </th>
                ))}
                <th className="w-12 px-4 py-3" />
              </tr>
            </thead>
            {loading ? (
              <SkeletonRows rows={5} columns={8} />
            ) : (
              <tbody className="divide-y divide-navy-100">
                {pageItems.map((a) => (
                  <tr key={a.id} onClick={() => setOpenId(a.id)} className="cursor-pointer hover:bg-navy-50/60">
                    <td className="whitespace-nowrap px-4 py-3 text-navy-500">{a.assetNumber}</td>
                    <td className="px-4 py-3">
                      <p className="font-medium text-navy-800">{a.name}</p>
                      {(a.serialNumber || a.location || a.assignedTo) && (
                        <p className="text-xs text-navy-400">{[a.serialNumber, a.location, a.assignedTo].filter(Boolean).join(' · ')}</p>
                      )}
                    </td>
                    <td className="px-4 py-3 text-navy-600">{a.categoryLabel}</td>
                    <td className="whitespace-nowrap px-4 py-3 text-navy-600">{a.acquisitionDate}</td>
                    <td className="whitespace-nowrap px-4 py-3 text-right tabular-nums text-navy-600">{money(a.cost)}</td>
                    <td className="whitespace-nowrap px-4 py-3 text-right font-medium tabular-nums text-navy-800">{money(a.bookValue)}</td>
                    <td className="px-4 py-3">
                      <Badge variant={STATUS[a.status][0]}>{STATUS[a.status][1]}</Badge>
                    </td>
                    <td className="px-4 py-3 text-right" onClick={(e) => e.stopPropagation()}>
                      <RowActionsMenu
                        label={`Actions for ${a.name}`}
                        items={[
                          { label: 'View', icon: <Eye size={14} />, onClick: () => setOpenId(a.id) },
                          ...(canManage && a.status !== 'VOIDED' ? [{ label: 'Edit', icon: <Pencil size={14} />, onClick: () => openForm('edit', a) }] : []),
                          ...(canManage ? [{ label: 'Duplicate', icon: <Copy size={14} />, onClick: () => openForm('duplicate', a) }] : []),
                        ]}
                      />
                    </td>
                  </tr>
                ))}
              </tbody>
            )}
          </table>
        </div>
        {!loading && !error && filtered.length === 0 && (
          <EmptyState
            icon={Building}
            title={assets.length === 0 ? 'No fixed assets yet' : 'Nothing matches'}
            description={assets.length === 0 ? 'Register vehicles, computers, furniture and buildings — including ones the business already owns.' : 'Try another filter.'}
          />
        )}
        {!loading && filtered.length > 15 && <TablePagination page={page} totalPages={totalPages} onPageChange={setPage} />}
      </div>

      <AssetFormModal open={formMode !== null} mode={formMode || 'create'} asset={formAsset} onClose={() => setFormMode(null)} onSaved={reload} categories={categories} />
      <AssetDrawer
        assetId={openId}
        refreshKey={reloadKey}
        onClose={() => setOpenId(null)}
        onChanged={reload}
        onEdit={(a) => openForm('edit', a)}
        onDuplicate={(a) => openForm('duplicate', a)}
        canManage={canManage}
      />
    </div>
  )
}
