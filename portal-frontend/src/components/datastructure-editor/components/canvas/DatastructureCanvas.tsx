'use client'

import {
  Background,
  BackgroundVariant,
  type Connection,
  ConnectionMode,
  Controls,
  type EdgeChange,
  type NodeChange,
  ReactFlow,
  useReactFlow,
} from '@xyflow/react'
import { JSX, useCallback, useMemo } from 'react'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useReadOnly } from '../../hooks/use-read-only'
import type { ElementType } from '../../types/elements'
import { edgeTypes as datastructureEdgeTypes } from '../edges/edgeTypes'
import { RelationshipMarkers } from '../edges/RelationshipMarkers'
import { nodeTypes as datastructureNodeTypes } from '../nodes/nodeTypes'

interface DatastructureCanvasProps {
  className?: string
  placeHolder?: JSX.Element
}

export const DatastructureCanvas: React.FC<DatastructureCanvasProps> = props => {
  const { className, placeHolder } = props
  const { isReadOnly } = useReadOnly()
  const { diagram, dispatch, addEdge, validateConnection, addNode, isDirty } = useActiveDiagram()
  const { screenToFlowPosition } = useReactFlow()

  // Node types registry - node components
  const nodeTypes = useMemo(() => datastructureNodeTypes, [])

  // Edge types registry - edge components
  const edgeTypes = useMemo(() => datastructureEdgeTypes, [])

  const onNodesChange = useCallback(
    (changes: NodeChange[]) => {
      dispatch({ type: 'NODE_CHANGES', payload: changes })
    },
    [dispatch],
  )

  const onNodeSelect = useCallback(
    (changes: NodeChange[]) => {
      const filtered = isReadOnly ? changes.filter(c => c.type === 'select') : changes

      dispatch({ type: 'NODE_CHANGES', payload: filtered })
    },
    [dispatch, isReadOnly],
  )

  const onEdgesChange = useCallback(
    (changes: EdgeChange[]) => {
      dispatch({ type: 'EDGE_CHANGES', payload: changes })
    },
    [dispatch],
  )

  const onEdgeSelect = useCallback(
    (changes: EdgeChange[]) => {
      const filtered = isReadOnly ? changes.filter(c => c.type === 'select') : changes

      dispatch({ type: 'EDGE_CHANGES', payload: filtered })
    },
    [dispatch, isReadOnly],
  )

  const onConnect = useCallback(
    (connection: Connection) => {
      if (validateConnection(connection)) {
        addEdge(connection)
      }
    },
    [validateConnection, addEdge],
  )

  const onDragOver = useCallback((event: React.DragEvent) => {
    event.preventDefault()
    event.dataTransfer.dropEffect = 'move'
  }, [])

  const onDrop = useCallback(
    (event: React.DragEvent) => {
      event.preventDefault()

      const elementType = event.dataTransfer.getData('application/reactflow') as ElementType

      if (!elementType) {
        return
      }

      const position = screenToFlowPosition({
        x: event.clientX,
        y: event.clientY,
      })

      const NodeCreationContext = {
        elementType,
        position,
      }

      addNode(NodeCreationContext)
    },
    [screenToFlowPosition, addNode],
  )

  if (!diagram) {
    return (
      <div className={`h-full w-full flex items-center justify-center ${className}`}>
        <p className="text-gray-500">No diagram available</p>
      </div>
    )
  }

  return (
    <div className={`h-full w-full ${className}`}>
      <RelationshipMarkers />
      {diagram.nodes.length === 0 && !isDirty && placeHolder && (
        <div className="pointer-events-none absolute inset-0 flex items-center justify-center">{placeHolder}</div>
      )}
      <ReactFlow
        nodesDraggable={!isReadOnly}
        nodesConnectable={!isReadOnly}
        nodes={diagram.nodes}
        edges={diagram.edges}
        nodeTypes={nodeTypes}
        edgeTypes={edgeTypes}
        onNodesChange={isReadOnly ? onNodeSelect : onNodesChange}
        onEdgesChange={isReadOnly ? onEdgeSelect : onEdgesChange}
        onConnect={isReadOnly ? () => {} : onConnect}
        onDrop={onDrop}
        onDragOver={onDragOver}
        connectionMode={ConnectionMode.Loose}
        fitView
        fitViewOptions={{ padding: 0.1 }}
        className="bg-gray-50"
        deleteKeyCode={['Delete', 'Backspace']}
        multiSelectionKeyCode={['Meta', 'Ctrl']}
      >
        <Background variant={BackgroundVariant.Dots} gap={20} size={1} color="#464646" />
        <Controls position="bottom-left" showZoom showFitView showInteractive={!isReadOnly} />
      </ReactFlow>
    </div>
  )
}
