import { renderHook } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import { PERMISSION_NAMES, type PermissionName } from '@/types/currentUser'

import { useDatastructurePermissions } from './use-datastructure-permissions'

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

const mockCurrentUser = (permissions: PermissionName[], scopeId = 'structure-1') => {
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: { assignments: [{ scopeType: 'DATASTRUCTURE', scopeId, permissions }] },
  } as unknown as ReturnType<typeof useGetCurrentUser>)
}

const setup = () => renderHook(() => useDatastructurePermissions({ id: 'structure-1' }))

describe('useDatastructurePermissions', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('may edit and release with the permissions on this data structure', () => {
    mockCurrentUser([PERMISSION_NAMES.DATASTRUCTURE_UPDATE, PERMISSION_NAMES.DATASTRUCTURE_RELEASE])

    expect(setup().result.current).toEqual({ canEdit: true, canRelease: true })
  })

  it('may not edit or release without the permissions', () => {
    mockCurrentUser([])

    expect(setup().result.current).toEqual({ canEdit: false, canRelease: false })
  })

  it('may not edit or release with the permissions on another data structure', () => {
    mockCurrentUser([PERMISSION_NAMES.DATASTRUCTURE_UPDATE, PERMISSION_NAMES.DATASTRUCTURE_RELEASE], 'structure-2')

    expect(setup().result.current).toEqual({ canEdit: false, canRelease: false })
  })
})
