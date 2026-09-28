import jsPDF from 'jspdf'
import autoTable from 'jspdf-autotable'
import { NAVY, money, loadLetterhead, drawLetterhead } from '../reports/pdfLetterhead'
import { REFUND_METHOD_LABEL, CONDITION_LABEL, settlementLabel } from './returnLabels'

// Credit note (customer return) or debit note (return to supplier), from the return as saved
// by the server — same letterhead as invoices.
async function renderNote({ heading, number, meta, partyLabel, partyName, head, body, totals, reason, filename }) {
  const letterhead = await loadLetterhead()
  const doc = new jsPDF()
  const pageWidth = doc.internal.pageSize.getWidth()
  let cursorY = drawLetterhead(doc, letterhead, heading)

  cursorY += 9
  doc.setFontSize(18)
  doc.setTextColor(...NAVY)
  doc.setFont(undefined, 'bold')
  doc.text(heading.toUpperCase(), 14, cursorY)
  doc.setFont(undefined, 'normal')

  doc.setFontSize(9)
  ;[['Number', number], ...meta].forEach(([label, value], i) => {
    const y = cursorY - 4 + i * 5
    doc.setTextColor(120)
    doc.text(label, pageWidth - 95, y) // wide enough for a split settlement like 'Account credit + Bank transfer'
    doc.setTextColor(...NAVY)
    doc.text(String(value ?? ''), pageWidth - 14, y, { align: 'right' })
  })

  cursorY += 10
  doc.setTextColor(120)
  doc.text(partyLabel, 14, cursorY)
  cursorY += 5
  doc.setFontSize(11)
  doc.setTextColor(...NAVY)
  doc.setFont(undefined, 'bold')
  doc.text(partyName, 14, cursorY)
  doc.setFont(undefined, 'normal')

  autoTable(doc, {
    startY: Math.max(cursorY + 10, 66),
    head: [head],
    body,
    theme: 'striped',
    headStyles: { fillColor: NAVY },
    styles: { fontSize: 9 },
    columnStyles: Object.fromEntries(head.map((_, i) => [i, i >= head.length - 3 ? { halign: 'right' } : {}])),
    didParseCell: (data) => {
      if (data.section === 'head' && data.column.index >= head.length - 3) data.cell.styles.halign = 'right'
    },
  })

  autoTable(doc, {
    startY: doc.lastAutoTable.finalY + 4,
    body: totals,
    theme: 'plain',
    tableWidth: 80,
    margin: { left: pageWidth - 14 - 80 },
    styles: { fontSize: 9, cellPadding: 1.5 },
    columnStyles: { 0: { textColor: 90 }, 1: { halign: 'right', textColor: NAVY } },
    didParseCell: (data) => {
      if (data.row.index === totals.length - 1) {
        data.cell.styles.fontStyle = 'bold'
        data.cell.styles.fontSize = 10
      }
    },
  })

  const noteY = doc.lastAutoTable.finalY + 10
  doc.setFontSize(9)
  doc.setTextColor(120)
  doc.text('Reason', 14, noteY)
  doc.setTextColor(60)
  doc.text(doc.splitTextToSize(reason, pageWidth - 28), 14, noteY + 5)

  doc.setFontSize(8)
  doc.setTextColor(140)
  doc.text(`Generated ${new Date().toLocaleString()}`, 14, doc.internal.pageSize.getHeight() - 10)

  doc.save(filename)
}

export function downloadCreditNotePdf(r) {
  return renderNote({
    heading: 'Credit note',
    number: r.returnNumber,
    meta: [
      ['Date', r.returnDate],
      ['Original invoice', r.saleInvoiceNumber || `Sale #${r.saleId}`],
      ...(r.reversal ? [['Type', 'Full reversal of invoice']] : []),
      ['Settled by', settlementLabel(r)],
    ],
    partyLabel: 'CUSTOMER',
    partyName: r.customerName,
    head: ['Product', 'SKU', 'Condition', 'Qty', 'Unit price', 'Amount'],
    body: r.lines.map((l) => [
      l.productName,
      l.productSku,
      CONDITION_LABEL[l.condition],
      Number(l.quantity),
      money(l.unitPrice) + (Number(l.discountPercent) ? ` (-${Number(l.discountPercent)}%)` : ''),
      money(l.lineTotal),
    ]),
    totals: [
      ['Subtotal (excl. VAT)', money(r.subtotal)],
      ['VAT (18%)', money(r.vatAmount)],
      // Only spelled out when split (a reversal of a part-paid credit sale); otherwise the
      // "Settled by" line above already says where the whole amount went.
      ...(Number(r.creditedAmount) > 0 && Number(r.refundedAmount) > 0
        ? [
            ['Credited to account', money(r.creditedAmount)],
            [`Refunded (${REFUND_METHOD_LABEL[r.refundMethod]})`, money(r.refundedAmount)],
          ]
        : []),
      ['Total credited', money(r.totalAmount)],
    ],
    reason: r.reason,
    filename: `${r.returnNumber}.pdf`,
  })
}

export function downloadDebitNotePdf(r) {
  return renderNote({
    heading: 'Debit note',
    number: r.returnNumber,
    meta: [
      ['Date', r.returnDate],
      ['Purchase order', `PO #${r.purchaseOrderId}`],
      ['Settled by', REFUND_METHOD_LABEL[r.refundMethod]],
    ],
    partyLabel: 'SUPPLIER',
    partyName: r.supplierName,
    head: ['Product', 'SKU', 'Qty', 'Unit cost', 'Amount'],
    body: r.lines.map((l) => [l.productName, l.productSku, Number(l.quantity), money(l.unitCost), money(l.lineTotal)]),
    totals: [
      ['Subtotal (excl. VAT)', money(r.subtotal)],
      ['VAT (18%)', money(r.vatAmount)],
      ['Total', money(r.totalAmount)],
    ],
    reason: r.reason,
    filename: `${r.returnNumber}.pdf`,
  })
}
