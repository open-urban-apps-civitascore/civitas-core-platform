/**
 * Model Upload Service
 *
 * Builds the payload for saving data structure models to the backend.
 *
 * Separates concerns:
 * - styles: React Flow config (viewport + node positions) for frontend reload
 * - model: JSON Schema document (without layout info)
 */

import type { DatastructureDiagram } from '../types/diagram'
import { exportToJsonSchema } from './jsonSchemaExportService'

export interface DatastructureModelStylesPayload {
  viewport?: { x: number; y: number; zoom: number }
  nodePositions: Record<string, { x: number; y: number }>
}

export interface DatastructureModelPayload {
  name: string
  description: string
  styles: DatastructureModelStylesPayload
  model: Record<string, unknown>
}

/**
 * Builds the complete DatastructureModelPayload for backend API submission.
 *
 * @param diagram - The diagram with nodes, edges, and viewport
 * @returns The payload ready to be sent to the backend
 */
export const buildDatastructureModelPayload = (diagram: DatastructureDiagram): DatastructureModelPayload => {
  // 1. Extract styles (viewport + node positions for reload)
  const styles: DatastructureModelStylesPayload = {
    viewport: diagram.viewport,
    nodePositions: Object.fromEntries(diagram.nodes.map(node => [node.id, node.position])),
  }

  // 2. Build the JSON Schema model (without layout info - styles are stored separately)
  const model = exportToJsonSchema(diagram)

  // 3. Assemble payload
  return {
    name: diagram.name,
    description: '-',
    styles,
    model,
  }
}
