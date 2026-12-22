import { act, renderHook } from '@testing-library/react'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import type { Datastructure, DatastructureVersion } from '@/types/datastructures'
import { getDatastructureVersionHref } from '@/utils/datastructures'

import { useDuplicationFlow } from './useDuplicationFlow'

const mocks = vi.hoisted(() => ({
  push: vi.fn(),
  refreshPage: vi.fn(),
  activateVersionWhenListed: vi.fn(),
  saveAll: vi.fn(),
}))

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

type FlowInput = Parameters<typeof useDuplicationFlow>[0]

const renderDuplication = (overrides: Partial<FlowInput> = {}) => {
  const input: FlowInput = {
    datastructure,
    refreshPage: mocks.refreshPage,
    activateVersionWhenListed: mocks.activateVersionWhenListed,
    hasUnsavedChanges: false,
    saveAll: mocks.saveAll,
    savedIdOf: (versionId: string) => versionId,
    isSaving: false,
    isRefreshing: false,
    ...overrides,
  }
  return { ...renderHook((props: FlowInput) => useDuplicationFlow(props), { initialProps: input }), input }
}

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
    expect(result.current.saveFirstProps.isOpen).toBe(false)
  })

  it('ignores a request for the latest version while no version has a number', () => {
    const { result, rerender, input } = renderDuplication({
      datastructure: datastructureOf([summaryOf('draft', null)]),
    })

    act(() => result.current.requestDuplicate(null))
    expect(result.current.modalProps).toBeNull()

    rerender({ ...input, datastructure })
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

  describe('with unsaved changes', () => {
    type AfterSave = Parameters<FlowInput['saveAll']>[0]

    const saveAllCalling = (isSaved: boolean, hasSentRequest: boolean) =>
      mocks.saveAll.mockImplementation(async (afterSave: AfterSave) => {
        afterSave(isSaved, hasSentRequest)
        return isSaved
      })

    it('asks to save first and opens no modal yet', () => {
      const { result } = renderDuplication({ hasUnsavedChanges: true })

      act(() => result.current.requestDuplicate('v1'))

      expect(result.current.saveFirstProps.isOpen).toBe(true)
      expect(result.current.modalProps).toBeNull()
      expect(mocks.saveAll).not.toHaveBeenCalled()
    })

    it('saves, refreshes and opens the modal with the version once the refresh has finished', async () => {
      saveAllCalling(true, true)
      const { result, rerender, input } = renderDuplication({ hasUnsavedChanges: true })
      act(() => result.current.requestDuplicate('v1'))

      await act(async () => result.current.saveFirstProps.onConfirm())
      rerender({ ...input, hasUnsavedChanges: false, isRefreshing: true })

      expect(mocks.saveAll).toHaveBeenCalledTimes(1)
      expect(mocks.refreshPage).toHaveBeenCalledTimes(1)
      expect(result.current.saveFirstProps.isOpen).toBe(false)
      expect(result.current.modalProps).toBeNull()

      rerender({ ...input, hasUnsavedChanges: false, isRefreshing: false })

      expect(result.current.modalProps?.initialSourceVersionId).toBe('v1')
    })

    it('opens the modal with the server id of a saved new tab', async () => {
      saveAllCalling(true, true)
      const savedIdOf = (versionId: string) => (versionId === 'new-tab' ? 'v3' : versionId)
      const withNewVersion = datastructureOf([...datastructure.dataStructureVersions, summaryOf('v3', '2.1.0')])
      const { result, rerender, input } = renderDuplication({ hasUnsavedChanges: true, savedIdOf })
      act(() => result.current.requestDuplicate('new-tab'))

      await act(async () => result.current.saveFirstProps.onConfirm())
      rerender({ ...input, datastructure: withNewVersion, hasUnsavedChanges: false })

      expect(result.current.modalProps?.initialSourceVersionId).toBe('v3')
    })

    it('opens the modal with the latest version of the refreshed list when no version is given', async () => {
      saveAllCalling(true, true)
      const withNewLatest = datastructureOf([...datastructure.dataStructureVersions, summaryOf('v3', '3.0.0')])
      const { result, rerender, input } = renderDuplication({ hasUnsavedChanges: true })
      act(() => result.current.requestDuplicate(null))

      await act(async () => result.current.saveFirstProps.onConfirm())
      rerender({ ...input, hasUnsavedChanges: false, isRefreshing: true })
      expect(result.current.modalProps).toBeNull()

      rerender({ ...input, datastructure: withNewLatest, hasUnsavedChanges: false, isRefreshing: false })

      expect(result.current.modalProps?.initialSourceVersionId).toBe('v3')
    })

    it('closes the question and duplicates nothing when the save fails after a request', async () => {
      saveAllCalling(false, true)
      const { result } = renderDuplication({ hasUnsavedChanges: true })
      act(() => result.current.requestDuplicate('v1'))

      await act(async () => result.current.saveFirstProps.onConfirm())

      expect(mocks.refreshPage).toHaveBeenCalledTimes(1)
      expect(result.current.saveFirstProps.isOpen).toBe(false)
      expect(result.current.modalProps).toBeNull()
    })

    it('closes the question and duplicates nothing when the validation stops the save', async () => {
      mocks.saveAll.mockResolvedValue(false)
      const { result } = renderDuplication({ hasUnsavedChanges: true })
      act(() => result.current.requestDuplicate('v1'))

      await act(async () => result.current.saveFirstProps.onConfirm())

      expect(mocks.refreshPage).not.toHaveBeenCalled()
      expect(result.current.saveFirstProps.isOpen).toBe(false)
      expect(result.current.modalProps).toBeNull()
    })

    it('saves nothing on cancel', () => {
      const { result } = renderDuplication({ hasUnsavedChanges: true })
      act(() => result.current.requestDuplicate('v1'))

      act(() => result.current.saveFirstProps.onCancel())

      expect(mocks.saveAll).not.toHaveBeenCalled()
      expect(result.current.saveFirstProps.isOpen).toBe(false)
      expect(result.current.modalProps).toBeNull()
    })

    it('passes the save state to the question', () => {
      const { result } = renderDuplication({ hasUnsavedChanges: true, isSaving: true })

      expect(result.current.saveFirstProps.isSaving).toBe(true)
    })
  })
})
