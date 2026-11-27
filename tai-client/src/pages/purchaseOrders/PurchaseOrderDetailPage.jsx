import { useEffect, useState } from 'react'
import { useParams, Link } from 'react-router-dom'
import { ArrowLeft, PackageCheck, Ban, Send, Undo2, Wallet } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Badge from '../../components/ui/Badge'
import { ErrorState } from '../../components/ui/ListStates'
import { PO_STATUS_VARIANT, PO_STATUS_LABEL } from './statusBadge'
import ReceivePurchaseOrderModal from './ReceivePurchaseOrderModal'
import SupplierPaymentModal from './SupplierPaymentModal'
import ReturnGoodsModal from '../returns/ReturnGoodsModal'
import ReturnsTable from '../returns/ReturnsTable'
import { refundOptions, returnedByLine } from '../returns/returnLabels'
import { downloadDebitNotePdf } from '../returns/returnNotePdf'

export default function PurchaseOrderDetailPage() {
  const { id } = useParams()
  const { can } = useAuth()
  const canManage = can('PURCHASE_MANAGE')
  const canReceive = can('STOCK_RECEIVE')
  const canReturn = can('RETURN_PROCESS')
  const canPay = can('SUPPLIER_PAYMENT_RECORD')
  const { showToast } = useToast()

  const [po, setPo] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [actioning, setActioning] = useState(false)
  const [receiveOpen, setReceiveOpen] = useState(false)
  const [returns, setReturns] = useState([])
  const [returnOpen, setReturnOpen] = useState(false)
  const [savingReturn, setSavingReturn] = useState(false)
  const [downloadingReturnId, setDownloadingReturnId] = useState(null)
  const [payments, setPayments] = useState([])
  const [payOpen, setPayOpen] = useState(false)
  const [paying, setPaying] = useState(false)

  async function load() {
    setLoading(true)
    setError(null)
    try {
      const [poRes, returnsRes, paymentsRes] = await Promise.all([
        axiosClient.get(`/purchase-orders/${id}`),
        axiosClient.get(`/purchase-orders/${id}/returns`),
        axiosClient.get(`/purchase-orders/${id}/payments`).catch(() => ({ data: { data: [] } })),
      ])
      setPo(poRes.data.data)
      setReturns(returnsRes.data.data)
      setPayments(paymentsRes.data.data)
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load purchase order')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    load()
    // Reload when the order id changes; load() is redefined each render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id])

  async function handlePay(body) {
    setPaying(true)
    try {
      await axiosClient.post(`/purchase-orders/${id}/payments`, body)
      showToast('Payment recorded', { type: 'success' })
      setPayOpen(false)
      load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not record the payment', { type: 'error' })
    } finally {
      setPaying(false)
    }
  }

  async function handleSubmitPo() {
    setActioning(true)
    try {
      const res = await axiosClient.patch(`/purchase-orders/${id}/submit`)
      setPo(res.data.data)
      showToast('Purchase order submitted', { type: 'success' })
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to submit', { type: 'error' })
    } finally {
      setActioning(false)
    }
  }

  async function handleCancelPo() {
    if (!window.confirm('Cancel this purchase order?')) return
    setActioning(true)
    try {
      const res = await axiosClient.patch(`/purchase-orders/${id}/cancel`)
      setPo(res.data.data)
      showToast('Purchase order cancelled', { type: 'success' })
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to cancel', { type: 'error' })
    } finally {
      setActioning(false)
    }
  }

  async function handleReceiveSubmit(payload) {
    setActioning(true)
    try {
      const res = await axiosClient.post(`/purchase-orders/${id}/receive`, payload)
      setPo(res.data.data)
      showToast('Goods received', { type: 'success' })
      setReceiveOpen(false)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to record receipt', { type: 'error' })
    } finally {
      setActioning(false)
    }
  }

  async function handleRecordReturn({ lines, ...rest }) {
    setSavingReturn(true)
    try {
      const res = await axiosClient.post(`/purchase-orders/${id}/returns`, {
        ...rest,
        lines: lines.map((l) => ({ purchaseOrderLineId: l.lineId, quantity: l.quantity })),
      })
      showToast(`Return ${res.data.data.returnNumber} recorded`, { type: 'success' })
      setReturnOpen(false)
      load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to record return', { type: 'error' })
    } finally {
      setSavingReturn(false)
    }
  }

  async function handleDownloadDebitNote(r) {
    setDownloadingReturnId(r.id)
    try {
      await downloadDebitNotePdf(r)
    } catch {
      showToast('Failed to generate debit note', { type: 'error' })
    } finally {
      setDownloadingReturnId(null)
    }
  }

  if (loading) {
    return <div className="h-40 animate-pulse rounded-lg bg-navy-100" />
  }

  if (error || !po) {
    return <ErrorState message={error || 'Purchase order not found'} />
  }

  const canSubmit = canManage && po.status === 'DRAFT'
  const canCancel = canManage && po.status !== 'RECEIVED' && po.status !== 'CANCELLED'
  const canReceiveNow = canReceive && (po.status === 'SUBMITTED' || po.status === 'PARTIALLY_RECEIVED')
  const returnedQty = returnedByLine(returns, 'purchaseOrderLineId')
  const returnLines = po.lines.map((l) => ({
    id: l.id,
    productName: l.productName,
    productSku: l.productSku,
    returnable: Number(l.quantityReceived) - (returnedQty[l.id] || 0),
    unitAmount: Number(l.unitCost),
  }))
  const canReturnNow = canReturn && returnLines.some((l) => l.returnable > 0)
  // What's owed on a credit order: goods received plus 18% VAT, less payments and returns
  // credited to the account (the server checks the exact figure).
  const receivedValue = po.lines.reduce((sum, l) => sum + Number(l.quantityReceived) * Number(l.unitCost), 0)
  const paid = payments.reduce((sum, p) => sum + Number(p.amount), 0)
  const credited = returns.reduce((sum, r) => sum + Number(r.creditedAmount || 0), 0)
  const owed = Math.max(Math.round((receivedValue * 1.18 - paid - credited) * 100) / 100, 0)
  const canPayNow = canPay && po.paymentType === 'CREDIT' && owed > 0
  const METHOD = { CASH: 'cash', MOBILE_MONEY: 'mobile money', BANK_TRANSFER: 'bank transfer' }

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div>
        <Link to="/purchase-orders" className="inline-flex items-center gap-1 text-sm text-navy-500 hover:text-navy-700">
          <ArrowLeft size={14} /> Back to purchase orders
        </Link>
      </div>

      <div className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <div className="flex items-center gap-3">
            <h2 className="text-2xl font-bold text-navy-800">Purchase Order #{po.id}</h2>
            <Badge variant={PO_STATUS_VARIANT[po.status]}>{PO_STATUS_LABEL[po.status]}</Badge>
            <Badge variant={po.paymentType === 'CASH' ? 'success' : 'orange'}>{po.paymentType}</Badge>
          </div>
          <p className="text-navy-400">
            {po.supplierName} → {po.warehouseName} · {po.orderDate}
            {po.paymentType === 'CASH' && po.paidMethod && ` · paid by ${METHOD[po.paidMethod]}`}
            {po.paidAccountLabel && ` from ${po.paidAccountLabel}`}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          {canSubmit && (
            <Button onClick={handleSubmitPo} loading={actioning}>
              <Send size={14} /> Submit
            </Button>
          )}
          {canReceiveNow && (
            <Button variant="secondary" onClick={() => setReceiveOpen(true)} disabled={actioning}>
              <PackageCheck size={14} /> Receive
            </Button>
          )}
          {canPayNow && (
            <Button variant="secondary" onClick={() => setPayOpen(true)} disabled={actioning}>
              <Wallet size={14} /> Pay supplier
            </Button>
          )}
          {canReturnNow && (
            <Button variant="secondary" onClick={() => setReturnOpen(true)} disabled={actioning}>
              <Undo2 size={14} /> Return to supplier
            </Button>
          )}
          {canCancel && (
            <Button variant="ghost" onClick={handleCancelPo} disabled={actioning} className="text-red-600 hover:bg-red-50">
              <Ban size={14} /> Cancel
            </Button>
          )}
        </div>
      </div>

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <ul className="divide-y divide-navy-100 sm:hidden">
          {po.lines.map((l) => (
            <li key={l.id} className="px-4 py-3 text-sm">
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <p className="font-medium text-navy-800">{l.productName}</p>
                  <p className="text-xs text-navy-400">{l.productSku}</p>
                </div>
                <p className="shrink-0 tabular-nums font-medium text-navy-800">
                  {(Number(l.quantityOrdered) * Number(l.unitCost)).toFixed(2)}
                </p>
              </div>
              <p className="mt-1 text-xs tabular-nums text-navy-500">
                {l.quantityOrdered} × {Number(l.unitCost).toFixed(2)} · received {l.quantityReceived}
              </p>
            </li>
          ))}
        </ul>
        <div className="hidden overflow-x-auto sm:block">
        <table className="w-full text-left text-sm">
          <thead className="bg-navy-50 text-navy-500">
            <tr>
              <th className="px-4 py-3 font-medium">Product</th>
              <th className="px-4 py-3 font-medium text-right">Ordered</th>
              <th className="px-4 py-3 font-medium text-right">Received</th>
              <th className="px-4 py-3 font-medium text-right">Unit cost</th>
              <th className="px-4 py-3 font-medium text-right">Line total</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-navy-100">
            {po.lines.map((l) => (
              <tr key={l.id}>
                <td className="px-4 py-3">
                  <p className="font-medium text-navy-800">{l.productName}</p>
                  <p className="text-xs text-navy-400">{l.productSku}</p>
                </td>
                <td className="px-4 py-3 text-right tabular-nums text-navy-600">{l.quantityOrdered}</td>
                <td className="px-4 py-3 text-right tabular-nums text-navy-600">{l.quantityReceived}</td>
                <td className="px-4 py-3 text-right tabular-nums text-navy-600">{Number(l.unitCost).toFixed(2)}</td>
                <td className="px-4 py-3 text-right tabular-nums font-medium text-navy-800">
                  {(Number(l.quantityOrdered) * Number(l.unitCost)).toFixed(2)}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        </div>
      </div>

      {po.paymentType === 'CREDIT' && receivedValue > 0 && (
        <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
          <div className="flex items-center justify-between border-b border-navy-100 px-4 py-3">
            <h3 className="text-sm font-semibold text-navy-700">Payments to the supplier</h3>
            <p className="text-sm text-navy-500">
              Still owed <span className="font-semibold tabular-nums text-navy-800">{owed.toFixed(2)}</span>
            </p>
          </div>
          {payments.length === 0 ? (
            <p className="px-4 py-6 text-center text-sm text-navy-400">Nothing paid yet.</p>
          ) : (
            <ul className="divide-y divide-navy-100">
              {payments.map((p) => (
                <li key={p.id} className="flex items-start justify-between gap-3 px-4 py-3 text-sm">
                  <div className="min-w-0">
                    <p className="text-navy-700">
                      {p.paymentDate} · <span className="capitalize">{METHOD[p.paymentMethod] || 'cash'}</span>
                      {p.accountLabel && <span className="text-navy-500"> from {p.accountLabel}</span>}
                    </p>
                    {p.notes && <p className="text-xs text-navy-400">{p.notes}</p>}
                  </div>
                  <p className="shrink-0 font-medium tabular-nums text-navy-800">{Number(p.amount).toFixed(2)}</p>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      <ReturnsTable
        title="Returns to supplier (debit notes)"
        returns={returns}
        onDownload={handleDownloadDebitNote}
        downloadingId={downloadingReturnId}
      />

      <ReturnGoodsModal
        open={returnOpen}
        onClose={() => setReturnOpen(false)}
        onSubmit={handleRecordReturn}
        saving={savingReturn}
        title={`Return to ${po.supplierName} — PO #${po.id}`}
        intro={`Returned goods leave ${po.warehouseName} and are valued at this purchase order's unit cost.`}
        lines={returnLines}
        showCondition={false}
        refundOptions={refundOptions(po.paymentType)}
        refundLabel="Supplier settles by"
        submitLabel="Record return"
      />

      <SupplierPaymentModal open={payOpen} onClose={() => setPayOpen(false)} onSubmit={handlePay} saving={paying} owed={owed} />

      <ReceivePurchaseOrderModal
        open={receiveOpen}
        onClose={() => setReceiveOpen(false)}
        onSubmit={handleReceiveSubmit}
        purchaseOrder={po}
        saving={actioning}
      />
    </div>
  )
}
