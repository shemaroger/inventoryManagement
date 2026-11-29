// Shared by the A4 and the POS receipt versions of quotations and invoices.

export const QUOTE_VALID_DAYS = 14

export const paymentLabel = (sale) => (sale.paymentType === 'CASH' ? 'Cash' : Number(sale.depositAmount) > 0 ? 'Partial' : 'Credit')

// Sends the finished PDF to the printer via a hidden frame (no pop-up to be blocked).
export function printPdf(doc) {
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
