import { describe, expect, it } from 'vitest'

import de from './de.json'

// German texts of the data structure editor, following shared-context/guidelines/terminology-and-naming.md.
describe('German texts of the data structure editor', () => {
  it('names the kinds of a node in German', () => {
    expect(de.datastructureEditor.node.kind).toEqual({
      class: 'Klasse',
      rootClass: 'Wurzelklasse',
      abstractClass: 'abstrakte Klasse',
      interface: 'Interface',
      enumeration: 'Enumeration',
    })
  })

  it('uses no English "read-only"', () => {
    expect(JSON.stringify(de.datastructureEditor)).not.toMatch(/read-only/i)
    expect(JSON.stringify(de.datastructureVersions)).not.toMatch(/read-only/i)
  })
})
