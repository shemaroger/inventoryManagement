import { useEffect, useState } from 'react'
import { useParams, useNavigate, Link } from 'react-router-dom'
import { ArrowLeft, CheckCircle2, PackageCheck, Ban, AlertTriangle, CreditCard, FileText, Undo2, RotateCcw, Pencil, Wallet } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Badge from '../../components/ui/Badge'
import { ErrorState } from '../../components/ui/ListStates'
import { SALE_STATUS_VARIANT, SALE_STATUS_LABEL, PAYMENT_TYPE_VARIANT, PAYMENT_TYPE_LABEL, METHOD_LABEL, paymentKind, isEditable } from './statusBadge'
import SalePaymentModal from './SalePaymentModal'
import { downloadInvoicePdf } from './invoicePdf'
import PrintButton from './PrintButton'
import ReverseSaleModal from './ReverseSaleModal'
import ProfitPanel from './ProfitPanel'
import ReturnGoodsModal from '../returns/ReturnGoodsModal'
import ReturnsTable from '../returns/ReturnsTable'
import { refundOptions, returnedByLine } from '../returns/returnLabels'
import { downloadCreditNotePdf } from '../returns/returnNotePdf'

// "500.00 by mobile money to MTN MoMo · 0788… + 680.00 in cash"
function splitText(parts) {
  return parts
    .map((p) => `${Number(p.amount).toFixed(2)} ${p.method === 'CASH' ? 'in cash' : `by ${METHOD_LABEL[p.method]}`}${p.accountLabel ? ` to ${p.accountLabel}` : ''}`)
    .join(' + ')
}

