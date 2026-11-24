import { z } from 'zod'

import { type DatastructureStyles, DatastructureStylesSchema } from '@/types/datastructures'

import { assignDefKeys } from './jsonSchemaExportService'

type Position = DatastructureStyles['nodePositions'][string]

export interface ModelStyles {
  viewport?: DatastructureStyles['viewport']
  positionByKey: Map<string, Position>
}

const PositionSchema = DatastructureStylesSchema.shape.nodePositions.valueType

const OldStylesSchema = z.object({
  viewport: DatastructureStylesSchema.shape.viewport,
  nodes: z.array(
    z.object({
      position: PositionSchema,
      data: z.object({ element: z.object({ id: z.string(), name: z.string() }).optional() }).optional(),
    }),
  ),
})

const readOldStyles = (styles: z.infer<typeof OldStylesSchema>): ModelStyles => {
  const placed = styles.nodes.flatMap(node =>
    node.data?.element ? [{ element: node.data.element, position: node.position }] : [],
  )
  const keyById = assignDefKeys(placed.map(entry => entry.element))
  const positionByKey = new Map<string, Position>()
  for (const { element, position } of placed) {
    const key = keyById.get(element.id)
    if (key) positionByKey.set(key, position)
  }
  return { viewport: styles.viewport, positionByKey }
}

export const readModelStyles = (styles: unknown): ModelStyles => {
  const current = DatastructureStylesSchema.safeParse(styles)
  if (current.success) {
    return {
      viewport: current.data.viewport,
      positionByKey: new Map(Object.entries(current.data.nodePositions)),
    }
  }
  const old = OldStylesSchema.safeParse(styles)
  if (old.success) return readOldStyles(old.data)
  return { positionByKey: new Map() }
}
