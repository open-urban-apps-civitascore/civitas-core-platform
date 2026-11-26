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
  useConnection,
  useReactFlow,
  useStoreApi,
} from '@xyflow/react'
import { JSX, useCallback, useEffect, useMemo, useRef } from 'react'

import { CONNECTION_LINE_STYLE } from '../../constants/edgeStyles'
import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useNodeExpansion } from '../../hooks/use-node-expansion'
import { useReadOnly } from '../../hooks/use-read-only'
import { collectCollapsedBranches, collectPartsByContainer } from '../../services/containment'
import { newNodePosition } from '../../services/diagramService'
import type { ElementType } from '../../types/elements'
import { BottomBar } from '../bottom-bar/BottomBar'
import { edgeTypes as datastructureEdgeTypes } from '../edges/edgeTypes'
import { RelationshipMarkers } from '../edges/RelationshipMarkers'
import { nodeTypes as datastructureNodeTypes } from '../nodes/nodeTypes'
import { EmptyCanvasState } from './EmptyCanvasState'

interface DatastructureCanvasProps {
  className?: string
  placeHolder?: JSX.Element
  hasBottomBar?: boolean
  // An empty version shows first actions instead of the bottom bar.
  hasEmptyState?: boolean
}

const FIRST_ELEMENTS_FIT_VIEW_OPTIONS = { padding: 0.1, maxZoom: 1 }

