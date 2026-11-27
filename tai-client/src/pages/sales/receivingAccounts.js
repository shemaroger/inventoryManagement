import { useEffect, useState } from 'react'
import axiosClient from '../../api/axiosClient'

// Loads the company's receiving accounts once per page.
export function useReceivingAccounts() {
  const [accounts, setAccounts] = useState([])
  useEffect(() => {
    axiosClient.get('/payment-accounts').then((res) => setAccounts(res.data.data)).catch(() => {})
  }, [])
  return accounts
}

// The accounts that can be chosen for `method`: those in use, plus `currentId` (already on the
// record being edited) even if it has since been taken out of use.
export function accountsFor(accounts, method, currentId) {
  return accounts.filter((a) => a.method === method && (a.active || String(a.id) === String(currentId)))
}
