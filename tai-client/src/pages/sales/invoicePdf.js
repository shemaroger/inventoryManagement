import jsPDF from 'jspdf'
import autoTable from 'jspdf-autotable'
import axiosClient from '../../api/axiosClient'
import { NAVY, ORANGE, money, loadLetterhead, drawLetterhead } from '../reports/pdfLetterhead'
import { isoDate } from '../../utils/dates'

const QUOTE_VALID_DAYS = 14

const paymentLabel = (sale) =>
  sale.paymentType === 'CASH' ? 'Cash' : Number(sale.depositAmount) > 0 ? 'Partial' : 'Credit'

// Sends the finished PDF to the printer via a hidden frame (no pop-up to be blocked).
function printPdf(doc) {
  const url = URL.createObjectURL(doc.output('blob'))
  const frame = document.createElement('iframe')
  frame.style.cssText = 'position:fixed;right:0;bottom:0;width:0;height:0;border:0'
  frame.src = url
  frame.onload = () => {
    frame.contentWindow.focus()
    frame.contentWindow.print()
    setTimeout(() => {
      frame.remove()
      URL.revokeObjectURL(url)
    }, 60_000)
  }
  document.body.appendChild(frame)
}

// Builds the document from GET /sales/{id}/invoice (not from whatever the page has in memory) so
// the printed amounts, paid-to-date and balance always match the server's records. Before
// completion the same data prints as a QUOTATION (or PROFORMA INVOICE once confirmed).
// `action`: 'download' saves the PDF, 'print' opens the print dialog.
export async function downloadInvoicePdf(saleId, action = 'download') {
  const [invoiceRes, letterhead] = await Promise.all([
    axiosClient.get(`/sales/${saleId}/invoice`),
    loadLetterhead(),
  ])
  const invoice = invoiceRes.data.data
  const { sale, customer } = invoice
  const isQuote = !invoice.invoiceNumber
  const title = isQuote ? (sale.status === 'CONFIRMED' ? 'PROFORMA INVOICE' : 'QUOTATION') : 'INVOICE'
  const quoteNumber = `Q-${String(sale.id).padStart(6, '0')}`
  const deposit = Number(sale.depositAmount) || 0

  const doc = new jsPDF()
  const pageWidth = doc.internal.pageSize.getWidth()
  let cursorY = drawLetterhead(doc, letterhead, isQuote ? 'Quotation' : 'Invoice')

  // ---------- Title + invoice meta (right) ----------
  cursorY += 9
  doc.setFontSize(18)
  doc.setTextColor(...NAVY)
  doc.setFont(undefined, 'bold')
  doc.text(title, 14, cursorY)
  if (sale.status === 'REVERSED') {
    doc.setTextColor(200, 30, 30)
    doc.text('REVERSED', 14 + doc.getTextWidth(title) + 6, cursorY)
  }
  doc.setFont(undefined, 'normal')

  const validUntil = new Date(`${sale.saleDate}T00:00:00`)
  validUntil.setDate(validUntil.getDate() + QUOTE_VALID_DAYS)
  const meta = isQuote
    ? [
        ['Quotation no.', quoteNumber],
        ['Date', sale.saleDate],
        ['Valid until', isoDate(validUntil)],
        ['Payment', paymentLabel(sale)],
      ]
    : [
        ['Invoice no.', invoice.invoiceNumber],
        ['Invoice date', invoice.invoiceDate],
        ['Sale no.', `#${sale.id}`],
        ['Payment', paymentLabel(sale)],
      ]
  doc.setFontSize(9)
  meta.forEach(([label, value], i) => {
    const y = cursorY - 4 + i * 5
    doc.setTextColor(120)
    doc.text(label, pageWidth - 70, y)
    doc.setTextColor(...NAVY)
    doc.text(String(value ?? ''), pageWidth - 14, y, { align: 'right' })
  })

  // ---------- Bill to ----------
  cursorY += 10
  doc.setFontSize(9)
  doc.setTextColor(120)
  doc.text('BILL TO', 14, cursorY)
  cursorY += 5
  doc.setFontSize(11)
  doc.setTextColor(...NAVY)
  doc.setFont(undefined, 'bold')
  doc.text(customer.name, 14, cursorY)
  doc.setFont(undefined, 'normal')
  doc.setFontSize(9)
  doc.setTextColor(90)
  const customerLines = [
    customer.contactPerson ? `Attn: ${customer.contactPerson}` : null,
    customer.address,
    [customer.phone, customer.email].filter(Boolean).join('  ·  ') || null,
  ].filter(Boolean)
  customerLines.forEach((line) => {
    cursorY += 4.5
    doc.text(line, 14, cursorY)
  })

  // ---------- Lines ----------
  autoTable(doc, {
    startY: Math.max(cursorY + 8, 70),
    head: [['#', 'Product', 'SKU', 'Qty', 'Unit price', 'Disc.', 'Amount']],
    body: sale.lines.map((l, i) => [
      i + 1,
      l.productName,
      l.productSku,
      Number(l.quantity),
      money(l.unitPrice),
      Number(l.discountPercent) ? `${Number(l.discountPercent)}%` : '—',
      money(l.lineTotal),
    ]),
    theme: 'striped',
    headStyles: { fillColor: NAVY },
    styles: { fontSize: 9 },
    columnStyles: {
      0: { cellWidth: 8 },
      3: { halign: 'right' },
      4: { halign: 'right' },
      5: { halign: 'right' },
      6: { halign: 'right' },
    },
    // columnStyles only reach body cells — align the numeric headers with their values too.
    didParseCell: (data) => {
      if (data.section === 'head' && data.column.index >= 3) data.cell.styles.halign = 'right'
    },
  })

  // ---------- Totals ----------
  const quoteTotals = [
    ['Subtotal (excl. VAT)', money(sale.subtotal)],
    ['VAT (18%)', money(sale.vatAmount)],
    ['Total', money(sale.totalAmount)],
    ...(deposit > 0
      ? [
          ['To pay now', money(deposit)],
          ['Balance on account', money(Number(sale.totalAmount) - deposit)],
        ]
      : []),
  ]
  const totals = isQuote ? quoteTotals : [
    ['Subtotal (excl. VAT)', money(sale.subtotal)],
    ['VAT (18%)', money(sale.vatAmount)],
    ['Total', money(sale.totalAmount)],
    ['Amount paid', money(invoice.amountPaid)],
    // Returns after the sale: credit notes settled against the account reduce the balance;
    // cash/bank refunds are listed for the record.
    ...(Number(invoice.amountCredited) > 0 ? [['Credit notes', `-${money(invoice.amountCredited)}`]] : []),
    ...(Number(invoice.amountRefunded) > 0 ? [['Refunded on returns', money(invoice.amountRefunded)]] : []),
    ['Balance due', money(invoice.balanceDue)],
  ]
  autoTable(doc, {
    startY: doc.lastAutoTable.finalY + 4,
    body: totals,
    theme: 'plain',
    tableWidth: 80,
    margin: { left: pageWidth - 14 - 80 },
    styles: { fontSize: 9, cellPadding: 1.5 },
    columnStyles: { 0: { textColor: 90 }, 1: { halign: 'right', textColor: NAVY } },
    didParseCell: (data) => {
      const label = data.row.raw[0]
      if (label === 'Total' || label === 'Balance due' || label === 'Balance on account') {
        data.cell.styles.fontStyle = 'bold'
        data.cell.styles.fontSize = 10
      }
      if (label === 'Balance due' && Number(invoice.balanceDue) > 0) {
        data.cell.styles.textColor = ORANGE
      }
    },
  })

  // ---------- Notes + footer ----------
  const noteY = doc.lastAutoTable.finalY + 10
  if (sale.notes) {
    doc.setFontSize(9)
    doc.setTextColor(120)
    doc.text('Notes', 14, noteY)
    doc.setTextColor(60)
    doc.text(doc.splitTextToSize(sale.notes, pageWidth - 28), 14, noteY + 5)
  }

  const pageHeight = doc.internal.pageSize.getHeight()
  doc.setFontSize(8)
  doc.setTextColor(140)
  doc.text(
    `Issued by ${sale.createdByName || '—'} · ${sale.warehouseName} · Generated ${new Date().toLocaleString()}`,
    14,
    pageHeight - 10,
  )
  doc.text(
    isQuote ? `Valid for ${QUOTE_VALID_DAYS} days. Prices include 18% VAT.` : 'Thank you for your business.',
    pageWidth - 14,
    pageHeight - 10,
    { align: 'right' },
  )

  if (action === 'print') printPdf(doc)
  else doc.save(`${isQuote ? quoteNumber : invoice.invoiceNumber}.pdf`)
}
