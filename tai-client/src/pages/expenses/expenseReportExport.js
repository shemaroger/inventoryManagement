import jsPDF from 'jspdf'
import autoTable from 'jspdf-autotable'
import ExcelJS from 'exceljs'
import { NAVY, money, downloadBlob, loadLetterhead, drawLetterhead } from '../reports/pdfLetterhead'
import { PAID_BY_LABEL } from './expenseFormat'

const n = (v) => Number(v ?? 0)

// "Fuel · Paid by Cash · Recorded by Grace" — the filters the report was made with.
export function filterLine(filters) {
  return [filters.category, filters.method && `Paid by ${filters.method}`, filters.recorder && `Recorded by ${filters.recorder}`]
    .filter(Boolean)
    .join(' · ')
}

function fileBase(report) {
  return `Expense-report_${report.from}_to_${report.to}`
}

// The report as a PDF: totals by category (the headline table), by payment and by who recorded
// them, then every expense. action 'print' opens it for printing instead of downloading.
export async function exportExpenseReportPdf(report, filters, action = 'download') {
  const { company, logoDataUrl } = await loadLetterhead()
  const doc = new jsPDF()
  let y = drawLetterhead(doc, { company, logoDataUrl }, 'Expense Report') + 7

  doc.setFontSize(13)
  doc.setTextColor(...NAVY)
  doc.setFont(undefined, 'bold')
  doc.text('Expense Report', 14, y)
  doc.setFont(undefined, 'normal')
  y += 5
  doc.setFontSize(9)
  doc.setTextColor(120)
  doc.text(`Period: ${report.from} to ${report.to}   ·   Generated: ${new Date().toLocaleString()}`, 14, y)
  const f = filterLine(filters)
  if (f) {
    y += 4.5
    doc.text(`Showing: ${f}`, 14, y)
  }

  const opts = {
    theme: 'striped',
    headStyles: { fillColor: NAVY },
    styles: { fontSize: 9 },
    columnStyles: { 1: { halign: 'right' }, 2: { halign: 'right' } },
  }
  const foot = (label, ...cells) => [
    [{ content: label, styles: { fontStyle: 'bold' } }, ...cells.map((c) => ({ content: c, styles: { halign: 'right', fontStyle: 'bold' } }))],
  ]

  autoTable(doc, {
    startY: y + 5,
    head: [['Expense', 'Count', 'Amount (RWF)']],
    body: report.byCategory.map((g) => [g.label, g.count, money(g.paid)]),
    foot: foot('Total', report.count, `${money(report.paid)} RWF`),
    footStyles: { fillColor: [236, 241, 247], textColor: NAVY },
    ...opts,
  })
  if (n(report.vat) > 0) {
    doc.setFontSize(8.5)
    doc.setTextColor(110)
    doc.text(`Includes ${money(report.vat)} VAT reclaimable from RRA; cost to the business ${money(report.net)}.`, 14, doc.lastAutoTable.finalY + 5)
  }

  autoTable(doc, {
    startY: doc.lastAutoTable.finalY + 10,
    head: [['Paid by', 'Count', 'Amount (RWF)']],
    body: report.byMethod.map((g) => [g.label, g.count, money(g.paid)]),
    ...opts,
  })
  autoTable(doc, {
    startY: doc.lastAutoTable.finalY + 6,
    head: [['Recorded by', 'Count', 'Amount (RWF)']],
    body: report.byRecorder.map((g) => [g.label, g.count, money(g.paid)]),
    ...opts,
  })

  autoTable(doc, {
    startY: doc.lastAutoTable.finalY + 10,
    head: [['Date', 'No.', 'Description', 'Category', 'Paid by', 'Recorded by', 'Receipt', 'Amount']],
    body: report.expenses.map((e) => [
      e.expenseDate,
      e.expenseNumber,
      e.payee ? `${e.description} — ${e.payee}` : e.description,
      e.categoryName,
      PAID_BY_LABEL[e.paidMethod],
      e.createdByName ?? '',
      e.receiptCount > 0 ? 'Yes' : 'No',
      money(e.amount),
    ]),
    foot: [
      [
        { content: 'Total', colSpan: 7, styles: { fontStyle: 'bold' } },
        { content: money(report.paid), styles: { halign: 'right', fontStyle: 'bold' } },
      ],
    ],
    footStyles: { fillColor: [236, 241, 247], textColor: NAVY },
    theme: 'striped',
    headStyles: { fillColor: NAVY },
    styles: { fontSize: 7.5, cellPadding: 1.5 },
    columnStyles: { 7: { halign: 'right' }, 2: { cellWidth: 48 } },
  })

  const pages = doc.getNumberOfPages()
  for (let i = 1; i <= pages; i++) {
    doc.setPage(i)
    doc.setFontSize(8)
    doc.setTextColor(150)
    doc.text(`Page ${i} of ${pages}`, doc.internal.pageSize.getWidth() - 14, doc.internal.pageSize.getHeight() - 8, { align: 'right' })
  }

  if (action === 'print') {
    doc.autoPrint()
    const url = doc.output('bloburl')
    window.open(url, '_blank')
  } else {
    doc.save(`${fileBase(report)}.pdf`)
  }
}

