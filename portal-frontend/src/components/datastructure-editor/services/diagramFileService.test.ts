import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { DataStructureDraftSchema } from '@/generated/core'

import type { DatastructureDiagram } from '../types/diagram'
import {
  buildDiagramFileName,
  DiagramImportError,
  downloadDiagramFile,
  MAX_IMPORT_FILE_SIZE_BYTES,
  readImportFile,
} from './diagramFileService'
import { exportToJsonSchema, SchemaExportError } from './jsonSchemaExportService'

describe('diagramFileService', () => {
  const sampleDiagram: DatastructureDiagram = {
    id: 'diagram-1',
    name: 'Sample Diagram',
    nodes: [
      {
        id: 'node-1',
        type: 'class',
        position: { x: 50, y: 100 },
        data: {
          element: {
            id: 'node-1',
            name: 'RootClass',
            type: 'class',
            isRoot: true,
            attributes: [
              {
                id: 'attr-1',
                name: 'title',
                type: 'String',
              },
            ],
            operations: [],
          },
          label: 'RootClass',
        },
      },
    ],
    edges: [],
    viewport: { x: 10, y: 20, zoom: 1.5 },
    lastModified: new Date('2026-09-01T12:00:00Z'),
    isDirty: true,
  }

  describe('buildDiagramFileName', () => {
    it('formats filename preserving dots, dashes, spaces and version numbers', () => {
      expect(buildDiagramFileName('School Structure', '1.0.0')).toBe('School Structure-1.0.0.json')
    })

    it('falls back to draft when version is null or undefined or empty', () => {
      expect(buildDiagramFileName('School', null)).toBe('School-draft.json')
      expect(buildDiagramFileName('School', undefined)).toBe('School-draft.json')
      expect(buildDiagramFileName('School', '  ')).toBe('School-draft.json')
    })

    it('falls back to datastructure when name is missing or empty', () => {
      expect(buildDiagramFileName('', '2.0.0')).toBe('datastructure-2.0.0.json')
      expect(buildDiagramFileName(undefined, undefined)).toBe('datastructure-draft.json')
    })

    it('preserves unicode umlauts and replaces forbidden filesystem characters with underscores', () => {
      expect(buildDiagramFileName('Lärm-Karte / 2026: "Test"', 'v1.0')).toBe('Lärm-Karte _ 2026_ _Test_-v1.0.json')
    })
  })

  describe('exportToJsonSchema', () => {
    it('builds a CORE DataStructure draft that holds only the JSON Schema', () => {
      const exported = exportToJsonSchema(sampleDiagram)

      expect(exported.$schema).toBe('https://json-schema.org/draft/2020-12/schema')
      expect(exported['x-ui-styles']).toBeUndefined()
      expect(JSON.stringify(exported)).not.toContain('"position"')
      expect(DataStructureDraftSchema.safeParse(exported).success).toBe(true)
    })

    it('throws SchemaExportError when root resolution fails', () => {
      const cycleDiagram: DatastructureDiagram = {
        id: 'diagram-cycle',
        name: 'Cyclic Diagram',
        nodes: [
          {
            id: 'n-1',
            type: 'class',
            position: { x: 0, y: 0 },
            data: {
              element: { id: 'n-1', name: 'A', type: 'class', attributes: [], operations: [] },
              label: 'A',
            },
          },
          {
            id: 'n-2',
            type: 'class',
            position: { x: 100, y: 0 },
            data: {
              element: { id: 'n-2', name: 'B', type: 'class', attributes: [], operations: [] },
              label: 'B',
            },
          },
        ],
        edges: [
          {
            id: 'e-1',
            type: 'composition',
            source: 'n-1',
            target: 'n-2',
            data: {
              relationship: {
                id: 'rel-1',
                type: 'composition',
                source: 'n-1',
                target: 'n-2',
              },
            },
          },
          {
            id: 'e-2',
            type: 'composition',
            source: 'n-2',
            target: 'n-1',
            data: {
              relationship: {
                id: 'rel-2',
                type: 'composition',
                source: 'n-2',
                target: 'n-1',
              },
            },
          },
        ],
        lastModified: new Date(),
        isDirty: false,
      }

      expect(() => exportToJsonSchema(cycleDiagram)).toThrow(SchemaExportError)
    })
  })

  describe('downloadDiagramFile', () => {
    beforeEach(() => {
      vi.stubGlobal('URL', {
        createObjectURL: vi.fn(() => 'blob:http://localhost/mock-blob-id'),
        revokeObjectURL: vi.fn(),
      })
    })

    afterEach(() => {
      vi.restoreAllMocks()
    })

    it('creates a blob URL and clicks a temporary download anchor', () => {
      const clickMock = vi.fn()
      const createElementSpy = vi.spyOn(window.document, 'createElement').mockReturnValue({
        set href(_val: string) {},
        set download(_val: string) {},
        click: clickMock,
      } as unknown as HTMLAnchorElement)

      const appendChildSpy = vi.spyOn(window.document.body, 'appendChild').mockImplementation(node => node)
      const removeChildSpy = vi.spyOn(window.document.body, 'removeChild').mockImplementation(node => node)

      downloadDiagramFile({ test: true }, 'export.json')

      expect(window.URL.createObjectURL).toHaveBeenCalled()
      expect(createElementSpy).toHaveBeenCalledWith('a')
      expect(appendChildSpy).toHaveBeenCalled()
      expect(clickMock).toHaveBeenCalled()
      expect(removeChildSpy).toHaveBeenCalled()
      expect(window.URL.revokeObjectURL).toHaveBeenCalledWith('blob:http://localhost/mock-blob-id')
    })
  })

  describe('readImportFile', () => {
    it('rejects with FILE_TOO_LARGE when file exceeds MAX_IMPORT_FILE_SIZE_BYTES', async () => {
      const oversizedFile = new File(['{}'], 'oversized.json', { type: 'application/json' })
      Object.defineProperty(oversizedFile, 'size', { value: MAX_IMPORT_FILE_SIZE_BYTES + 1 })

      await expect(readImportFile(oversizedFile)).rejects.toThrow(DiagramImportError)
      await expect(readImportFile(oversizedFile)).rejects.toMatchObject({
        name: 'DiagramImportError',
        code: 'FILE_TOO_LARGE',
      })
    })

    it('rejects with INVALID_JSON when file contains malformed JSON', async () => {
      const malformedFile = new File(['{ invalid json content'], 'broken.json', { type: 'application/json' })

      await expect(readImportFile(malformedFile)).rejects.toThrow(DiagramImportError)
      await expect(readImportFile(malformedFile)).rejects.toMatchObject({
        name: 'DiagramImportError',
        code: 'INVALID_JSON',
      })
    })

    it('rejects with INVALID_DATASTRUCTURE_DOCUMENT when JSON root is not an object', async () => {
      const arrayFile = new File(['[1, 2, 3]'], 'array.json', { type: 'application/json' })
      await expect(readImportFile(arrayFile)).rejects.toMatchObject({
        name: 'DiagramImportError',
        code: 'INVALID_DATASTRUCTURE_DOCUMENT',
      })

      const primitiveFile = new File(['"not an object"'], 'primitive.json', { type: 'application/json' })
      await expect(readImportFile(primitiveFile)).rejects.toMatchObject({
        name: 'DiagramImportError',
        code: 'INVALID_DATASTRUCTURE_DOCUMENT',
      })
    })

    it('rejects with INVALID_DATASTRUCTURE_DOCUMENT when JSON violates CORE DataStructureSchema', async () => {
      const invalidCoreFile = new File([JSON.stringify({ notAValidCoreDocument: true })], 'invalid-core.json', {
        type: 'application/json',
      })

      await expect(readImportFile(invalidCoreFile)).rejects.toMatchObject({
        name: 'DiagramImportError',
        code: 'INVALID_DATASTRUCTURE_DOCUMENT',
      })
    })

    it('builds the diagram from the JSON Schema and places the elements automatically', async () => {
      const exportedDoc = exportToJsonSchema(sampleDiagram)
      const file = new File([JSON.stringify(exportedDoc)], 'no-styles.json', { type: 'application/json' })

      const { diagram, document } = await readImportFile(file)

      expect(diagram.nodes.map(node => node.data.element.name)).toEqual(['RootClass'])
      expect(diagram.isDirty).toBe(true)
      expect(document).toEqual(exportedDoc)
    })

    it('ignores x-ui-styles of an old file, also with invalid content', async () => {
      const exportedDoc = exportToJsonSchema(sampleDiagram)
      const oldStyles = [
        { id: 'x', name: 'Other', nodes: [{ id: 'orphan', position: { x: 1, y: 2 } }], edges: [{ id: 'e' }] },
        'not an object',
        { nodes: 'broken' },
      ]

      for (const styles of oldStyles) {
        const file = new File([JSON.stringify({ ...exportedDoc, 'x-ui-styles': styles })], 'old.json', {
          type: 'application/json',
        })

        const diagram = (await readImportFile(file)).diagram

        expect(diagram.nodes.map(node => node.data.element.name)).toEqual(['RootClass'])
        expect(diagram.edges).toEqual([])
        expect(diagram.importedStructures).toBeUndefined()
      }
    })

    it('builds the model from the JSON Schema when old x-ui-styles disagree with it', async () => {
      const exportedDoc = exportToJsonSchema(sampleDiagram)
      const oldStyles = {
        id: 'old',
        name: 'Old Name',
        nodes: [
          {
            id: 'node-1',
            type: 'class',
            position: { x: 999, y: 999 },
            data: { element: { id: 'node-1', name: 'Renamed', type: 'class', attributes: [], operations: [] } },
          },
        ],
        edges: [],
        viewport: { x: 5, y: 5, zoom: 3 },
        importedStructures: [{ urn: 'urn:core:platform:civitas:datastructure:frost:x:1.0.0', name: 'Pin' }],
      }
      const file = new File([JSON.stringify({ ...exportedDoc, 'x-ui-styles': oldStyles })], 'old.json', {
        type: 'application/json',
      })

      const withoutStyles = new File([JSON.stringify(exportedDoc)], 'plain.json', { type: 'application/json' })

      const diagram = (await readImportFile(file)).diagram

      expect(diagram.nodes.map(node => node.data.element.name)).toEqual(['RootClass'])
      expect(diagram.nodes[0].position).toEqual((await readImportFile(withoutStyles)).diagram.nodes[0].position)
      expect(diagram.viewport).toBeUndefined()
      expect(diagram.importedStructures).toBeUndefined()
    })

    it('gives the imported diagram a new id and marks it dirty', async () => {
      const file = new File([JSON.stringify(exportToJsonSchema(sampleDiagram))], 'valid-structure.json', {
        type: 'application/json',
      })

      const imported = (await readImportFile(file)).diagram

      expect(imported.id).not.toBe(sampleDiagram.id)
      expect(imported.nodes[0].data.label).toBe('RootClass')
      expect(imported.isDirty).toBe(true)
      expect(imported.lastModified).toBeInstanceOf(Date)
    })

    it('names the diagram after the document title, else after the file name', async () => {
      const exportedDoc = exportToJsonSchema(sampleDiagram)

      const withTitle = new File([JSON.stringify({ ...exportedDoc, title: 'Title From Doc' })], 'ignored.json', {
        type: 'application/json',
      })
      expect((await readImportFile(withTitle)).diagram.name).toBe('Title From Doc')

      const withoutTitle = new File(
        [JSON.stringify({ ...exportedDoc, title: undefined })],
        'Emergency_Contact_Model.json',
        {
          type: 'application/json',
        },
      )
      expect((await readImportFile(withoutTitle)).diagram.name).toBe('Emergency_Contact_Model')
    })

    it('gives the same model after an export, an import and an export again', async () => {
      const complexDiagram: DatastructureDiagram = {
        id: 'diagram-roundtrip',
        name: 'School Model',
        nodes: [
          {
            id: 'node-school',
            type: 'class',
            position: { x: 120, y: 80 },
            data: {
              element: {
                id: 'node-school',
                name: 'School',
                type: 'class',
                isRoot: true,
                attributes: [
                  { id: 'attr-1', name: 'schoolName', type: 'String' },
                  { id: 'attr-2', name: 'studentCount', type: 'Integer' },
                ],
                operations: [],
              },
              label: 'School',
            },
          },
          {
            id: 'node-classroom',
            type: 'class',
            position: { x: 420, y: 220 },
            data: {
              element: {
                id: 'node-classroom',
                name: 'Classroom',
                type: 'class',
                attributes: [{ id: 'attr-3', name: 'roomNumber', type: 'String' }],
                operations: [],
              },
              label: 'Classroom',
            },
          },
        ],
        edges: [
          {
            id: 'edge-school-classroom',
            type: 'composition',
            source: 'node-classroom',
            target: 'node-school',
            data: {
              relationship: {
                id: 'rel-school-classroom',
                type: 'composition',
                source: 'node-classroom',
                target: 'node-school',
              },
            },
          },
        ],
        viewport: { x: 15, y: 25, zoom: 1.25 },
        lastModified: new Date('2026-09-01T08:00:00Z'),
        isDirty: false,
      }
      const exported = exportToJsonSchema(complexDiagram)
      const file = new File([JSON.stringify(exported, null, 2)], 'SchoolStructure-1.0.0.json', {
        type: 'application/json',
      })

      const reimported = (await readImportFile(file)).diagram

      expect(exportToJsonSchema(reimported)).toEqual(exported)
      expect(reimported.nodes.map(node => node.data.element.name).sort()).toEqual(['Classroom', 'School'])
      expect(reimported.edges).toHaveLength(1)
      expect(reimported.edges[0].data.relationship.type).toBe('composition')
    })
  })
})
