import jsPDF from 'jspdf'
import autoTable from 'jspdf-autotable'
import ExcelJS from 'exceljs'
import { NAVY, downloadBlob, loadLetterhead, drawLetterhead } from '../reports/pdfLetterhead'
import { change, formatCell, isNumeric } from './reportFormat'

const fileName = (report) => `${report.title.replace(/[^A-Za-z0-9]+/g, '-')}${report.from ? `_${report.from}_to_${report.to}` : ''}`

// Any report from the catalogue as a PDF: letterhead, title, period, filters, the table with its
// totals row, and the notes. Wide reports go landscape. action 'print' opens it for printing.
export async function exportReportPdf(report, filterText, action = 'download') {
  const { company, logoDataUrl } = await loadLetterhead()
  const landscape = report.columns.length > 7
  const doc = new jsPDF({ orientation: landscape ? 'landscape' : 'portrait' })
  let y = drawLetterhead(doc, { company, logoDataUrl }, report.title) + 7
  doc.setFontSize(13)
  doc.setTextColor(...NAVY)
  doc.setFont(undefined, 'bold')
  doc.text(report.title, 14, y)
  doc.setFont(undefined, 'normal')
  doc.setFontSize(9)
  doc.setTextColor(110)
  y += 5
  doc.text(`${report.from ? `Period: ${report.from} to ${report.to}   ·   ` : ''}Generated ${new Date().toLocaleString()}`, 14, y)
  if (filterText) {
    y += 4.5
    doc.text(`Showing: ${filterText}`, 14, y)
  }
  // Key figures first, with the period they're compared with.
  if (report.highlights?.length) {
    autoTable(doc, {
      startY: y + 5,
      head: [['Key figures', 'This period', ...(report.previousFrom ? [`${report.previousFrom} to ${report.previousTo}`, 'Change'] : [])]],
      body: report.highlights.map((h) => {
        const c = change(h)
        return [
          h.label,
          formatCell(h.value, h.type),
          ...(report.previousFrom ? [formatCell(h.previous, h.type), c ? `${c.diff > 0 ? '+' : c.diff < 0 ? '−' : ''}${c.text}` : ''] : []),
        ]
      }),
      theme: 'grid',
      headStyles: { fillColor: [236, 241, 247], textColor: NAVY, fontSize: 8 },
      styles: { fontSize: 8, cellPadding: 1.4 },
      columnStyles: { 1: { halign: 'right' }, 2: { halign: 'right' }, 3: { halign: 'right' } },
      tableWidth: 150,
    })
    y = doc.lastAutoTable.finalY - 1
  }
  const cols = report.columns
  const totalsRow = cols.some((c) => report.totals[c.key] !== undefined)
    ? [cols.map((c, i) => (i === 0 ? 'Total' : report.totals[c.key] !== undefined ? formatCell(report.totals[c.key], c.type) : ''))]
    : undefined
  autoTable(doc, {
    startY: y + 5,
    head: [cols.map((c) => c.label)],
    body: report.rows.map((r) => cols.map((c) => formatCell(r[c.key], c.type))),
    foot: totalsRow,
    theme: 'striped',
    headStyles: { fillColor: NAVY, fontSize: 8 },
    footStyles: { fillColor: [236, 241, 247], textColor: NAVY, fontStyle: 'bold' },
    styles: { fontSize: cols.length > 10 ? 6.5 : 7.5, cellPadding: 1.4 },
    columnStyles: Object.fromEntries(cols.map((c, i) => [i, isNumeric(c.type) ? { halign: 'right' } : {}])),
    didParseCell: (d) => {
      if ((d.section === 'head' || d.section === 'foot') && isNumeric(cols[d.column.index]?.type)) d.cell.styles.halign = 'right'
    },
  })
  let noteY = doc.lastAutoTable.finalY + 6
  doc.setFontSize(8)
  doc.setTextColor(110)
  report.notes.forEach((n) => {
    const lines = doc.splitTextToSize(n, doc.internal.pageSize.getWidth() - 28)
    doc.text(lines, 14, noteY)
    noteY += lines.length * 3.6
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
    window.open(doc.output('bloburl'), '_blank')
  } else {
    doc.save(`${fileName(report)}.pdf`)
  }
}

export async function exportReportExcel(report, filterText) {
  const { company } = await loadLetterhead()
  const wb = new ExcelJS.Workbook()
  wb.creator = company?.legalName || 'Tai'
  const ws = wb.addWorksheet(report.title.slice(0, 31).replace(/[\\/?*[\]:]/g, ' '))
  ws.addRow([company?.legalName || report.title]).font = { bold: true, size: 13 }
  ws.addRow([report.title + (report.from ? ` — ${report.from} to ${report.to}` : '')])
  if (filterText) ws.addRow([`Showing: ${filterText}`])
  ws.addRow([])
  if (report.highlights?.length) {
    const head = ws.addRow([
      'Key figures',
      'This period',
      ...(report.previousFrom ? [`${report.previousFrom} to ${report.previousTo}`, 'Change'] : []),
    ])
    head.font = { bold: true }
    report.highlights.forEach((h) => {
      const c = change(h)
      ws.addRow([
        h.label,
        h.value === null ? null : Number(h.value),
        ...(report.previousFrom
          ? [h.previous === null ? null : Number(h.previous), c ? `${c.diff > 0 ? '+' : c.diff < 0 ? '−' : ''}${c.text}` : '']
          : []),
      ])
    })
    ws.addRow([])
  }
  const cols = report.columns
  const head = ws.addRow(cols.map((c) => c.label))
  head.font = { bold: true, color: { argb: 'FFFFFFFF' } }
  head.eachCell((c) => (c.fill = { type: 'pattern', pattern: 'solid', fgColor: { argb: 'FF102540' } }))
  const fmt = { MONEY: '#,##0.00', QTY: '#,##0.##', INT: '#,##0', PERCENT: '0.0"%"' }
  const value = (v, type) => (v === null || v === undefined ? null : isNumeric(type) ? Number(v) : type === 'DATE' ? String(v).replace('T', ' ') : v)
  report.rows.forEach((r) => {
    const row = ws.addRow(cols.map((c) => value(r[c.key], c.type)))
    cols.forEach((c, i) => fmt[c.type] && (row.getCell(i + 1).numFmt = fmt[c.type]))
  })
  if (cols.some((c) => report.totals[c.key] !== undefined)) {
    const row = ws.addRow(cols.map((c, i) => (i === 0 ? 'Total' : value(report.totals[c.key], c.type))))
    row.font = { bold: true }
    cols.forEach((c, i) => fmt[c.type] && (row.getCell(i + 1).numFmt = fmt[c.type]))
  }
  report.notes.forEach((n) => (ws.addRow([n]).font = { italic: true, color: { argb: 'FF667788' } }))
  cols.forEach((c, i) => (ws.getColumn(i + 1).width = Math.min(40, Math.max(10, c.label.length + 4, c.type === 'TEXT' ? 22 : 14))))
  const buffer = await wb.xlsx.writeBuffer()
  downloadBlob(new Blob([buffer], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }), `${fileName(report)}.xlsx`)
}
