import { act, renderHook } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useStorageModalFromSelect } from './use-storage-modal-from-select'

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'dataset-1' }),
}))

const { mockPermissions } = vi.hoisted(() => ({
  mockPermissions: { canEditDataStorages: true, canReadDatastructures: true },
}))
vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => mockPermissions,
}))

const renderStorageModalHook = (hasStorage = true, isLocked = false) =>
  renderHook(() => useStorageModalFromSelect({ hasStorage, isLocked }))

describe('useStorageModalFromSelect', () => {
  beforeEach(() => {
    mockPermissions.canEditDataStorages = true
    mockPermissions.canReadDatastructures = true
  })

  it('names the Dataset of the route', () => {
    expect(renderStorageModalHook().result.current.datasetId).toBe('dataset-1')
  })

  it('allows adding to an active storage with both rights in an unlocked panel', () => {
    expect(renderStorageModalHook().result.current.canAddToStorage).toBe(true)
  })

  it.each([
    ['without an active storage', () => renderStorageModalHook(false)],
    ['in a locked panel', () => renderStorageModalHook(true, true)],
    [
      'without the right to edit storages',
      () => {
        mockPermissions.canEditDataStorages = false
        return renderStorageModalHook()
      },
    ],
    [
      'without the right to read Data structures',
      () => {
        mockPermissions.canReadDatastructures = false
        return renderStorageModalHook()
      },
    ],
  ])('does not allow adding %s', (_case, render) => {
    expect(render().result.current.canAddToStorage).toBe(false)
  })

  it('opens and closes the storage modal', () => {
    const { result } = renderStorageModalHook()
    expect(result.current.isStorageModalOpen).toBe(false)

    act(() => result.current.openStorageModal())
    expect(result.current.isStorageModalOpen).toBe(true)

    act(() => result.current.closeStorageModal())
    expect(result.current.isStorageModalOpen).toBe(false)
  })

  it('gives the focus to the select trigger instead of the default target when the modal closes', () => {
    const { result } = renderStorageModalHook()
    const trigger = document.createElement('button')
    document.body.append(trigger)
    result.current.selectTriggerRef.current = trigger
    const event = new Event('focusout', { cancelable: true })

    act(() => result.current.handleModalCloseAutoFocus(event))
    expect(event.defaultPrevented).toBe(true)
    expect(trigger).toHaveFocus()
    trigger.remove()
  })
})
