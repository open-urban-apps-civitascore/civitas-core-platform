import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'

/**
 * Platform features the Operator switched on for this installation, as `/users/me` reports them.
 * A feature counts as off until the backend reports it on.
 */
export const usePlatformFeatures = () => {
  const { data: currentUser } = useGetCurrentUser()
  return { isNgsiLdEnabled: currentUser?.features?.ngsiLd === true }
}
