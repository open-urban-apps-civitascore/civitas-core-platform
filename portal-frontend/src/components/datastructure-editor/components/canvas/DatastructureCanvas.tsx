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
import { JSX, useCallback, useMemo, useRef } from 'react'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useReadOnly } from '../../hooks/use-read-only'
import type { ElementType } from '../../types/elements'
import { BottomBar } from '../bottom-bar/BottomBar'
import { edgeTypes as datastructureEdgeTypes } from '../edges/edgeTypes'
import { RelationshipMarkers } from '../edges/RelationshipMarkers'
import { nodeTypes as datastructureNodeTypes } from '../nodes/nodeTypes'

interface DatastructureCanvasProps {
  className?: string
  placeHolder?: JSX.Element
  hasBottomBar?: boolean
}

export const DatastructureCanvas: React.FC<DatastructureCanvasProps> = props => {
  const { className, placeHolder, hasBottomBar = true } = props
  const wrapper = useRef<HTMLDivElement>(null)
  const { isReadOnly } = useReadOnly()
  const { diagram, dispatch, addEdge, validateConnection, addNode, isDirty } = useActiveDiagram()
  const { screenToFlowPosition } = useReactFlow()

  // Without the inline style that older versions saved with each node.
  const nodes = useMemo(() => (diagram?.nodes ?? []).map(({ style: _style, ...node }) => node), [diagram?.nodes])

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

  const addElementAtCenter = useCallback(
    (elementType: ElementType) => {
      const bounds = wrapper.current?.getBoundingClientRect()
      if (!bounds) return
      const position = screenToFlowPosition({ x: bounds.left + bounds.width / 2, y: bounds.top + bounds.height / 2 })
      addNode({ elementType, position })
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
    <div ref={wrapper} className={`h-full w-full ${className}`} data-testid="datastructureCanvas">
      <RelationshipMarkers />
      {diagram.nodes.length === 0 && !isDirty && placeHolder && (
        <div className="pointer-events-none absolute inset-0 flex items-center justify-center">{placeHolder}</div>
      )}
      <ReactFlow
        nodesDraggable={!isReadOnly}
        nodesConnectable={!isReadOnly}
        nodes={nodes}
        edges={diagram.edges}
        nodeTypes={nodeTypes}
        edgeTypes={edgeTypes}
        onNodesChange={isReadOnly ? onNodeSelect : onNodesChange}
        onEdgesChange={isReadOnly ? onEdgeSelect : onEdgesChange}
        onConnect={isReadOnly ? () => {} : onConnect}
        connectionMode={ConnectionMode.Loose}
        fitView
        fitViewOptions={{ padding: 0.1 }}
        className="bg-[#fcfcfd]"
        deleteKeyCode={['Delete', 'Backspace']}
        multiSelectionKeyCode={['Meta', 'Ctrl']}
      >
        <Background variant={BackgroundVariant.Dots} gap={20} size={1} color="#464646" />
        <Controls position="bottom-left" showZoom showFitView showInteractive={!isReadOnly} />
        {hasBottomBar && <BottomBar onAddElement={addElementAtCenter} />}
      </ReactFlow>
    </div>
  )
}
