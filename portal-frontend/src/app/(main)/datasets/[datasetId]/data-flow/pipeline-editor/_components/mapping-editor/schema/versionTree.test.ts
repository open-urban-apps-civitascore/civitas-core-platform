import { describe, expect, it, vi } from 'vitest'

import type { DatastructureVersion } from '@/types/datastructures'

import { versionToSchemaTree } from './versionTree'

const model = {
  title: 'FromModel',
  type: 'object',
  properties: { thing: { $ref: '#/$defs/Thing' } },
  $defs: { Thing: { type: 'object', properties: { modelField: { type: 'string' } } } },
}

const brokenModel = {
  title: 'Broken',
  type: 'object',
  properties: { thing: { $ref: '#/$defs/Missing' } },
  $defs: {},
}

const version = (over: Partial<Pick<DatastructureVersion, 'model' | 'version'>>) =>
  ({ model: null, version: null, ...over }) as Pick<DatastructureVersion, 'model' | 'version'>

describe('versionToSchemaTree', () => {
  it('reads the persisted model', () => {
    const { tree, isModelBroken } = versionToSchemaTree(version({ model }), 'fallback')
    expect(isModelBroken).toBe(false)
    expect(tree.name).toBe('FromModel')
    expect(tree.fields[0].children?.map(f => f.name)).toEqual(['modelField'])
  })

  it('carries the version number onto the resolved tree', () => {
    const { tree } = versionToSchemaTree(version({ model, version: '4.0.0' }), 'fallback')
    expect(tree.version).toBe('4.0.0')
  })

  it('flags a broken model and yields an empty tree', () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    const { tree, isModelBroken } = versionToSchemaTree(version({ model: brokenModel, version: '1.0.0' }), 'fallback')
    expect(isModelBroken).toBe(true)
    expect(tree).toEqual({ name: 'fallback', version: '1.0.0', fields: [] })
    expect(warn).toHaveBeenCalled()
    warn.mockRestore()
  })

  it('yields an empty tree without a broken flag when no model exists', () => {
    expect(versionToSchemaTree(version({}), 'fallback')).toEqual({
      tree: { name: 'fallback', version: null, fields: [] },
      isModelBroken: false,
    })
    expect(versionToSchemaTree(undefined, 'fallback')).toEqual({
      tree: { name: 'fallback', version: null, fields: [] },
      isModelBroken: false,
    })
  })
})
