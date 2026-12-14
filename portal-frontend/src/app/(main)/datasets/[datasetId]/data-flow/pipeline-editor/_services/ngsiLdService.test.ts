import { describe, expect, it } from 'vitest'

import { isNgsiLdNodeConfigured } from './ngsiLdService'

describe('isNgsiLdNodeConfigured', () => {
  it('needs an entity type of the storage', () => {
    expect(isNgsiLdNodeConfigured({ entityTypeId: 'entity-type-1' })).toBe(true)
    expect(isNgsiLdNodeConfigured({ entityTypeId: '' })).toBe(false)
  })
})
