import { describe, expect, it } from 'vitest'

import { everyNodeTypePipeline, savedAs } from '@/test-support/pipelineFixtures'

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