export const DatastructureCanvas: React.FC<DatastructureCanvasProps> = props => {
  const { className, placeHolder, hasBottomBar = true, hasEmptyState = false } = props
  const wrapper = useRef<HTMLDivElement>(null)
  const { isReadOnly } = useReadOnly()
  const { diagram, dispatch, addEdge, validateConnection, addNode, isDirty, selectOnlyEdge } = useActiveDiagram()
  const { screenToFlowPosition, fitView } = useReactFlow()
  const storeApi = useStoreApi()
  const isConnecting = useConnection(connection => connection.inProgress)
  const isConnectionCanceled = useRef(false)
  // The latest selectOnlyEdge, for the call after the timeout.
  const selectOnlyEdgeRef = useRef(selectOnlyEdge)

  useEffect(() => {
    selectOnlyEdgeRef.current = selectOnlyEdge
  }, [selectOnlyEdge])

  // React Flow does not cancel a connection on Escape.
  useEffect(() => {
    if (!isConnecting) return
    const cancelOnEscape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      isConnectionCanceled.current = true
      // Ends the drag in React Flow, auto-pan included.
      document.dispatchEvent(new MouseEvent('mouseup'))
      storeApi.getState().cancelConnection()
    }
    document.addEventListener('keydown', cancelOnEscape)
    return () => document.removeEventListener('keydown', cancelOnEscape)
  }, [isConnecting, storeApi])

  const isEmptyStateShown = hasEmptyState && diagram?.nodes.length === 0
  const isBottomBarShown = hasBottomBar && !isEmptyStateShown
  const wasEmptyStateShown = useRef(isEmptyStateShown)

  // The properties panel appears with the first element and narrows the canvas.
  useEffect(() => {
    const hasLeftEmptyState = wasEmptyStateShown.current && !isEmptyStateShown
    wasEmptyStateShown.current = isEmptyStateShown
    if (!hasLeftEmptyState) return
    // The second frame runs after React Flow has measured the narrower canvas and the new node.
    let frame = requestAnimationFrame(() => {
      frame = requestAnimationFrame(() => void fitView(FIRST_ELEMENTS_FIT_VIEW_OPTIONS))
    })
    return () => cancelAnimationFrame(frame)
  }, [isEmptyStateShown, fitView])

  const { collapsedBranchIds } = useNodeExpansion()
  const partsByContainer = useMemo(() => (diagram ? collectPartsByContainer(diagram) : new Map()), [diagram])
  const collapsedBranches = useMemo(
    () => (diagram && collapsedBranchIds.size > 0 ? collectCollapsedBranches(diagram, collapsedBranchIds) : null),
    [collapsedBranchIds, diagram],
  )

  // Without the inline style that older versions saved with each node.
  const nodes = useMemo(
    () =>
      (diagram?.nodes ?? []).map(({ style: _style, ...node }) => {
        if (collapsedBranches?.hiddenIds.has(node.id)) return { ...node, hidden: true, deletable: false }
        if (!partsByContainer.has(node.id)) return node
        const hiddenBranchCount = collapsedBranches?.countByContainerId.get(node.id)
        const hidingBranchIds = collapsedBranches?.hidingIdsByContainerId.get(node.id)
        return { ...node, data: { ...node.data, hasBranch: true, hiddenBranchCount, hidingBranchIds } }
      }),
    [diagram?.nodes, partsByContainer, collapsedBranches],
  )

  const edges = useMemo(() => {
    const diagramEdges = diagram?.edges ?? []
    if (!collapsedBranches) return diagramEdges
    const { hiddenIds } = collapsedBranches
    return diagramEdges.map(edge =>
      hiddenIds.has(edge.source) || hiddenIds.has(edge.target) ? { ...edge, hidden: true, deletable: false } : edge,
    )
  }, [diagram?.edges, collapsedBranches])

  // A hidden node or edge does not stay selected.
  useEffect(() => {
    if (!collapsedBranches) return
    const nodeChanges: NodeChange[] = nodes
      .filter(node => node.hidden && node.selected)
      .map(node => ({ type: 'select', id: node.id, selected: false }))
    const edgeChanges: EdgeChange[] = edges
      .filter(edge => edge.hidden && edge.selected)
      .map(edge => ({ type: 'select', id: edge.id, selected: false }))
    if (nodeChanges.length > 0) dispatch({ type: 'NODE_CHANGES', payload: nodeChanges })
    if (edgeChanges.length > 0) dispatch({ type: 'EDGE_CHANGES', payload: edgeChanges })
  }, [collapsedBranches, nodes, edges, dispatch])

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
      // The measured sizes go through too, so React Flow can draw nodes built while the editor is read-only.
      const filtered = isReadOnly ? changes.filter(c => c.type === 'select' || c.type === 'dimensions') : changes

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
      if (isConnectionCanceled.current || !validateConnection(connection)) return
      const newEdgeId = addEdge(connection)
      if (!newEdgeId) return
      // Runs after the click that follows the release and clears the selection.
      setTimeout(() => selectOnlyEdgeRef.current(newEdgeId), 0)
    },
    [validateConnection, addEdge],
  )

  const onConnectStart = useCallback(() => {
    isConnectionCanceled.current = false
  }, [])

  const addElementAtCenter = useCallback(
    (elementType: ElementType) => {
      const bounds = wrapper.current?.getBoundingClientRect()
      if (!bounds) return
      const center = screenToFlowPosition({ x: bounds.left + bounds.width / 2, y: bounds.top + bounds.height / 2 })
      addNode({ elementType, position: newNodePosition(diagram?.nodes ?? [], center) })
    },
    [screenToFlowPosition, addNode, diagram?.nodes],
  )

  if (!diagram) {
    return (
      <div className={`h-full w-full flex items-center justify-center ${className}`}>
        <p className="text-gray-500">No diagram available</p>
      </div>
    )
  }

  return (
    <div ref={wrapper} className={`@container relative h-full w-full ${className}`} data-testid="datastructureCanvas">
      <RelationshipMarkers />
      {diagram.nodes.length === 0 && !isDirty && placeHolder && (
        <div className="pointer-events-none absolute inset-0 flex items-center justify-center">{placeHolder}</div>
      )}
      <ReactFlow
        nodesDraggable={!isReadOnly}
        nodesConnectable={!isReadOnly}
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
        edgeTypes={edgeTypes}
        onNodesChange={isReadOnly ? onNodeSelect : onNodesChange}
        onEdgesChange={isReadOnly ? onEdgeSelect : onEdgesChange}
        onConnect={isReadOnly ? () => {} : onConnect}
        onConnectStart={onConnectStart}
        connectionLineStyle={CONNECTION_LINE_STYLE}
        connectionMode={ConnectionMode.Loose}
        fitView
        fitViewOptions={{ padding: 0.1 }}
        className="bg-[#fafafa]"
        deleteKeyCode={['Delete', 'Backspace']}
        multiSelectionKeyCode={['Meta', 'Ctrl']}
      >
        <Background variant={BackgroundVariant.Dots} gap={20} size={1} color="#464646" />
        {/* On a narrow canvas the controls move up above the bottom bar. */}
        <Controls
          position="bottom-left"
          className={isBottomBarShown ? '@max-3xl:!mb-16' : undefined}
          showZoom
          showFitView
          showInteractive={!isReadOnly}
        />
        {isBottomBarShown && <BottomBar onAddElement={addElementAtCenter} />}
      </ReactFlow>
      {isEmptyStateShown && (
        <div className="pointer-events-none absolute inset-0 z-10 flex items-center justify-center">
          <EmptyCanvasState onAddElement={addElementAtCenter} />
        </div>
      )}
    </div>
  )
}
