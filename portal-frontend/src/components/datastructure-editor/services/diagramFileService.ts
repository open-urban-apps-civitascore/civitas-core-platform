import { DataStructureDraftSchema, DataStructureSchema } from '@/generated/core'

import type { DatastructureDiagram } from '../types/diagram'
import { exportToJsonSchema } from './jsonSchemaExportService'
import { diagramFromJsonSchema, SchemaImportError } from './jsonSchemaImportService'

export const MAX_IMPORT_FILE_SIZE_BYTES = 5 * 1024 * 1024 // 5 MB

export type DiagramImportErrorCode =
  'FILE_TOO_LARGE' | 'INVALID_JSON' | 'INVALID_DATASTRUCTURE_DOCUMENT' | 'UNREADABLE_MODEL'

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
 * Builds the serialized CORE DataStructure document: the JSON Schema of the diagram, without layout.
 *
 * @throws SchemaExportError if root resolution fails (e.g. cycles or ambiguous roots).
 */
export const buildDiagramExport = (diagram: DatastructureDiagram): Record<string, unknown> =>
  exportToJsonSchema(diagram)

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
 * Validates the root document: one read from the platform satisfies DataStructureSchema, one the
 * editor exported satisfies DataStructureDraftSchema. The diagram is built from the JSON Schema
 * only, with the layout the standard import uses. 'x-ui-styles' is not read.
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

  const coreValidation = DataStructureSchema.safeParse(parsed)
  if (!coreValidation.success && !DataStructureDraftSchema.safeParse(parsed).success) {
    throw new DiagramImportError(
      'INVALID_DATASTRUCTURE_DOCUMENT',
      'Document does not conform to the CORE DataStructure schema.',
      coreValidation.error.issues,
    )
  }

  const doc = parsed as Record<string, unknown>
  const docTitle = typeof doc.title === 'string' && doc.title.trim().length > 0 ? doc.title.trim() : undefined
  const fileTitle = file.name ? file.name.replace(/\.[^/.]+$/, '').trim() : undefined

  return { diagram: derivedDiagram(doc, docTitle || fileTitle), document: doc }
}

/** The diagram of a document, read from its JSON Schema. */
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
