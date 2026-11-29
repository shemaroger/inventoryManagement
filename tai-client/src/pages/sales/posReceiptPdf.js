import jsPDF from 'jspdf'
import { money, companyAddressLine } from '../reports/pdfLetterhead'
import { isoDate } from '../../utils/dates'
import { QUOTE_VALID_DAYS, paymentLabel } from './saleDocs'

// A quotation, proforma or invoice laid out for a till receipt printer (80 mm or 58 mm roll):
// one column, black on white, the page exactly as long as its content. It is drawn twice: once
// to measure the length, then on a page of that length.
export function buildPosReceipt(invoice, letterhead, width = 80) {
  const measure = new jsPDF({ unit: 'mm', format: [width, 3000] })
  const length = draw(measure, invoice, letterhead, width)
  const doc = new jsPDF({ unit: 'mm', format: [width, Math.max(length + 6, width + 1)] })
  draw(doc, invoice, letterhead, width)
  const { sale } = invoice
  const number = invoice.invoiceNumber || `Q-${String(sale.id).padStart(6, '0')}`
  return { doc, fileName: `${number}-receipt-${width}mm.pdf` }
}

function draw(doc, invoice, { company, logoDataUrl }, W) {
  const { sale, customer } = invoice
  const small = W < 70
  const M = small ? 2.5 : 4 // side margin
  const inner = W - M * 2
  const base = small ? 7.5 : 8.5
  const isQuote = !invoice.invoiceNumber
  const title = isQuote ? (sale.status === 'CONFIRMED' ? 'PROFORMA INVOICE' : 'QUOTATION') : 'INVOICE'
  let y = 5

  const font = (size, bold = false) => {
    doc.setFontSize(size)
    doc.setFont('helvetica', bold ? 'bold' : 'normal')
    doc.setTextColor(0)
  }
  const lineHeight = (size) => size * 0.42
  const centered = (text, size, bold = false) => {
    font(size, bold)
    doc.splitTextToSize(String(text), inner).forEach((line) => {
      y += lineHeight(size)
      doc.text(line, W / 2, y, { align: 'center' })
    })
  }
  // Label on the left, value on the right; a long value wraps onto the lines below.
  const pair = (label, value, size = base, bold = false) => {
    font(size, bold)
    const labelWidth = doc.getTextWidth(`${label} `)
    const lines = doc.splitTextToSize(String(value ?? ''), Math.max(inner - labelWidth, inner / 2))
    y += lineHeight(size) + 0.6
    doc.text(label, M, y)
    lines.forEach((line, i) => {
      if (i > 0) y += lineHeight(size)
      doc.text(line, W - M, y, { align: 'right' })
    })
  }
  const rule = () => {
    y += 2
    doc.setLineDashPattern([0.8, 0.8], 0)
    doc.setLineWidth(0.2)
    doc.setDrawColor(0)
    doc.line(M, y, W - M, y)
    doc.setLineDashPattern([], 0)
    y += 0.5
  }

  // ---------- Shop ----------
  if (logoDataUrl) {
    const match = /^data:image\/(png|jpeg|jpg|webp);base64,/.exec(logoDataUrl)
    if (match) {
      const size = small ? 11 : 14
      try {
        doc.addImage(logoDataUrl, match[1].toUpperCase(), (W - size) / 2, y, size, size)
        y += size
      } catch {
        // No logo is better than no receipt.
      }
    }
  }
  centered(company?.tradingName || company?.legalName || 'Receipt', base + 2.5, true)
  const address = companyAddressLine(company)
  if (address) centered(address, base - 1)
  const contact = [company?.phone, company?.email].filter(Boolean).join(' · ')
  if (contact) centered(contact, base - 1)
  if (company?.tinNumber) centered(`TIN ${company.tinNumber}`, base - 1)
  rule()

  // ---------- Document ----------
  y += 1
  centered(title, base + 2, true)
  if (sale.status === 'REVERSED') centered('*** REVERSED ***', base + 1, true)
  y += 1
  if (isQuote) {
    const validUntil = new Date(`${sale.saleDate}T00:00:00`)
    validUntil.setDate(validUntil.getDate() + QUOTE_VALID_DAYS)
    pair('No.', `Q-${String(sale.id).padStart(6, '0')}`)
    pair('Date', sale.saleDate)
    pair('Valid until', isoDate(validUntil))
  } else {
    pair('Invoice', invoice.invoiceNumber)
    pair('Date', invoice.invoiceDate)
    pair('Sale', `#${sale.id}`)
  }
  pair('Payment', paymentLabel(sale))
  pair('Customer', customer.name)
  if (customer.phone) pair('Phone', customer.phone)
  rule()

  // ---------- Items ----------
  sale.lines.forEach((l) => {
    font(base, true)
    doc.splitTextToSize(l.productName, inner).forEach((line) => {
      y += lineHeight(base) + 0.4
      doc.text(line, M, y)
    })
    font(base)
    const discount = Number(l.discountPercent) ? `  -${Number(l.discountPercent)}%` : ''
    y += lineHeight(base) + 0.4
    doc.text(`${Number(l.quantity)} x ${money(l.unitPrice)}${discount}`, M + (small ? 0 : 1.5), y)
    doc.text(money(l.lineTotal), W - M, y, { align: 'right' })
    y += 0.8
  })
  rule()

  // ---------- Totals ----------
  pair('Subtotal (excl. VAT)', money(sale.subtotal))
  pair('VAT 18%', money(sale.vatAmount))
  y += 0.8
  pair('TOTAL', money(sale.totalAmount), base + 2.5, true)
  const deposit = Number(sale.depositAmount) || 0
  if (isQuote && deposit > 0) {
    pair('To pay now', money(deposit))
    pair('On account', money(Number(sale.totalAmount) - deposit))
  }
  if (!isQuote) {
    pair('Paid', money(invoice.amountPaid))
    if (Number(invoice.amountCredited) > 0) pair('Credit notes', `-${money(invoice.amountCredited)}`)
    if (Number(invoice.amountRefunded) > 0) pair('Refunded', money(invoice.amountRefunded))
    pair('Balance due', money(invoice.balanceDue), base + 0.5, true)
  }

  if (sale.notes) {
    rule()
    font(base - 0.5)
    doc.splitTextToSize(`Note: ${sale.notes}`, inner).forEach((line) => {
      y += lineHeight(base - 0.5)
      doc.text(line, M, y)
    })
  }
  rule()

  // ---------- Footer ----------
  y += 1
  centered(
    isQuote ? `Valid for ${QUOTE_VALID_DAYS} days. Prices include 18% VAT.` : 'Thank you for your business!',
    base - 0.5,
    isQuote ? false : true,
  )
  centered(`Served by ${sale.createdByName || '—'} · ${sale.warehouseName}`, base - 1.5)
  centered(`Printed ${new Date().toLocaleString()}`, base - 1.5)
  return y
}
