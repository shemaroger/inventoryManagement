import { useEffect, useState } from 'react'
import axiosClient from '../../api/axiosClient'

// The catalogue and the filter choices change rarely, so they're fetched once per visit to the app.
let catalogPromise = null
let optionsPromise = null

export function useReportCatalog() {
  const [state, setState] = useState({ catalog: null, error: null })
  useEffect(() => {
    catalogPromise ??= axiosClient.get('/reports/catalog').then((res) => res.data.data)
    let cancelled = false
    catalogPromise
      .then((catalog) => !cancelled && setState({ catalog, error: null }))
      .catch((err) => {
        catalogPromise = null
        if (!cancelled) setState({ catalog: null, error: err.response?.data?.message || 'Could not load the reports' })
      })
    return () => {
      cancelled = true
    }
  }, [])
  return state
}

export function useReportOptions() {
  const [options, setOptions] = useState(null)
  useEffect(() => {
    optionsPromise ??= axiosClient.get('/reports/catalog/options').then((res) => res.data.data)
    let cancelled = false
    optionsPromise.then((o) => !cancelled && setOptions(o)).catch(() => (optionsPromise = null))
    return () => {
      cancelled = true
    }
  }, [])
  return options
}
