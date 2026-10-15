import { renderHook } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'

import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'

import { usePlatformFeatures } from './use-platform-features'

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

const withUser = (data: unknown) =>
  vi.mocked(useGetCurrentUser).mockReturnValue({ data } as ReturnType<typeof useGetCurrentUser>)

describe('usePlatformFeatures', () => {
  it('reports NGSI-LD on when the backend reports it on', () => {
    withUser({ features: { ngsiLd: true } })
    expect(renderHook(() => usePlatformFeatures()).result.current.isNgsiLdEnabled).toBe(true)
  })

  it('reports NGSI-LD off when the backend reports it off, sends no features or has not answered yet', () => {
    for (const data of [{ features: { ngsiLd: false } }, {}, undefined]) {
      withUser(data)
      expect(renderHook(() => usePlatformFeatures()).result.current.isNgsiLdEnabled).toBe(false)
    }
  })
})
