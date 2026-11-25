import { act, renderHook } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import { useMultiSessionManager } from './use-multi-session-manager'

describe('useMultiSessionManager', () => {
  it('returns the id of the created session', () => {
    const { result } = renderHook(() => useMultiSessionManager({ shouldStartWithoutSession: true }))

    let createdId = ''
    act(() => {
      createdId = result.current.createSession({ name: 'Model' })
    })

    expect(result.current.sessions.map(({ id }) => id)).toEqual([createdId])
    expect(result.current.activeSessionId).toBe(createdId)
  })

  it('creates the session under a given id', () => {
    const { result } = renderHook(() => useMultiSessionManager({ shouldStartWithoutSession: true }))

    act(() => {
      expect(result.current.createSession({ id: 'version-1', isLoaded: false })).toBe('version-1')
    })

    expect(result.current.sessions[0]).toMatchObject({ id: 'version-1', isLoaded: false })
  })
})