export default function SaleDetailPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const { can } = useAuth()
  const canManage = can('SALE_CREATE')
  const canOverrideCredit = can('SALE_CREDIT_OVERRIDE')
  const canReturn = can('RETURN_PROCESS')
  const { showToast } = useToast()

  const [sale, setSale] = useState(null)
  const [payments, setPayments] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [actioning, setActioning] = useState(false)
  const [stockWarnings, setStockWarnings] = useState([])
  const [creditBlock, setCreditBlock] = useState(null)
  const [paymentModalOpen, setPaymentModalOpen] = useState(false)
  const [recordingPayment, setRecordingPayment] = useState(false)
  const [downloadingInvoice, setDownloadingInvoice] = useState(false)
  const [returns, setReturns] = useState([])
  const [returnOpen, setReturnOpen] = useState(false)
  const [savingReturn, setSavingReturn] = useState(false)
  const [downloadingReturnId, setDownloadingReturnId] = useState(null)
  const [reverseOpen, setReverseOpen] = useState(false)
  const [reversing, setReversing] = useState(false)
  const [approving, setApproving] = useState(false)

  async function load() {
    setLoading(true)
    setError(null)
    try {
      const [saleRes, paymentsRes, returnsRes] = await Promise.all([
        axiosClient.get(`/sales/${id}`),
        axiosClient.get(`/sales/${id}/payments`),
        axiosClient.get(`/sales/${id}/returns`),
      ])
      setSale(saleRes.data.data)
      setPayments(paymentsRes.data.data)
      setReturns(returnsRes.data.data)
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load sale')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    load()
    // Reload when the sale id changes; load() is redefined each render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id])

  async function handleConfirm() {
    setActioning(true)
    setStockWarnings([])
    try {
      const res = await axiosClient.patch(`/sales/${id}/confirm`)
      setSale(res.data.data.sale)
      if (res.data.data.stockWarnings?.length) {
        setStockWarnings(res.data.data.stockWarnings)
        showToast('Confirmed with stock warnings — review before completing', { type: 'error' })
      } else {
        showToast('Sale confirmed', { type: 'success' })
      }
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to confirm', { type: 'error' })
    } finally {
      setActioning(false)
    }
  }

  async function handleComplete(override = false) {
    setActioning(true)
    setCreditBlock(null)
    try {
      const res = await axiosClient.patch(`/sales/${id}/complete`, null, { params: override ? { override: true } : {} })
      setSale(res.data.data)
      showToast('Sale completed', { type: 'success' })
    } catch (err) {
      const message = err.response?.data?.message || 'Failed to complete'
      if (message.toLowerCase().includes('credit limit') && canOverrideCredit && !override) {
        setCreditBlock(message)
      } else {
        showToast(message, { type: 'error' })
      }
    } finally {
      setActioning(false)
    }
  }

  async function handleApprovePrices(note) {
    setApproving(true)
    try {
      const res = await axiosClient.patch(`/sales/${id}/approve-prices`, { note: note.trim() || null })
      setSale(res.data.data)
      showToast('Prices approved — the sale can now be completed', { type: 'success' })
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to approve the prices', { type: 'error' })
    } finally {
      setApproving(false)
    }
  }

  async function handleCancel() {
    if (!window.confirm('Cancel this sale?')) return
    setActioning(true)
    try {
      const res = await axiosClient.patch(`/sales/${id}/cancel`)
      setSale(res.data.data)
      showToast('Sale cancelled', { type: 'success' })
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to cancel', { type: 'error' })
    } finally {
      setActioning(false)
    }
  }

  async function handleRecordPayment(payload) {
    setRecordingPayment(true)
    try {
      const res = await axiosClient.post(`/sales/${id}/payments`, payload)
      setPayments((prev) => [res.data.data, ...prev])
      showToast('Payment recorded', { type: 'success' })
      setPaymentModalOpen(false)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to record payment', { type: 'error' })
    } finally {
      setRecordingPayment(false)
    }
  }

  async function handleDocument(action, format = 'A4') {
    setDownloadingInvoice(action)
    try {
      await downloadInvoicePdf(id, action, format)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to generate the document', { type: 'error' })
    } finally {
      setDownloadingInvoice(false)
    }
  }

  async function handleRecordReturn({ lines, ...rest }) {
    setSavingReturn(true)
    try {
      const res = await axiosClient.post(`/sales/${id}/returns`, {
        ...rest,
        lines: lines.map((l) => ({ saleLineId: l.lineId, quantity: l.quantity, condition: l.condition })),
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

  async function handleReverse(payload) {
    setReversing(true)
    try {
      const res = await axiosClient.post(`/sales/${id}/reverse`, payload)
      showToast(`Sale reversed by credit note ${res.data.data.returnNumber}`, { type: 'success' })
      setReverseOpen(false)
      load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to reverse sale', { type: 'error' })
    } finally {
      setReversing(false)
    }
  }

  async function handleDownloadCreditNote(r) {
    setDownloadingReturnId(r.id)
    try {
      await downloadCreditNotePdf(r)
    } catch {
      showToast('Failed to generate credit note', { type: 'error' })
    } finally {
      setDownloadingReturnId(null)
    }
  }

  if (loading) {
    return <div className="h-40 animate-pulse rounded-lg bg-navy-100" />
  }

  if (error || !sale) {
    return <ErrorState message={error || 'Sale not found'} />
  }

  const canConfirm = canManage && sale.status === 'QUOTATION'
  const canComplete = canManage && sale.status === 'CONFIRMED'
  const canCancel = canManage && (sale.status === 'QUOTATION' || sale.status === 'CONFIRMED')
  const canPay = can('PAYMENT_RECORD') && sale.status === 'COMPLETED' && sale.paymentType === 'CREDIT'
  const returnedQty = returnedByLine(returns, 'saleLineId')
  const returnLines = sale.lines.map((l) => ({
    id: l.id,
    productName: l.productName,
    productSku: l.productSku,
    returnable: Number(l.quantity) - (returnedQty[l.id] || 0),
    unitAmount: Number(l.unitPrice) * (1 - Number(l.discountPercent) / 100),
  }))
  const canReturnNow = canReturn && sale.status === 'COMPLETED' && returnLines.some((l) => l.returnable > 0)
  const canReverse = can('SALE_REVERSE') && sale.status === 'COMPLETED' && returnLines.some((l) => l.returnable > 0)
  const reversal = returns.find((r) => r.reversal)

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div>
        <Link to="/sales" className="inline-flex items-center gap-1 text-sm text-navy-500 hover:text-navy-700">
          <ArrowLeft size={14} /> Back to sales
        </Link>
      </div>

      <div className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <div className="flex items-center gap-3">
            <h2 className="text-2xl font-bold text-navy-800">Sale #{sale.id}</h2>
            <Badge variant={SALE_STATUS_VARIANT[sale.status]}>{SALE_STATUS_LABEL[sale.status]}</Badge>
            <Badge variant={PAYMENT_TYPE_VARIANT[paymentKind(sale)]}>{PAYMENT_TYPE_LABEL[paymentKind(sale)]}</Badge>
          </div>
          <p className="text-navy-400">
            {sale.customerName} · {sale.warehouseName} · {sale.saleDate}
            {sale.paymentType === 'CASH' && sale.paidWith?.length > 1 && ` · paid ${splitText(sale.paidWith)}`}
            {sale.paymentType === 'CASH' && !(sale.paidWith?.length > 1) && sale.depositMethod && ` · paid by ${METHOD_LABEL[sale.depositMethod]}`}
            {sale.paymentType === 'CASH' && !(sale.paidWith?.length > 1) && sale.depositAccountLabel && ` to ${sale.depositAccountLabel}`}
          </p>
          {sale.invoiceNumber && (
            <p className="mt-1 text-sm text-navy-500">
              Invoice <span className="font-medium text-navy-700">{sale.invoiceNumber}</span> · issued {sale.invoiceDate}
            </p>
          )}
          {sale.notes && <p className="mt-1 text-sm text-navy-500">{sale.notes}</p>}
        </div>
        <div className="flex flex-wrap gap-2">
          {canConfirm && (
            <Button onClick={handleConfirm} loading={actioning}>
              <CheckCircle2 size={14} /> Confirm
            </Button>
          )}
          {canComplete && (
            <Button variant="secondary" onClick={() => handleComplete(false)} loading={actioning}>
              <PackageCheck size={14} /> Complete
            </Button>
          )}
          {canManage && isEditable(sale) && (
            <Button variant="secondary" onClick={() => navigate(`/sales/${sale.id}/edit`)} disabled={actioning}>
              <Pencil size={14} /> Edit
            </Button>
          )}
          {sale.status !== 'CANCELLED' && (
            <>
              <PrintButton
                docName={sale.invoiceNumber ? 'invoice' : sale.status === 'CONFIRMED' ? 'proforma' : 'quotation'}
                onPrint={(format) => handleDocument('print', format)}
                loading={downloadingInvoice === 'print'}
              />
              <Button variant="ghost" onClick={() => handleDocument('download')} loading={downloadingInvoice === 'download'}>
                <FileText size={14} /> Download PDF
              </Button>
            </>
          )}
          {canReturnNow && (
            <Button variant="secondary" onClick={() => setReturnOpen(true)} disabled={actioning}>
              <Undo2 size={14} /> Return items
            </Button>
          )}
          {canPay && (
            <Button variant="secondary" onClick={() => setPaymentModalOpen(true)} disabled={actioning}>
              <CreditCard size={14} /> Record payment
            </Button>
          )}
          {canReverse && (
            <Button variant="ghost" onClick={() => setReverseOpen(true)} disabled={actioning} className="text-red-600 hover:bg-red-50">
              <RotateCcw size={14} /> Reverse sale
            </Button>
          )}
          {canCancel && (
            <Button variant="ghost" onClick={handleCancel} disabled={actioning} className="text-red-600 hover:bg-red-50">
              <Ban size={14} /> Cancel
            </Button>
          )}
        </div>
      </div>

      {isEditable(sale) && Number(sale.depositAmount) > 0 && (
        <div className="flex items-start gap-2 rounded-md border border-navy-200 bg-navy-50 px-4 py-3 text-sm text-navy-700">
          <Wallet size={14} className="mt-0.5 shrink-0 text-orange-600" />
          <p>
            Partial payment: <span className="font-semibold">{Number(sale.depositAmount).toFixed(2)}</span> paid now
            {sale.paidWith?.length > 1 ? ` (${splitText(sale.paidWith)})` : (
              <>
                {' '}by {METHOD_LABEL[sale.depositMethod] || 'cash'}
                {sale.depositAccountLabel && ` to ${sale.depositAccountLabel}`}
              </>
            )}
            , and{' '}
            <span className="font-semibold">{(Number(sale.totalAmount) - Number(sale.depositAmount)).toFixed(2)}</span> on the
            customer's account. It is recorded as received when the sale is completed.
          </p>
        </div>
      )}

      {reversal && (
        <div className="flex items-start gap-2 rounded-md border border-orange-200 bg-orange-50 px-4 py-3 text-sm text-orange-700">
          <RotateCcw size={14} className="mt-0.5 shrink-0" />
          <p>
            Reversed on {reversal.returnDate} by credit note <span className="font-medium">{reversal.returnNumber}</span>
            {reversal.createdByName ? ` (${reversal.createdByName})` : ''} — {reversal.reason}
          </p>
        </div>
      )}

      {stockWarnings.length > 0 && (
        <div className="space-y-1 rounded-md border border-orange-200 bg-orange-50 px-4 py-3 text-sm text-orange-700">
          {stockWarnings.map((w, i) => (
            <p key={i} className="flex items-start gap-2">
              <AlertTriangle size={14} className="mt-0.5 shrink-0" /> {w}
            </p>
          ))}
        </div>
      )}

      {creditBlock && (
        <div className="space-y-2 rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">
          <p className="flex items-start gap-2">
            <AlertTriangle size={14} className="mt-0.5 shrink-0" /> {creditBlock}
          </p>
          <Button variant="danger" onClick={() => handleComplete(true)} loading={actioning} className="text-xs">
            Complete anyway (admin override)
          </Button>
        </div>
      )}

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <ul className="divide-y divide-navy-100 sm:hidden">
          {sale.lines.map((l) => (
            <li key={l.id} className="px-4 py-3">
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <p className="font-medium text-navy-800">{l.productName}</p>
                  <p className="text-xs text-navy-400">{l.productSku}</p>
                </div>
                <p className="shrink-0 tabular-nums font-medium text-navy-800">{Number(l.lineTotal).toFixed(2)}</p>
              </div>
              <p className="mt-1 text-xs tabular-nums text-navy-500">
                {l.quantity} × {Number(l.unitPrice).toFixed(2)}
                {Number(l.discountPercent) > 0 && ` · ${Number(l.discountPercent)}% off`}
              </p>
            </li>
          ))}
        </ul>
        <dl className="space-y-1 border-t border-navy-100 bg-navy-50/60 px-4 py-3 text-sm sm:hidden">
          <div className="flex justify-between gap-2">
            <dt className="text-navy-500">Subtotal</dt>
            <dd className="tabular-nums text-navy-600">{Number(sale.subtotal).toFixed(2)}</dd>
          </div>
          <div className="flex justify-between gap-2">
            <dt className="text-navy-500">VAT (18%)</dt>
            <dd className="tabular-nums text-navy-600">{Number(sale.vatAmount).toFixed(2)}</dd>
          </div>
          <div className="flex justify-between gap-2 border-t border-navy-100 pt-2">
            <dt className="font-medium text-navy-600">Total</dt>
            <dd className="tabular-nums font-bold text-navy-800">{Number(sale.totalAmount).toFixed(2)}</dd>
          </div>
        </dl>
        <div className="hidden overflow-x-auto sm:block">
        <table className="w-full text-left text-sm">
          <thead className="bg-navy-50 text-navy-500">
            <tr>
              <th className="px-4 py-3 font-medium">Product</th>
              <th className="px-4 py-3 font-medium text-right">Quantity</th>
              <th className="px-4 py-3 font-medium text-right">Unit price</th>
              <th className="px-4 py-3 font-medium text-right">Discount</th>
              <th className="px-4 py-3 font-medium text-right">Line total</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-navy-100">
            {sale.lines.map((l) => (
              <tr key={l.id}>
                <td className="px-4 py-3">
                  <p className="font-medium text-navy-800">{l.productName}</p>
                  <p className="text-xs text-navy-400">{l.productSku}</p>
                </td>
                <td className="px-4 py-3 text-right tabular-nums text-navy-600">{l.quantity}</td>
                <td className="px-4 py-3 text-right tabular-nums text-navy-600">{Number(l.unitPrice).toFixed(2)}</td>
                <td className="px-4 py-3 text-right tabular-nums text-navy-600">{Number(l.discountPercent)}%</td>
                <td className="px-4 py-3 text-right tabular-nums font-medium text-navy-800">{Number(l.lineTotal).toFixed(2)}</td>
              </tr>
            ))}
          </tbody>
          <tfoot>
            <tr className="border-t border-navy-100">
              <td colSpan={4} className="px-4 py-2 text-right text-navy-500">Subtotal</td>
              <td className="px-4 py-2 text-right tabular-nums text-navy-600">{Number(sale.subtotal).toFixed(2)}</td>
            </tr>
            <tr>
              <td colSpan={4} className="px-4 py-2 text-right text-navy-500">VAT (18%)</td>
              <td className="px-4 py-2 text-right tabular-nums text-navy-600">{Number(sale.vatAmount).toFixed(2)}</td>
            </tr>
            <tr className="border-t border-navy-100 bg-navy-50">
              <td colSpan={4} className="px-4 py-3 text-right font-medium text-navy-600">Total</td>
              <td className="px-4 py-3 text-right tabular-nums font-bold text-navy-800">{Number(sale.totalAmount).toFixed(2)}</td>
            </tr>
          </tfoot>
        </table>
        </div>
      </div>

      {sale.profit && sale.status !== 'CANCELLED' && (
        <ProfitPanel
          summary={sale.profit}
          lines={sale.lines.map((l) => ({ key: l.id, name: l.productName, profit: l.profit }))}
          canApprove={can('SALE_PRICE_APPROVE')}
          onApprove={handleApprovePrices}
          approving={approving}
        />
      )}

      {sale.paymentType === 'CREDIT' && (
        <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
          <div className="border-b border-navy-100 px-4 py-3">
            <h3 className="text-sm font-semibold text-navy-700">Payments</h3>
          </div>
          {payments.length === 0 ? (
            <p className="px-4 py-6 text-center text-sm text-navy-400">No payments recorded yet.</p>
          ) : (
            <>
            <ul className="divide-y divide-navy-100 sm:hidden">
              {payments.map((p) => (
                <li key={p.id} className="flex items-start justify-between gap-3 px-4 py-3 text-sm">
                  <div className="min-w-0">
                    <p className="text-navy-700">{p.paymentDate} · {METHOD_LABEL[p.paymentMethod] || p.paymentMethod}</p>
                    {p.accountLabel && <p className="text-xs text-navy-500">to {p.accountLabel}</p>}
                    {p.notes && <p className="text-xs text-navy-400">{p.notes}</p>}
                  </div>
                  <p className="shrink-0 tabular-nums font-medium text-navy-800">{Number(p.amount).toFixed(2)}</p>
                </li>
              ))}
            </ul>
            <div className="hidden overflow-x-auto sm:block">
            <table className="w-full text-left text-sm">
              <thead className="bg-navy-50 text-navy-500">
                <tr>
                  <th className="px-4 py-3 font-medium">Date</th>
                  <th className="px-4 py-3 font-medium">Method</th>
                  <th className="px-4 py-3 font-medium">Notes</th>
                  <th className="px-4 py-3 font-medium text-right">Amount</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-navy-100">
                {payments.map((p) => (
                  <tr key={p.id}>
                    <td className="px-4 py-3 text-navy-600">{p.paymentDate}</td>
                    <td className="px-4 py-3 text-navy-600">
                      <span className="capitalize">{METHOD_LABEL[p.paymentMethod] || p.paymentMethod}</span>
                      {p.accountLabel && <span className="block text-xs text-navy-400">to {p.accountLabel}</span>}
                    </td>
                    <td className="px-4 py-3 text-navy-600">{p.notes || '—'}</td>
                    <td className="px-4 py-3 text-right tabular-nums font-medium text-navy-800">{Number(p.amount).toFixed(2)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            </div>
            </>
          )}
        </div>
      )}

      <ReturnsTable
        title="Returns (credit notes)"
        returns={returns}
        onDownload={handleDownloadCreditNote}
        downloadingId={downloadingReturnId}
      />

      <ReturnGoodsModal
        open={returnOpen}
        onClose={() => setReturnOpen(false)}
        onSubmit={handleRecordReturn}
        saving={savingReturn}
        title={`Customer return — ${sale.invoiceNumber || `Sale #${sale.id}`}`}
        intro="Choose what the customer brought back. Items marked 'Back to stock' return to this sale's warehouse; damaged items are written off."
        lines={returnLines}
        showCondition
        refundOptions={refundOptions(sale.paymentType)}
        refundLabel="Settle with customer by"
        submitLabel="Record return"
      />

      <ReverseSaleModal
        open={reverseOpen}
        onClose={() => setReverseOpen(false)}
        onSubmit={handleReverse}
        saving={reversing}
        sale={sale}
      />

      <SalePaymentModal
        open={paymentModalOpen}
        onClose={() => setPaymentModalOpen(false)}
        onSubmit={handleRecordPayment}
        saving={recordingPayment}
      />
    </div>
  )
}
