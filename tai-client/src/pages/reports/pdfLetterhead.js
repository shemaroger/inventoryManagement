import axiosClient from '../../api/axiosClient'

// Shared by every PDF/Excel export (owner report, sale invoices) so they all carry the same
// branding and the same Company Profile details.

export const NAVY = [16, 37, 64]
export const ORANGE = [226, 105, 10]

export function money(n) {
  return Number(n ?? 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

export function downloadBlob(blob, filename) {
  const url = window.URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  window.URL.revokeObjectURL(url)
}

// Company profile + logo are fetched fresh for every export rather than passed in, so the
// letterhead always reflects whatever is currently saved on the Company Profile page.
export async function loadLetterhead() {
  let company = null
  try {
    const res = await axiosClient.get('/company-settings')
    company = res.data.data
  } catch {
    // Export must still work even if the company profile can't be reached — falls back to
    // just the report content, no letterhead.
  }

  let logoDataUrl = null
  const logoUrl = company?.logoUrl || '/logo.png'
  try {
    const res = await fetch(logoUrl)
    const blob = await res.blob()
    logoDataUrl = await new Promise((resolve, reject) => {
      const reader = new FileReader()
      reader.onload = () => resolve(reader.result)
      reader.onerror = reject
      reader.readAsDataURL(blob)
    })
  } catch {
    // Missing/unreachable logo shouldn't block the export either.
  }
  if (logoDataUrl) logoDataUrl = await shrinkImage(logoDataUrl)

  return { company, logoDataUrl }
}

// The logo is printed about 16 mm wide, so 240 px is plenty; embedding the original made every
// PDF several megabytes. Falls back to the original if the browser can't redraw it.
async function shrinkImage(dataUrl, maxSide = 240) {
  try {
    const img = await new Promise((resolve, reject) => {
      const i = new Image()
      i.onload = () => resolve(i)
      i.onerror = reject
      i.src = dataUrl
    })
    const scale = Math.min(1, maxSide / Math.max(img.width, img.height))
    if (scale === 1) return dataUrl
    const canvas = document.createElement('canvas')
    canvas.width = Math.round(img.width * scale)
    canvas.height = Math.round(img.height * scale)
    canvas.getContext('2d').drawImage(img, 0, 0, canvas.width, canvas.height)
    return canvas.toDataURL('image/png')
  } catch {
    return dataUrl
  }
}

export function companyAddressLine(company) {
  if (!company) return null
  const parts = [company.addressLine, company.city, company.country].filter(Boolean)
  return parts.length ? parts.join(', ') : null
}

// Draws logo, company name, address and contact line, then an orange rule. Returns the y
// position of that rule so the caller can continue below it.
export function drawLetterhead(doc, { company, logoDataUrl }, fallbackName) {
  const pageWidth = doc.internal.pageSize.getWidth()
  let cursorY = 16
  const textX = logoDataUrl ? 32 : 14
  if (logoDataUrl) {
    const formatMatch = /^data:image\/(png|jpeg|jpg|webp);base64,/.exec(logoDataUrl)
    if (formatMatch) {
      try {
        doc.addImage(logoDataUrl, formatMatch[1].toUpperCase(), 14, 10, 16, 16)
      } catch {
        // Unsupported image format — skip the logo rather than fail the whole export.
      }
    }
  }

  doc.setFontSize(15)
  doc.setTextColor(...NAVY)
  doc.setFont(undefined, 'bold')
  doc.text(company?.legalName || fallbackName, textX, cursorY)
  doc.setFont(undefined, 'normal')

  const address = companyAddressLine(company)
  if (address) {
    cursorY += 5
    doc.setFontSize(9)
    doc.setTextColor(120)
    doc.text(address, textX, cursorY)
  }
  const contactBits = [company?.tinNumber ? `TIN ${company.tinNumber}` : null, company?.phone, company?.email].filter(Boolean)
  if (contactBits.length) {
    cursorY += 4.5
    doc.setFontSize(9)
    doc.setTextColor(120)
    doc.text(contactBits.join('  ·  '), textX, cursorY)
  }

  cursorY = Math.max(cursorY, 22) + 6
  doc.setDrawColor(...ORANGE)
  doc.setLineWidth(0.8)
  doc.line(14, cursorY, pageWidth - 14, cursorY)
  return cursorY
}
