import { act, renderHook } from '@testing-library/react'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'

import { useDatastructureVersionActions } from './useDatastructureVersionActions'

const mocks = vi.hoisted(() => ({ mutate: vi.fn(), refresh: vi.fn() }))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useDeleteDatastructureVersion: () => ({ mutate: mocks.mutate, isPending: false }),
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ refresh: mocks.refresh }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

const VERSION = { datastructureId: 'ds-1', versionId: 'v1' }

type MutateOptions = { onSuccess: () => void; onError: (error: unknown) => void; onSettled: () => void }

const lastMutateOptions = () => mocks.mutate.mock.lastCall![1] as MutateOptions

describe('useDatastructureVersionActions', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('explains instead of asking when the version is in use', () => {
    const { result } = renderHook(() => useDatastructureVersionActions())

    act(() => result.current.requestDeletion({ ...VERSION, inUse: true }))

    expect(result.current.isInUseInfoOpen).toBe(true)
    expect(result.current.versionToDelete).toBeNull()
  })

  it('asks first and deletes the version after the confirmation', () => {
    const { result } = renderHook(() => useDatastructureVersionActions())

    act(() => result.current.requestDeletion({ ...VERSION, inUse: false }))
    expect(result.current.versionToDelete).toEqual(VERSION)
    expect(mocks.mutate).not.toHaveBeenCalled()

    act(() => result.current.deleteVersion())
    expect(mocks.mutate).toHaveBeenCalledWith(
      { data: undefined, endpoint: '/datastructures/ds-1/versions/v1' },
      expect.any(Object),
    )

    act(() => {
      lastMutateOptions().onSuccess()
      lastMutateOptions().onSettled()
    })
    expect(toast.success).toHaveBeenCalledWith('success.deletionSuccess')
    expect(mocks.refresh).toHaveBeenCalledTimes(1)
    expect(result.current.versionToDelete).toBeNull()
  })

  it('refreshes with the given function', () => {
    const refresh = vi.fn()
    const { result } = renderHook(() => useDatastructureVersionActions({ refresh }))

    act(() => result.current.requestDeletion({ ...VERSION, inUse: false }))
    act(() => result.current.deleteVersion())
    act(() => lastMutateOptions().onSuccess())

    expect(refresh).toHaveBeenCalledTimes(1)
    expect(mocks.refresh).not.toHaveBeenCalled()
  })

  it('explains a delete that the server refuses because the version is in use', () => {
    const { result } = renderHook(() => useDatastructureVersionActions())

    act(() => result.current.requestDeletion({ ...VERSION, inUse: false }))
    act(() => result.current.deleteVersion())
    act(() => lastMutateOptions().onError(mockApiError(409, 'still referenced', 'urn:civitas:error:RESOURCE_IN_USE')))

    expect(result.current.isInUseInfoOpen).toBe(true)
    expect(toast.error).not.toHaveBeenCalled()
  })

  it('reports any other failed delete', () => {
    const { result } = renderHook(() => useDatastructureVersionActions())

    act(() => result.current.requestDeletion({ ...VERSION, inUse: false }))
    act(() => result.current.deleteVersion())
    act(() => lastMutateOptions().onError(new Error('request failed')))

    expect(toast.error).toHaveBeenCalledWith('errors.deletionError')
    expect(result.current.isInUseInfoOpen).toBe(false)
  })

  it('deletes locally without a request when asked to', () => {
    const deleteLocally = vi.fn()
    const { result } = renderHook(() => useDatastructureVersionActions())

    act(() => result.current.requestDeletion({ ...VERSION, inUse: false, deleteLocally }))
    act(() => result.current.deleteVersion())

    expect(deleteLocally).toHaveBeenCalledTimes(1)
    expect(mocks.mutate).not.toHaveBeenCalled()
    expect(result.current.versionToDelete).toBeNull()
  })

  it('cancels a requested deletion and closes the in-use notice', () => {
    const { result } = renderHook(() => useDatastructureVersionActions())

    act(() => result.current.requestDeletion({ ...VERSION, inUse: false }))
    act(() => result.current.cancelDeletion())
    act(() => result.current.requestDeletion({ ...VERSION, inUse: true }))
    act(() => result.current.closeInUseInfo())

    expect(result.current.versionToDelete).toBeNull()
    expect(result.current.isInUseInfoOpen).toBe(false)
  })
})
