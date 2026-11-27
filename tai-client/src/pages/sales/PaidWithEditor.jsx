import { Plus, X } from 'lucide-react'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import ReceivingAccountSelect from './ReceivingAccountSelect'

const fmt = (n) => n.toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })

// The ways the customer pays now: one line per method, e.g. 50,000 by MoMo + the rest in cash.
// On a cash sale a single line is the full amount, and one line may leave its amount empty to
// take the rest. On a partial sale every line has an amount.
export default function PaidWithEditor({ parts, onChange, cashSale, total, accounts, errors }) {
  const entered = parts.reduce((sum, p) => sum + (Number(p.amount) || 0), 0)
  const rest = Math.round((total - entered) * 100) / 100

  function update(i, patch) {
    onChange(parts.map((p, j) => (j === i ? { ...p, ...patch } : p)))
  }

  function addLine() {
    // On a cash sale, the first line usually becomes a fixed amount and the new one takes the rest.
    onChange([...parts, { method: 'CASH', accountId: '', amount: '' }])
  }

  const single = cashSale && parts.length === 1

  return (
    <div className="space-y-3">
      {parts.map((p, i) => (
        <div key={i} className="grid grid-cols-1 items-start gap-3 sm:grid-cols-[1fr_1.4fr_1fr_auto]">
          <Select
            label={i === 0 ? 'Paid by' : undefined}
            value={p.method}
            onChange={(e) => update(i, { method: e.target.value, accountId: '' })}
            aria-label={`Payment ${i + 1} method`}
          >
            <option value="CASH">Cash</option>
            <option value="MOBILE_MONEY">Mobile money</option>
            <option value="BANK_TRANSFER">Bank transfer</option>
          </Select>
          <div>
            <ReceivingAccountSelect
              accounts={accounts}
              method={p.method}
              value={p.accountId}
              onChange={(v) => update(i, { accountId: v })}
              error={errors[`paid-${i}-account`]}
              hideLabel={i > 0}
            />
          </div>
          {single ? (
            <p className={`text-sm text-navy-500 sm:self-end sm:pb-2`}>
              Full amount <span className="font-semibold tabular-nums text-navy-800">{fmt(total)}</span>
            </p>
          ) : (
            <Input
              label={i === 0 ? 'Amount' : undefined}
              aria-label={`Payment ${i + 1} amount`}
              type="number"
              step="0.01"
              min="0"
              value={p.amount}
              onChange={(e) => update(i, { amount: e.target.value })}
              placeholder={cashSale ? `The rest (${fmt(Math.max(rest, 0))})` : '0.00'}
              error={errors[`paid-${i}-amount`]}
            />
          )}
          {parts.length > 1 ? (
            <button
              type="button"
              onClick={() => onChange(parts.filter((_, j) => j !== i))}
              className={`rounded p-2 text-navy-400 hover:bg-navy-50 hover:text-red-600 ${i === 0 ? 'sm:mt-6' : ''}`}
              aria-label={`Remove payment ${i + 1}`}
            >
              <X size={16} />
            </button>
          ) : (
            <span className="hidden sm:block sm:w-8" />
          )}
        </div>
      ))}

      {errors.paidWith && <p className="text-xs text-red-600">{errors.paidWith}</p>}

      <div className="flex flex-wrap items-center justify-between gap-2">
        <button
          type="button"
          onClick={addLine}
          className="inline-flex items-center gap-1 text-sm font-medium text-orange-600 hover:text-orange-700"
        >
          <Plus size={14} /> {single ? 'Split — paid more than one way' : 'Add another way'}
        </button>
        {!single && (
          <p className="text-xs text-navy-500">
            {cashSale ? (
              <>
                Entered <span className="tabular-nums">{fmt(entered)}</span> of <span className="tabular-nums">{fmt(total)}</span>
                {parts.some((p) => p.amount === '') ? ' — the empty line takes the rest' : ''}
              </>
            ) : (
              <>
                Paid now <span className="tabular-nums font-semibold">{fmt(entered)}</span>
              </>
            )}
          </p>
        )}
      </div>
    </div>
  )
}
