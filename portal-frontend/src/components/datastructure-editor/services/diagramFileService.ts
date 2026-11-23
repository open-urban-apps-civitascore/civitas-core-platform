import { DataStructureDraftSchema, DataStructureSchema } from '@/generated/core'

import type { DatastructureDiagram, DatastructureEdge, DatastructureNode } from '../types/diagram'
import type { DatastructureElement } from '../types/elements'
import { DatastructureDiagramSchema } from './diagramSchema'
import { diagramFromJsonSchema, SchemaImportError } from './jsonSchemaImportService'
import { buildDatastructureModelPayload } from './modelUploadService'

export const MAX_IMPORT_FILE_SIZE_BYTES = 5 * 1024 * 1024 // 5 MB

export type DiagramImportErrorCode =
  'FILE_TOO_LARGE' | 'INVALID_JSON' | 'INVALID_DATASTRUCTURE_DOCUMENT' | 'INVALID_DIAGRAM_SCHEMA' | 'UNREADABLE_MODEL'

export class DiagramImportError extends Error {
  readonly code: DiagramImportErrorCode
  readonly details?: unknown

  constructor(code: DiagramImportErrorCode, message: string, details?: unknown) {
    super(message)
    this.name = 'DiagramImportError'
    this.code = code
    this.details = details
  }
}

/**
 * Builds the default export filename according to the convention:
 * <data structure name>-<version name>.json
 *
 * Invalid filesystem characters are sanitized to underscores while preserving spaces, dots, dashes, and Unicode letters.
 * When version is absent, 'draft' is used as fallback.
 * When name is absent, 'datastructure' is used as fallback.
 */
