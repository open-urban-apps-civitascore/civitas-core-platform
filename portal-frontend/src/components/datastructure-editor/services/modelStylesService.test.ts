import { describe, expect, it } from 'vitest'

import { readModelStyles } from './modelStylesService'

const oldNode = (id: string, name: string | null, x: number, y: number) => ({
  id: `node-${id}`,
  position: { x, y },
  data: name === null ? {} : { element: { id, name, type: 'class' } },
})

describe('readModelStyles', () => {
  it('reads positions by key and the viewport from the new format', () => {
    const result = readModelStyles({
      viewport: { x: 1, y: 2, zoom: 3 },
      nodePositions: { Sensor: { x: 10, y: 20 } },
    })

    expect(result.viewport).toEqual({ x: 1, y: 2, zoom: 3 })
    expect(result.positionByKey.get('Sensor')).toEqual({ x: 10, y: 20 })
  })

  it('reads the new format without a viewport', () => {
    const result = readModelStyles({ nodePositions: { Sensor: { x: 10, y: 20 } } })

    expect(result.viewport).toBeUndefined()
    expect(result.positionByKey.size).toBe(1)
  })

  it('builds keys from the element names in node order in the old format', () => {
    const result = readModelStyles({
      viewport: { x: 0, y: 0, zoom: 1 },
      nodes: [oldNode('a', 'Sensor', 1, 2), oldNode('b', 'Station', 3, 4)],
    })

    expect(result.viewport).toEqual({ x: 0, y: 0, zoom: 1 })
    expect(result.positionByKey.get('Sensor')).toEqual({ x: 1, y: 2 })
    expect(result.positionByKey.get('Station')).toEqual({ x: 3, y: 4 })
  })

  it('suffixes the key of a second element with the same name', () => {
    const result = readModelStyles({
      nodes: [oldNode('a', 'Sensor', 1, 2), oldNode('b', 'Sensor', 3, 4)],
    })

    expect(result.positionByKey.get('Sensor')).toEqual({ x: 1, y: 2 })
    expect(result.positionByKey.get('Sensor_1')).toEqual({ x: 3, y: 4 })
  })

  it('skips old nodes without an element so later keys do not shift', () => {
    const result = readModelStyles({
      nodes: [oldNode('a', 'Sensor', 1, 2), oldNode('x', null, 5, 6), oldNode('b', 'Sensor', 3, 4)],
    })

    expect(result.positionByKey.size).toBe(2)
    expect(result.positionByKey.get('Sensor_1')).toEqual({ x: 3, y: 4 })
  })

  it.each([null, undefined, 'text', 42, [], { nodes: 'x' }, { nodePositions: { A: { x: 'a' } } }])(
    'gives an empty result for %j',
    value => {
      const result = readModelStyles(value)

      expect(result.viewport).toBeUndefined()
      expect(result.positionByKey.size).toBe(0)
    },
  )
})
