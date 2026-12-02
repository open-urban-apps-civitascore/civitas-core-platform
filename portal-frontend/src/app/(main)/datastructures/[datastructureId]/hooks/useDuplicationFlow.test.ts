import { act, renderHook } from '@testing-library/react'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import type { Datastructure, DatastructureVersion } from '@/types/datastructures'
import { getDatastructureVersionHref } from '@/utils/datastructures'

import { useDuplicationFlow } from './useDuplicationFlow'

const mocks = vi.hoisted(() => ({ push: vi.fn(), refreshPage: vi.fn(), activateVersionWhenListed: vi.fn() }))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: mocks.push }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

const DATASTRUCTURE_ID = 'ds-1'

const summaryOf = (id: string, version: string | null) => ({
  id,
  version,
  description: 'Test description',
  dataStructureVersionStatus: 'AVAILABLE' as const,
  dataStructureId: DATASTRUCTURE_ID,
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
})

const datastructureOf = (versions: Datastructure['dataStructureVersions']): Datastructure => ({
  id: DATASTRUCTURE_ID,
  name: 'Test Data structure',
  description: 'Test description',
  type: 'CUSTOM',
  createdAt: '2026-01-01T00:00:00Z',
  modifiedAt: '2026-01-01T00:00:00Z',
  dataStructureVersions: versions,
})

const datastructure = datastructureOf([summaryOf('v1', '1.0.0'), summaryOf('v2', '2.0.0'), summaryOf('v11', '1.1.0')])

const renderDuplication = (input: Datastructure = datastructure) =>
  renderHook(() =>
    useDuplicationFlow({
      datastructure: input,
      refreshPage: mocks.refreshPage,
      activateVersionWhenListed: mocks.activateVersionWhenListed,
    }),
  )

describe('useDuplicationFlow', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('shows no modal before a duplication is requested', () => {
    const { result } = renderDuplication()

    expect(result.current.modalProps).toBeNull()
  })

  it('opens the modal with the latest version when no version is given', () => {
    const { result } = renderDuplication()

    act(() => result.current.requestDuplicate(null))

    expect(result.current.modalProps?.initialSourceVersionId).toBe('v2')
    expect(result.current.modalProps?.datastructure).toMatchObject({ id: DATASTRUCTURE_ID, type: 'CUSTOM' })
    expect(result.current.modalProps?.datastructure.versions.map(version => version.id)).toEqual(['v2', 'v11', 'v1'])
  })

  it('opens the modal with the version of the tab', () => {
    const { result } = renderDuplication()

    act(() => result.current.requestDuplicate('v11'))

    expect(result.current.modalProps?.initialSourceVersionId).toBe('v11')
  })

  it('ignores a request for the latest version while no version has a number', () => {
    const { result, rerender } = renderHook(
      ({ input }) =>
        useDuplicationFlow({
          datastructure: input,
          refreshPage: mocks.refreshPage,
          activateVersionWhenListed: mocks.activateVersionWhenListed,
        }),
      { initialProps: { input: datastructureOf([summaryOf('draft', null)]) } },
    )

    act(() => result.current.requestDuplicate(null))
    expect(result.current.modalProps).toBeNull()

    rerender({ input: datastructure })
    expect(result.current.modalProps).toBeNull()
  })

  it('closes the modal', () => {
    const { result } = renderDuplication()
    act(() => result.current.requestDuplicate('v1'))

    act(() => result.current.modalProps?.onClose())

    expect(result.current.modalProps).toBeNull()
  })

  it('reports a new version, refreshes the page and activates the new version', () => {
    const { result } = renderDuplication()
    act(() => result.current.requestDuplicate('v1'))

    act(() => result.current.modalProps?.onVersionCreated({ id: 'v12' } as DatastructureVersion))

    expect(toast.success).toHaveBeenCalledWith('messages.duplicateSuccess')
    expect(mocks.refreshPage).toHaveBeenCalledTimes(1)
    expect(mocks.activateVersionWhenListed).toHaveBeenCalledWith('v12')
    expect(mocks.push).not.toHaveBeenCalled()
  })

  it('reports a new data structure and opens its structure definition', () => {
    const { result } = renderDuplication()
    act(() => result.current.requestDuplicate('v1'))

    const newDatastructure = { ...datastructureOf([summaryOf('new-v1', '1.0.0')]), id: 'new-ds' }

    act(() => result.current.modalProps?.onDatastructureCreated(newDatastructure))

    expect(toast.success).toHaveBeenCalledWith('messages.createSuccess')
    expect(mocks.push).toHaveBeenCalledWith(getDatastructureVersionHref('new-ds', 'new-v1'))
    expect(mocks.refreshPage).not.toHaveBeenCalled()
  })
})
