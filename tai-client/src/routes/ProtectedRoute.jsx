import { Navigate, Link } from 'react-router-dom'
import { ShieldOff } from 'lucide-react'
import { useAuth } from '../context/AuthContext'

// `perm`: a permission code, or a list of which any one is enough. Without it, any signed-in
// user may open the route.
export default function ProtectedRoute({ children, perm }) {
  const { user, can } = useAuth()
  if (!user) return <Navigate to="/login" replace />
  if (perm && !can(perm)) {
    return (
      <div className="mx-auto mt-16 max-w-md rounded-lg border border-navy-100 bg-white p-8 text-center shadow-sm">
        <ShieldOff size={32} className="mx-auto text-navy-300" />
        <h2 className="mt-3 text-lg font-semibold text-navy-800">You don't have access to this page</h2>
        <p className="mt-1 text-sm text-navy-500">Ask an administrator to grant your role the permission it needs.</p>
        <Link to="/" className="mt-4 inline-block text-sm font-medium text-orange-600 hover:text-orange-700">
          Back to dashboard
        </Link>
      </div>
    )
  }
  return children
}
