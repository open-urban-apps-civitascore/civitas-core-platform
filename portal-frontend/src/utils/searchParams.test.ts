import { afterEach, describe, expect, it, vi } from 'vitest'

import { replaceSearchParam } from './searchParams'

describe('replaceSearchParam', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('sets the parameter and keeps the path and the other parameters', () => {
    window.history.replaceState(null, '', '/datastructures/ds-1?mode=edit&tab=basicInfo')

    replaceSearchParam('tab', 'structureDefinition')

    expect(window.location.pathname).toBe('/datastructures/ds-1')
    expect(window.location.search).toBe('?mode=edit&tab=structureDefinition')
  })

  it('leaves the URL alone when the parameter already has the value', () => {
    window.history.replaceState(null, '', '/datastructures/ds-1?version=v1')
    const replaceState = vi.spyOn(window.history, 'replaceState')

    replaceSearchParam('version', 'v1')

    expect(replaceState).not.toHaveBeenCalled()
  })
})
