import Select from '../../components/ui/Select'
import { accountsFor } from './receivingAccounts'

// Picks which company mobile money number or bank account the money came into (or, with
// `paying`, went out of). Numbers and accounts are added in Settings → Receiving accounts.
// Renders nothing for cash, or when none are listed for the method.
export default function ReceivingAccountSelect({ accounts, method, value, onChange, error, hideLabel, paying = false }) {
  const options = accountsFor(accounts, method, value)
  if (method === 'CASH' || options.length === 0) return null
  const label = paying
    ? method === 'MOBILE_MONEY' ? 'Paid from number' : 'Paid from account'
    : method === 'MOBILE_MONEY' ? 'Received on number' : 'Received in account'
  return (
    <Select label={hideLabel ? undefined : label} aria-label={label} value={value} onChange={(e) => onChange(e.target.value)} error={error}>
      <option value="">{method === 'MOBILE_MONEY' ? 'Choose the number…' : 'Choose the account…'}</option>
      {options.map((a) => (
        <option key={a.id} value={String(a.id)}>
          {a.label}
          {a.accountName ? ` (${a.accountName})` : ''}
        </option>
      ))}
    </Select>
  )
}
