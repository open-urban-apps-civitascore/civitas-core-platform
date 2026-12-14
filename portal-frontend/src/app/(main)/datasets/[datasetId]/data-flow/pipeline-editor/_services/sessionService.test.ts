import { describe, expect, it } from 'vitest'

import { everyNodeTypePipeline, GEO_TABLE_ID, savedAs } from '@/test-support/pipelineFixtures'

import { buildPipelinePayload } from './payloadBuilderService'
import { createSessionFromBackendDTO } from './sessionService'

/**
 * The reload path: the editor rehydrates from `styles`, and takes only the API call of a source node from the CORE
 * model. These cases send a saved pipeline through JSON and back, which is the part of the reload that needs no
 * server.
 */

describe('createSessionFromBackendDTO', () => {
  const source = everyNodeTypePipeline()
  const reloaded = () => createSessionFromBackendDTO(savedAs(source)).pipeline

  it('restores every node with its type, position and data', () => {
    expect(reloaded().nodes).toEqual(source.nodes)
  })

  it('restores the edges', () => {
    expect(reloaded().edges).toEqual(source.edges)
  })

  it('restores the viewport the pipeline was saved with', () => {
    expect(reloaded().viewport).toEqual({ x: 12, y: -34, zoom: 1.5 })
  })

  it('exports the same CORE model when saved again', () => {
    expect(buildPipelinePayload(reloaded(), []).model).toEqual(buildPipelinePayload(source, []).model)
  })

  it('removes a stored selection from nodes and edges', () => {
    const dto = savedAs(source)
    const savedWithSelection = {
      ...dto,
      styles: {
        ...dto.styles,
        nodes: dto.styles.nodes.map(node => ({ ...node, selected: true })),
        edges: dto.styles.edges.map(edge => ({ ...edge, selected: true })),
      },
    }

    const { nodes, edges } = createSessionFromBackendDTO(savedWithSelection).pipeline

    expect(nodes).toEqual(source.nodes)
    expect(edges).toEqual(source.edges)
    nodes.forEach(node => expect(node).not.toHaveProperty('selected'))
    edges.forEach(edge => expect(edge).not.toHaveProperty('selected'))
  })
})

describe('createSessionFromBackendDTO — API call of a source node', () => {
  const API_CALL_ID = '5b0f2a4e-6a1d-4c39-9a51-1d1c33a0b0aa'

  const savedWithHttpSource = () => {
    const pipeline = everyNodeTypePipeline()
    return savedAs({
      ...pipeline,
      nodes: pipeline.nodes.map(node =>
        node.id === 'src-1'
          ? { ...node, data: { ...node.data, apiCallId: API_CALL_ID, entityMetadata: { connector: 'HTTP' } } }
          : node,
      ),
    })
  }

  const sourceData = (dto: ReturnType<typeof savedAs>) =>
    createSessionFromBackendDTO(dto).pipeline.nodes.find(node => node.id === 'src-1')?.data as Record<string, unknown>

  const modelSource = (dto: ReturnType<typeof savedAs>) =>
    (dto.model as { nodes: Record<string, unknown>[] }).nodes.find(node => node.id === 'src-1')!

  it('keeps the API call that the model names', () => {
    expect(sourceData(savedWithHttpSource()).apiCallId).toBe(API_CALL_ID)
  })

  it('drops the API call of the layout when the model names none any more', () => {
    const dto = savedWithHttpSource()
    delete modelSource(dto).apiCallId

    expect(sourceData(dto).apiCallId).toBeUndefined()
  })

  it('drops the API call name that the layout held before API calls had ids', () => {
    const dto = savedWithHttpSource()
    const layoutSource = dto.styles.nodes.find(node => node.id === 'src-1')!
    layoutSource.data = { ...layoutSource.data, apiCallName: 'Archive' } as typeof layoutSource.data

    expect(sourceData(dto)).not.toHaveProperty('apiCallName')
  })
})

// A migration wrote the table and entity type ids into the model only, so the layout can lack them.
describe('createSessionFromBackendDTO — table and entity type of a sink node', () => {
  const ENTITY_TYPE_ID = '9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d'

  const ngsiLdNode = {
    id: 'ngsi-1',
    type: 'ngsiLd',
    position: { x: 0, y: 0 },
    data: { label: 'NGSI-LD', configured: false, entityType: 'ngsiLd', entityTypeId: ENTITY_TYPE_ID },
  }

  const saved = () => {
    const pipeline = everyNodeTypePipeline()
    return savedAs({ ...pipeline, nodes: [...pipeline.nodes, ngsiLdNode] as typeof pipeline.nodes })
  }
  const dataOf = (dto: ReturnType<typeof savedAs>, nodeId: string) =>
    createSessionFromBackendDTO(dto).pipeline.nodes.find(node => node.id === nodeId)?.data as Record<string, unknown>
  const layoutNode = (dto: ReturnType<typeof savedAs>, nodeId: string) =>
    dto.styles.nodes.find(node => node.id === nodeId)!
  const modelNode = (dto: ReturnType<typeof savedAs>, nodeId: string) =>
    (dto.model as { nodes: Record<string, unknown>[] }).nodes.find(node => node.id === nodeId)!

  it('takes the table of a Geo node from the model when the layout lacks it and marks the node configured', () => {
    const dto = saved()
    layoutNode(dto, 'sink-1').data = { ...layoutNode(dto, 'sink-1').data, tableId: '', configured: false } as never

    expect(dataOf(dto, 'sink-1')).toMatchObject({ tableId: GEO_TABLE_ID, configured: true })
  })

  it('marks a Geo node unconfigured when the model names no table', () => {
    const dto = saved()
    delete modelNode(dto, 'sink-1').tableId

    expect(dataOf(dto, 'sink-1')).toMatchObject({ tableId: '', configured: false })
  })

  it('takes the entity type of an NGSI-LD node from the model and drops the fields of the old node shape', () => {
    const dto = saved()
    layoutNode(dto, 'ngsi-1').data = {
      label: 'NGSI-LD',
      configured: true,
      entityType: 'ngsiLd',
      ngsiLdEntityType: 'WeatherObserved',
      dataStructureVersionId: 'ds-1/v-1',
      dataStructureUrn: 'urn:test:element:weather',
    } as never

    const data = dataOf(dto, 'ngsi-1')
    expect(data).toMatchObject({ entityTypeId: ENTITY_TYPE_ID, configured: true })
    expect(data).not.toHaveProperty('ngsiLdEntityType')
    expect(data).not.toHaveProperty('dataStructureVersionId')
    expect(data).not.toHaveProperty('dataStructureUrn')
  })

  it('marks an NGSI-LD node unconfigured when the model names no entity type', () => {
    const dto = saved()
    delete modelNode(dto, 'ngsi-1').entityTypeId
    layoutNode(dto, 'ngsi-1').data = { ...layoutNode(dto, 'ngsi-1').data, configured: true } as never

    expect(dataOf(dto, 'ngsi-1')).toMatchObject({ entityTypeId: '', configured: false })
  })

  it('keeps the layout values of a node that the model does not have', () => {
    const dto = saved()
    const model = dto.model as { nodes: Record<string, unknown>[] }
    model.nodes = model.nodes.filter(node => node.id !== 'ngsi-1')

    expect(dataOf(dto, 'ngsi-1')).toMatchObject({ entityTypeId: ENTITY_TYPE_ID, configured: true })
  })
})
