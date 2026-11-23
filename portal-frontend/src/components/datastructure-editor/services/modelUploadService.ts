/**
 * Model Upload Service
 *
 * Builds the payload for saving data structure models to the backend.
 * - styles: viewport and node positions by `$defs` member key
 * - model: JSON Schema document
 */

import type { DatastructureStyles } from '@/types/datastructures'

import type { DatastructureDiagram } from '../types/diagram'
import { assignDefKeys, exportToJsonSchema } from './jsonSchemaExportService'

export interface DatastructureModelPayload {
  name: string
  description: string
  styles: DatastructureStyles
  model: Record<string, unknown>
}

const nodePositionsByKey = (diagram: DatastructureDiagram): DatastructureStyles['nodePositions'] => {
  const placedNodes = diagram.nodes.filter(node => node.data?.element)
  const elements = placedNodes.map(node => node.data.element)
  const keyById = assignDefKeys(elements)
  const positions: DatastructureStyles['nodePositions'] = {}
  for (const node of placedNodes) {
    const key = keyById.get(node.data.element.id)
    if (key !== undefined) positions[key] = node.position
  }
  return positions
}

export const buildDatastructureModelPayload = (diagram: DatastructureDiagram): DatastructureModelPayload => {
  const styles: DatastructureStyles = {
    viewport: diagram.viewport,
    nodePositions: nodePositionsByKey(diagram),
  }
  const model = exportToJsonSchema(diagram)

  return {
    name: diagram.name,
    description: '-',
    styles,
    model,
  }
}