export async function exportExpenseReportExcel(report, filters) {
  const { company } = await loadLetterhead()
  const wb = new ExcelJS.Workbook()
  wb.creator = company?.legalName || 'Tai'
  wb.created = new Date()
  const moneyFmt = '#,##0.00'
  const head = (ws, cells) => {
    const row = ws.addRow(cells)
    row.font = { bold: true, color: { argb: 'FFFFFFFF' } }
    row.eachCell((c) => (c.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF102540' } }))
  }

  const s = wb.addWorksheet('Summary')
  s.columns = [{ width: 36 }, { width: 10 }, { width: 18 }]
  s.addRow([company?.legalName || 'Expense Report']).font = { bold: true, size: 14 }
  s.addRow([`Expense report ${report.from} to ${report.to}`])
  const f = filterLine(filters)
  if (f) s.addRow([`Showing: ${f}`])
  s.addRow([])
  const block = (title, groups) => {
    head(s, [title, 'Count', 'Amount (RWF)'])
    groups.forEach((g) => (s.addRow([g.label, g.count, n(g.paid)]).getCell(3).numFmt = moneyFmt))
    const total = s.addRow(['Total', groups.reduce((a, g) => a + g.count, 0), n(report.paid)])
    total.font = { bold: true }
    total.getCell(3).numFmt = moneyFmt
    s.addRow([])
  }
  block('Expense', report.byCategory)
  block('Paid by', report.byMethod)
  block('Recorded by', report.byRecorder)
  if (n(report.vat) > 0) {
    s.addRow(['VAT reclaimable', '', n(report.vat)]).getCell(3).numFmt = moneyFmt
    s.addRow(['Cost to the business', '', n(report.net)]).getCell(3).numFmt = moneyFmt
  }

  const d = wb.addWorksheet('Expenses')
  d.columns = [
    { header: 'Date', width: 12 },
    { header: 'No.', width: 14 },
    { header: 'Description', width: 40 },
    { header: 'Paid to', width: 22 },
    { header: 'Category', width: 26 },
    { header: 'Paid by', width: 14 },
    { header: 'From account', width: 24 },
    { header: 'Receipt no.', width: 14 },
    { header: 'Receipts attached', width: 10 },
    { header: 'Recorded by', width: 22 },
    { header: 'Amount', width: 16 },
    { header: 'VAT', width: 12 },
  ]
  d.getRow(1).font = { bold: true, color: { argb: 'FFFFFFFF' } }
  d.getRow(1).eachCell((c) => (c.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF102540' } }))
  report.expenses.forEach((e) => {
    const row = d.addRow([
      e.expenseDate,
      e.expenseNumber,
      e.description,
      e.payee ?? '',
      e.categoryName,
      PAID_BY_LABEL[e.paidMethod],
      e.paidAccountLabel ?? '',
      e.reference ?? '',
      e.receiptCount,
      e.createdByName ?? '',
      n(e.amount),
      n(e.vatAmount),
    ])
    row.getCell(11).numFmt = moneyFmt
    row.getCell(12).numFmt = moneyFmt
  })
  const total = d.addRow(['Total', '', '', '', '', '', '', '', '', '', n(report.paid), n(report.vat)])
  total.font = { bold: true }
  total.getCell(11).numFmt = moneyFmt
  total.getCell(12).numFmt = moneyFmt
  d.views = [{ state: 'frozen', ySplit: 1 }]

  const buffer = await wb.xlsx.writeBuffer()
  downloadBlob(new Blob([buffer], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }), `${fileBase(report)}.xlsx`)
}
