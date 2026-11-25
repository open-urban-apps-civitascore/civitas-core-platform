import { describe, expect, it } from 'vitest'

import { createEnumerationTemplate, createInterfaceTemplate } from './elementTemplates'

describe('element templates', () => {
  it('give a new enumeration and a new interface no stereotype', () => {
    expect(createEnumerationTemplate().stereotype).toBeUndefined()
    expect(createInterfaceTemplate().stereotype).toBeUndefined()
  })
})