export const buildDiagramFileName = (dataStructureName?: string, versionName?: string | null): string => {
  const sanitizePart = (val?: string | null, fallback = ''): string => {
    const trimmed = val?.trim() || ''
    const sanitized = trimmed.replace(/[/\\:*?"<>|\x00-\x1f\x7f]/g, '_').trim()
    return sanitized || fallback
  }

  const cleanName = sanitizePart(dataStructureName, 'datastructure')
  const cleanVersion = sanitizePart(versionName, 'draft')
  return `${cleanName}-${cleanVersion}.json`
}

/**
 * Strips transient React Flow and runtime editor fields from the diagram:
 * - Diagram: lastModified, isDirty
 * - Nodes: measured, selected, dragging, style, dragHandle, data.isSelected, data.isDirty
 * - Edges: selected, data.isSelected, data.isDirty
 */
export const cleanDiagramForExport = (diagram: DatastructureDiagram): Record<string, unknown> => {
  const cleanedNodes = diagram.nodes.map(node => {
    const rawData = (node.data || {}) as Record<string, unknown>
    const { isSelected: _nodeSelected, isDirty: _nodeDirty, ...cleanData } = rawData

    return {
      id: node.id,
      type: node.type,
      position: {
        x: node.position.x,
        y: node.position.y,
      },
      data: cleanData,
    }
  })

  const cleanedEdges = diagram.edges.map(edge => {
    const rawData = (edge.data || {}) as Record<string, unknown>
    const { isSelected: _edgeSelected, isDirty: _edgeDirty, ...cleanData } = rawData

    return {
      id: edge.id,
      type: edge.type,
      source: edge.source,
      target: edge.target,
      ...(edge.sourceHandle ? { sourceHandle: edge.sourceHandle } : {}),
      ...(edge.targetHandle ? { targetHandle: edge.targetHandle } : {}),
      data: cleanData,
    }
  })

  const result: Record<string, unknown> = {
    id: diagram.id,
    name: diagram.name,
    nodes: cleanedNodes,
    edges: cleanedEdges,
  }

  if (diagram.description) {
    result.description = diagram.description
  }

  if (diagram.viewport) {
    result.viewport = {
      x: diagram.viewport.x,
      y: diagram.viewport.y,
      zoom: diagram.viewport.zoom,
    }
  }

  // The published structures the diagram was built from: a file carries its provenance like a save.
  if (diagram.importedStructures?.length) {
    result.importedStructures = diagram.importedStructures.map(({ urn, name }) => ({ urn, name }))
  }

  return result
}

/**
 * Builds the complete serialized CORE DataStructure document with the diagram embedded
 * under 'x-ui-styles', matching the format persisted by Model Forge.
 *
 * @throws SchemaExportError if root resolution fails (e.g. cycles or ambiguous roots).
 */
export const buildDiagramExport = (diagram: DatastructureDiagram): Record<string, unknown> => {
  const { model } = buildDatastructureModelPayload(diagram)
  const cleanedDiagram = cleanDiagramForExport(diagram)

  return {
    ...model,
    'x-ui-styles': cleanedDiagram,
  }
}

/**
 * Initiates a browser file download of the serialized document.
 */
export const downloadDiagramFile = (document: Record<string, unknown>, filename: string): void => {
  const blob = new Blob([JSON.stringify(document, null, 2)], { type: 'application/json' })
  const url = URL.createObjectURL(blob)

  const link = window.document.createElement('a')
  link.href = url
  link.download = filename
  window.document.body.appendChild(link)
  link.click()
  window.document.body.removeChild(link)

  URL.revokeObjectURL(url)
}

/** A read import file: the diagram to show, and the document it came from, for a merge. */
export interface DiagramImportFile {
  diagram: DatastructureDiagram
  document: Record<string, unknown>
}

/**
 * Reads, parses, and validates an uploaded CORE DataStructure file.
 *
 * @see readImportFile
 * @throws DiagramImportError with specific error codes for each failure category.
 */
export const readDiagramFile = async (file: File): Promise<DatastructureDiagram> => (await readImportFile(file)).diagram

/**
 * Reads, parses, and validates an uploaded CORE DataStructure file.
 *
 * Performs a two-stage validation:
 * 1. Stage 1: Validates the root CORE JSON document envelope: a document read from the platform
 *    satisfies DataStructureSchema, one the editor exported satisfies DataStructureDraftSchema.
 * 2. Stage 2: Validates the embedded diagram in 'x-ui-styles' via DatastructureDiagramSchema.
 *
 * A document without 'x-ui-styles' was not drawn: it came from the API, from a Data source, or it is
 * a structure the platform publishes. Its diagram is derived from the model, with the layout the
 * standard import uses — the same thing the editor does when it opens such a version.
 *
 * Generates a fresh diagram ID while preserving all nodes, coordinates, and relationships.
 *
 * @throws DiagramImportError with specific error codes for each failure category.
 */
export const readImportFile = async (file: File): Promise<DiagramImportFile> => {
  if (file.size > MAX_IMPORT_FILE_SIZE_BYTES) {
    throw new DiagramImportError(
      'FILE_TOO_LARGE',
      `File size (${(file.size / (1024 * 1024)).toFixed(2)} MB) exceeds maximum allowed size of ${MAX_IMPORT_FILE_SIZE_BYTES / (1024 * 1024)} MB.`,
    )
  }

  let text: string
  try {
    if (typeof file.text === 'function') {
      text = await file.text()
    } else {
      text = await new Promise<string>((resolve, reject) => {
        const reader = new FileReader()
        reader.onload = () => resolve(reader.result as string)
        reader.onerror = () => reject(reader.error)
        reader.readAsText(file)
      })
    }
  } catch (error) {
    throw new DiagramImportError('INVALID_JSON', 'Failed to read file contents.', error)
  }

  let parsed: unknown
  try {
    parsed = JSON.parse(text)
  } catch (error) {
    throw new DiagramImportError('INVALID_JSON', 'File is not a valid JSON document.', error)
  }

  if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
    throw new DiagramImportError('INVALID_DATASTRUCTURE_DOCUMENT', 'Document root must be a JSON object.')
  }

  // Stage 1: Validate CORE DataStructure schema
  const coreValidation = DataStructureSchema.safeParse(parsed)
  if (!coreValidation.success && !DataStructureDraftSchema.safeParse(parsed).success) {
    throw new DiagramImportError(
      'INVALID_DATASTRUCTURE_DOCUMENT',
      'Document does not conform to the CORE DataStructure schema.',
      coreValidation.error.issues,
    )
  }

  const doc = parsed as Record<string, unknown>
  const uiStyles = doc['x-ui-styles']
  const docTitle = typeof doc.title === 'string' && doc.title.trim().length > 0 ? doc.title.trim() : undefined
  const fileTitle = file.name ? file.name.replace(/\.[^/.]+$/, '').trim() : undefined

  if (!uiStyles || typeof uiStyles !== 'object' || Array.isArray(uiStyles)) {
    return { diagram: derivedDiagram(doc, docTitle || fileTitle), document: doc }
  }

  // Stage 2: Validate diagram structure in x-ui-styles
  const diagramValidation = DatastructureDiagramSchema.safeParse(uiStyles)
  if (!diagramValidation.success) {
    throw new DiagramImportError(
      'INVALID_DIAGRAM_SCHEMA',
      "The diagram data in 'x-ui-styles' failed validation.",
      diagramValidation.error.issues,
    )
  }

  const validDiagram = diagramValidation.data

  const diagramName =
    validDiagram.name?.trim().length > 0 ? validDiagram.name.trim() : docTitle || fileTitle || 'Imported Diagram'

  const normalizedNodes: DatastructureNode[] = validDiagram.nodes.map(node => ({
    id: node.id,
    type: node.type,
    position: {
      x: node.position.x,
      y: node.position.y,
    },
    data: {
      ...node.data,
      element: node.data.element as DatastructureElement,
      label: node.data.label || node.data.element.name,
    },
  }))

  const normalizedEdges: DatastructureEdge[] = validDiagram.edges.map(edge => ({
    id: edge.id,
    type: edge.type,
    source: edge.source,
    target: edge.target,
    ...(edge.sourceHandle ? { sourceHandle: edge.sourceHandle } : {}),
    ...(edge.targetHandle ? { targetHandle: edge.targetHandle } : {}),
    data: {
      ...edge.data,
      relationship: edge.data?.relationship || {
        id: edge.id,
        type: edge.type,
        source: edge.source,
        target: edge.target,
      },
    },
  }))

  const importedDiagram: DatastructureDiagram = {
    id: crypto.randomUUID(),
    name: diagramName,
    nodes: normalizedNodes,
    edges: normalizedEdges,
    lastModified: new Date(),
    isDirty: true,
  }

  if (validDiagram.description || (typeof doc.description === 'string' && doc.description.trim())) {
    importedDiagram.description = validDiagram.description || (doc.description as string).trim()
  }

  if (validDiagram.viewport) {
    importedDiagram.viewport = {
      x: validDiagram.viewport.x,
      y: validDiagram.viewport.y,
      zoom: validDiagram.viewport.zoom,
    }
  }

  // The published structures the diagram was built from. Without them the next save would record no
  // provenance for classes that came from one.
  if (validDiagram.importedStructures?.length) {
    importedDiagram.importedStructures = validDiagram.importedStructures
  }

  return { diagram: importedDiagram, document: doc }
}

/** The diagram of a document nobody drew, read from its model. */
const derivedDiagram = (doc: Record<string, unknown>, name: string | undefined): DatastructureDiagram => {
  try {
    return { ...diagramFromJsonSchema(doc, name || 'Imported Diagram'), isDirty: true }
  } catch (error) {
    if (!(error instanceof SchemaImportError)) throw error
    throw new DiagramImportError('UNREADABLE_MODEL', `The model cannot be read: ${error.message}`, {
      construct: error.construct,
    })
  }
}
