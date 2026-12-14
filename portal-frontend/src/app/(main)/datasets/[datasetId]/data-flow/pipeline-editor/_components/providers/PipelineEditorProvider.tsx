'use client'

/**
 * PipelineEditorProvider Component
 *
 * Main context provider for the pipeline editor.
 * Manages session state and provides pipeline operations to child components.
 * Integrates with the backend API for CRUD operations on pipelines.
 *
 */

import { useQueryClient } from '@tanstack/react-query'
import type { Connection } from '@xyflow/react'
import { useParams, useSearchParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { type ReactNode, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { toast } from 'sonner'

import { useGetDataset } from '@/app/services/api/datasets/clientRequests'
import { DATASINKS_QUERY_KEY } from '@/app/services/api/datasets/datasinks/clientRequests'
import { useCreateMapping, useDeleteMapping, useUpdateMapping } from '@/app/services/api/mappings/clientRequests'
import {
  useCreatePipeline,
  useDeletePipeline,
  useGetPipelines,
  useUpdatePipeline,
} from '@/app/services/api/pipelines/clientRequests'
import { WarningModal } from '@/components/modals/warning-modal/WarningModal'
import { CONNECTOR_TYPES } from '@/const/connectors'
import { useConfirmation } from '@/hooks/use-confirmation'
import { useDatasetPermissions } from '@/hooks/use-dataset-permissions'
import { useRegisterUnsavedChanges } from '@/hooks/use-register-unsaved-changes'
import type { DataSinkType } from '@/types/datasinks'
import { isConnectorReadable } from '@/types/datasources'
import {
  isDatapoolScopeViolationError,
  isNotDraftError,
  isResourceInUseError,
  isSagaInFlightError,
} from '@/utils/errors'

import { getNodeDef, PIPELINE_NODE_DEFS } from '../../_config/nodeRegistry'
import { CANVAS_CONFIG, NODE_DIMENSIONS } from '../../_constants/pipelineStyles'
import { ActivePipelineProvider } from '../../_hooks/use-active-pipeline'
import { useDatasetStorages } from '../../_hooks/use-dataset-storages'
import { useNodeName } from '../../_hooks/use-node-name'
import { NodeValidationContext } from '../../_hooks/use-node-validation-severity'
import { usePipelineDatasources } from '../../_hooks/use-pipeline-datasources'
import { useReadOnly } from '../../_hooks/use-pipeline-read-only'
import { apiCallIdsOf, withCurrentConnectorTypes } from '../../_services/entityService'
import {
  type NgsiLdDataStructureVersion,
  ngsiLdEntityTypeUsagesOutsideSession,
  ngsiLdEntityTypeVersionConflictOutsideNode,
} from '../../_services/ngsiLdService'
import {
  buildMappingArtifacts,
  buildPipelinePayload,
  createMappingSnapshot,
  getRemovedMappingUrns,
  hasMappingChanged,
  type MappingSnapshot,
  updateNodeData,
} from '../../_services/payloadBuilderService'
import {
  createEmptyPipeline,
  getPipelineStats,
  getSelectedEdges,
  getSelectedNodes,
  isSemanticPipelineChange,
  type PipelineReducerAction,
  pipelineReducerWithReactFlow,
  validateConnection,
} from '../../_services/pipelineService'
import { createSessionFromBackendDTO } from '../../_services/sessionService'
import {
  getNodeValidationSeverity as getNodeValidationSeverityFn,
  type PipelineValidationContext,
  validatePipelineWithNodeStatus,
  type ValidationResultWithNodeStatus,
} from '../../_services/validationService'
import type { ActivePipelineContextValue, PipelineStats, ScreenToFlowPosition } from '../../_types/context'
import type { PipelineNodeData } from '../../_types/nodes'
import type { NodeCreationContext, Pipeline, PipelineEdge, PipelineNode, PipelineNodeType } from '../../_types/pipeline'
import type { PipelineSession, UsePipelineSessionReturn } from '../../_types/session'
import type { ValidationSeverity } from '../nodes/base/BasePipelineNode'

type PreparedSession = { session: PipelineSession; pipeline: Pipeline }

const withoutSelection = (pipeline: Pipeline): Pipeline => ({
  ...pipeline,
  nodes: pipeline.nodes.map(node => ({ ...node, selected: false })),
  edges: pipeline.edges.map(edge => ({ ...edge, selected: false })),
})

// ============================================================================
// Props
// ============================================================================

interface PipelineEditorProviderComponentProps {
  children: ReactNode
  /** Session manager passed from parent - ensures single source of truth */
  sessionManager: UsePipelineSessionReturn
}

// ============================================================================
// Component
// ============================================================================

/**
 * Provider component that wraps the pipeline editor.
 * Combines session management with pipeline operations.
 * Fetches pipelines from backend on mount and provides CRUD operations.
 *
 */
export const PipelineEditorProviderComponent: React.FC<PipelineEditorProviderComponentProps> = ({
  children,
  sessionManager,
}) => {
  const params = useParams<{ datasetId: string }>()
  const searchParams = useSearchParams()
  const requestedPipelineId = searchParams.get('pipeline')
  const t = useTranslations('pipelineEditor')
  const nodeName = useNodeName()
  const datasetId = params.datasetId
  const activeSession = sessionManager.getActiveSession()
  const activeSessionId = activeSession?.id
  const pipeline = activeSession?.pipeline || createEmptyPipeline()

  const queryClient = useQueryClient()

  // ===== Track whether initial load has been done =====
  const hasLoadedRef = useRef(false)
  const loadedPipelineIdsRef = useRef<string[] | null>(null)

  // ===== Backend API Hooks =====
  const pipelinesQuery = useGetPipelines(datasetId)
  const datasetQuery = useGetDataset({ id: datasetId })
  const createPipelineMutation = useCreatePipeline(datasetId)
  const updatePipelineMutation = useUpdatePipeline(datasetId)
  const deletePipelineMutation = useDeletePipeline(datasetId)
  const createMappingMutation = useCreateMapping(datasetId)
  const updateMappingMutation = useUpdateMapping(datasetId)
  const deleteMappingMutation = useDeleteMapping(datasetId)

  const { isReadOnly } = useReadOnly()

  // The Dataset's Data storages. A sink node writes into the storage of its type; the pipeline
  // payload resolves the referenced storages from this list.
  const { dataSinks, isLoading: isLoadingStorages } = useDatasetStorages()

  const { entities: datasources, isFetching: isFetchingDatasources } = usePipelineDatasources()

  const [hasSettledDatasourcesOnOpen, setHasSettledDatasourcesOnOpen] = useState(false)
  useEffect(() => {
    if (!isFetchingDatasources) setHasSettledDatasourcesOnOpen(true)
  }, [isFetchingDatasources])

  const connectorTypeByDatasourceId = useMemo(
    () =>
      new Map(
        datasources.flatMap(datasource =>
          datasource.connector ? [[datasource.id, datasource.connector.connectorType] as const] : [],
        ),
      ),
    [datasources],
  )

  const currentPipelineOf = useCallback(
    (sessionPipeline: Pipeline) => withCurrentConnectorTypes(sessionPipeline, connectorTypeByDatasourceId),
    [connectorTypeByDatasourceId],
  )

  const { canDeletePipeline: canDelete } = useDatasetPermissions(datasetQuery.data?.data)

  // ===== Mapping snapshot for change detection =====
  const mappingSnapshotsRef = useRef<Record<string, MappingSnapshot>>({})

  // ===== Load pipelines from backend on mount =====
  useEffect(() => {
    if (hasLoadedRef.current) return
    if (!pipelinesQuery.data?.data) return

    hasLoadedRef.current = true
    const pipelineDTOs = pipelinesQuery.data.data
    loadedPipelineIdsRef.current = pipelineDTOs.map(dto => dto.id)

    if (pipelineDTOs.length === 0) {
      // No pipelines in backend — keep the default empty session
      return
    }

    // Convert backend DTOs to sessions
    const sessions = pipelineDTOs.map(dto => createSessionFromBackendDTO(dto))
    // Preselect the session whose backend pipeline id matches the ?pipeline= search param,
    // so deep-links from the dataset overview open the right tab.
    const matchedSession = requestedPipelineId ? sessions.find(s => s.pipeline.id === requestedPipelineId) : undefined
    const initialActiveSessionId = matchedSession?.id ?? sessions[0]?.id ?? null

    // Load all sessions into the session manager
    sessionManager.loadSessions(sessions, initialActiveSessionId)

    // Create initial mapping snapshots for change detection. A schema-invalid document here (e.g. stale
    // data predating a schema change) must not crash the whole editor on load — fall back to an empty
    // snapshot, which change detection already treats as "everything is new".
    for (const session of sessions) {
      try {
        mappingSnapshotsRef.current[session.id] = createMappingSnapshot(session.pipeline)
      } catch (error) {
        console.error('Failed to build mapping snapshot for session:', session.name, error)
        mappingSnapshotsRef.current[session.id] = {}
      }
    }
  }, [pipelinesQuery.data, sessionManager, requestedPipelineId])

  // ===== Validation State =====
  const [validationResults, setValidationResults] = useState<Record<string, ValidationResultWithNodeStatus>>({})
  const validationResult = activeSessionId ? (validationResults[activeSessionId] ?? null) : null

  const setValidationResultFor = useCallback((sessionId: string, result: ValidationResultWithNodeStatus | null) => {
    setValidationResults(previous => {
      const next = { ...previous }
      if (result) {
        next[sessionId] = result
      } else {
        delete next[sessionId]
      }
      return next
    })
  }, [])

  const sessionIdsWithErrors = useMemo(() => {
    const sessionIds = Object.keys(validationResults)
    return new Set(sessionIds.filter(sessionId => validationResults[sessionId].errors.length > 0))
  }, [validationResults])
  const [sessionIdsWithValidationPanel, setSessionIdsWithValidationPanel] = useState<Set<string>>(new Set())
  const shouldShowValidationPanel = activeSessionId ? sessionIdsWithValidationPanel.has(activeSessionId) : false

  const showValidationPanelFor = useCallback((sessionIds: string[]) => {
    setSessionIdsWithValidationPanel(previous => new Set([...previous, ...sessionIds]))
  }, [])

  const hideValidationPanel = useCallback(() => {
    if (!activeSessionId) return
    setSessionIdsWithValidationPanel(previous => {
      const next = new Set(previous)
      next.delete(activeSessionId)
      return next
    })
  }, [activeSessionId])

  // ===== Track pipeline changes to invalidate validation =====
  const previousActiveSessionIdRef = useRef(activeSessionId)
  useEffect(() => {
    const isSameSession = previousActiveSessionIdRef.current === activeSessionId
    previousActiveSessionIdRef.current = activeSessionId
    // A tab switch keeps the result and the panel state of the new active pipeline.
    if (activeSessionId && activeSession?.isDirty && isSameSession) {
      setValidationResultFor(activeSessionId, null)
      hideValidationPanel()
    }
  }, [
    activeSession?.isDirty,
    activeSessionId,
    pipeline.nodes.length,
    pipeline.edges.length,
    setValidationResultFor,
    hideValidationPanel,
  ])

  // ===== Memoized Values =====
  const selectedNode = useMemo(() => pipeline.nodes.find(n => n.selected) || null, [pipeline.nodes])

  const selectedEdge = useMemo(() => pipeline.edges.find(e => e.selected) || null, [pipeline.edges])

  const stats: PipelineStats = useMemo(() => getPipelineStats(pipeline), [pipeline])

  // ===== Helper to update pipeline in session =====
  const updatePipeline = useCallback(
    (updater: (pipeline: Pipeline) => Pipeline) => {
      if (!activeSession) return
      const updatedPipeline = updater(activeSession.pipeline)
      sessionManager.updateSessionPipeline(activeSession.id, updatedPipeline)
    },
    [activeSession, sessionManager],
  )

  // ===== Dispatch function =====
  const dispatch = useCallback(
    (action: PipelineReducerAction) => {
      if (!activeSession) return

      // Apply the reducer against the latest pipeline via an updater rather than the
      // closure-captured value. This lets multiple synchronous dispatches compose — e.g.
      // deleting a connected node makes React Flow emit an edge-removal change followed by a
      // node-removal change, and both must build on each other instead of overwriting.
      sessionManager.updateSessionPipeline(activeSession.id, previous => pipelineReducerWithReactFlow(previous, action))

      if (isSemanticPipelineChange(action)) {
        sessionManager.markSessionDirty(activeSession.id)
      } else if (action.type === 'MARK_CLEAN') {
        sessionManager.markSessionClean(activeSession.id)
      }
    },
    [activeSession, sessionManager],
  )

  // ===== Node Operations =====
  const addNode = useCallback(
    (context: NodeCreationContext) => {
      const def = getNodeDef(context.nodeType)
      if (!def) return
      const nodeData = def.createDefaultData()
      const newNode: PipelineNode = {
        id: crypto.randomUUID(),
        type: context.nodeType as PipelineNodeType,
        position: context.position,
        data: nodeData,
      }
      dispatch({ type: 'ADD_NODE', payload: newNode })
    },
    [dispatch],
  )

  const canvasElementRef = useRef<HTMLDivElement>(null)
  const screenToFlowPositionRef = useRef<ScreenToFlowPosition | null>(null)
  const registerScreenToFlowPosition = useCallback((screenToFlowPosition: ScreenToFlowPosition | null) => {
    screenToFlowPositionRef.current = screenToFlowPosition
  }, [])

  const addStorageNodeAtCentre = useCallback(
    (dataSinkType: DataSinkType) => {
      const def = PIPELINE_NODE_DEFS.find(nodeDef => nodeDef.dataSinkType === dataSinkType)
      const canvasElement = canvasElementRef.current
      const screenToFlowPosition = screenToFlowPositionRef.current
      if (!def || !canvasElement || !screenToFlowPosition) return
      const { left, top, width, height } = canvasElement.getBoundingClientRect()
      const centre = screenToFlowPosition({ x: left + width / 2, y: top + height / 2 }, { snapToGrid: false })
      const { minWidth, minHeight } = NODE_DIMENSIONS.activityNode
      const { gridSize, snapToGrid: shouldSnapToGrid } = CANVAS_CONFIG
      const snap = (value: number) => (shouldSnapToGrid ? Math.round(value / gridSize) * gridSize : value)
      const position = { x: snap(centre.x - minWidth / 2), y: snap(centre.y - minHeight / 2) }
      const isTaken = () =>
        pipeline.nodes.some(node => node.position.x === position.x && node.position.y === position.y)
      while (isTaken()) {
        position.x += 2 * gridSize
        position.y += 2 * gridSize
      }
      addNode({ nodeType: def.type, position })
    },
    [addNode, pipeline.nodes],
  )

  const updateNode = useCallback(
    (nodeId: string, updates: Partial<PipelineNodeData>) => {
      dispatch({ type: 'UPDATE_NODE', payload: { id: nodeId, updates } })
    },
    [dispatch],
  )

  const deleteNodes = useCallback(
    (nodeIds: string[]) => {
      dispatch({ type: 'DELETE_NODES', payload: nodeIds })
    },
    [dispatch],
  )

  const selectNode = useCallback(
    (nodeId: string, isMultiSelect = false) => {
      // Reset validation panel when selecting a node (latest action wins)
      hideValidationPanel()

      updatePipeline(p => ({
        ...p,
        nodes: p.nodes.map(node => ({
          ...node,
          selected: isMultiSelect ? (node.id === nodeId ? !node.selected : node.selected) : node.id === nodeId,
        })),
        edges: isMultiSelect ? p.edges : p.edges.map(edge => ({ ...edge, selected: false })),
      }))
    },
    [updatePipeline, hideValidationPanel],
  )

  // ===== Edge Operations =====
  const addEdge = useCallback(
    (connection: Connection) => {
      if (!validateConnection(pipeline, connection)) return

      const newEdge: PipelineEdge = {
        id: crypto.randomUUID(),
        source: connection.source!,
        target: connection.target!,
        type: 'smoothstep',
        data: {
          label: '',
        },
      }

      dispatch({ type: 'ADD_EDGE', payload: newEdge })
    },
    [pipeline, dispatch],
  )

  const deleteEdges = useCallback(
    (edgeIds: string[]) => {
      dispatch({ type: 'DELETE_EDGES', payload: edgeIds })
    },
    [dispatch],
  )

  const selectEdge = useCallback(
    (edgeId: string, isMultiSelect = false) => {
      // Reset validation panel when selecting an edge (latest action wins)
      hideValidationPanel()

      updatePipeline(p => ({
        ...p,
        edges: p.edges.map(edge => ({
          ...edge,
          selected: isMultiSelect ? (edge.id === edgeId ? !edge.selected : edge.selected) : edge.id === edgeId,
        })),
        nodes: isMultiSelect ? p.nodes : p.nodes.map(node => ({ ...node, selected: false })),
      }))
    },
    [updatePipeline, hideValidationPanel],
  )

  // ===== Selection Operations =====
  const clearSelection = useCallback(() => {
    updatePipeline(p => ({
      ...p,
      nodes: p.nodes.map(node => ({ ...node, selected: false })),
      edges: p.edges.map(edge => ({ ...edge, selected: false })),
    }))
  }, [updatePipeline])

  const getSelectedNodesCallback = useCallback(() => getSelectedNodes(pipeline), [pipeline])

  const getSelectedEdgesCallback = useCallback(() => getSelectedEdges(pipeline), [pipeline])

  const deleteSelected = useCallback(() => {
    const selectedNodeIds = getSelectedNodes(pipeline).map(node => node.id)
    const selectedEdgeIds = getSelectedEdges(pipeline).map(edge => edge.id)

    if (selectedNodeIds.length > 0) {
      deleteNodes(selectedNodeIds)
    }
    if (selectedEdgeIds.length > 0) {
      deleteEdges(selectedEdgeIds)
    }
  }, [pipeline, deleteNodes, deleteEdges])

  const validateConnectionCallback = useCallback(
    (connection: Connection) => validateConnection(pipeline, connection),
    [pipeline],
  )

  // ===== Validation context =====
  const validationContextFor = useCallback(
    (sessionId: string): PipelineValidationContext => {
      const httpDatasources = datasources.filter(
        datasource =>
          datasource.connector?.connectorType === CONNECTOR_TYPES.HTTP && isConnectorReadable(datasource.connector),
      )
      return {
        dataSinks,
        ngsiLdEntityTypeUsages: ngsiLdEntityTypeUsagesOutsideSession(sessionManager.sessions, sessionId),
        apiCallIdsByDatasourceId: new Map(httpDatasources.map(datasource => [datasource.id, apiCallIdsOf(datasource)])),
        nodeName,
      }
    },
    [sessionManager.sessions, datasources, dataSinks, nodeName],
  )

  // ===== NGSI-LD entity types =====
  const pipelineWithOtherNgsiLdVersion = useCallback(
    (nodeId: string, entityType: string, version: NgsiLdDataStructureVersion) =>
      ngsiLdEntityTypeVersionConflictOutsideNode(sessionManager.sessions, nodeId, entityType, version),
    [sessionManager.sessions],
  )

  // ===== Validation Operations =====
  const runValidation = useCallback(() => {
    const result = validatePipelineWithNodeStatus(
      currentPipelineOf(pipeline),
      activeSessionId ? validationContextFor(activeSessionId) : {},
    )
    if (activeSessionId) setValidationResultFor(activeSessionId, result)
    // Show validation panel in inspector
    if (activeSessionId) showValidationPanelFor([activeSessionId])
    updatePipeline(withoutSelection)
    return result
  }, [
    pipeline,
    activeSessionId,
    validationContextFor,
    updatePipeline,
    currentPipelineOf,
    setValidationResultFor,
    showValidationPanelFor,
  ])

  const clearValidation = useCallback(() => {
    if (activeSessionId) setValidationResultFor(activeSessionId, null)
  }, [activeSessionId, setValidationResultFor])

  const getNodeValidationSeverity = useCallback(
    (nodeId: string): ValidationSeverity => {
      return getNodeValidationSeverityFn(nodeId, validationResult)
    },
    [validationResult],
  )

  // ===== Validate all saved pipelines once after load =====
  const hasValidatedOnLoadRef = useRef(false)
  useEffect(() => {
    const loadedPipelineIds = loadedPipelineIdsRef.current
    if (hasValidatedOnLoadRef.current || !loadedPipelineIds || isFetchingDatasources || isReadOnly) return
    const savedSessions = sessionManager.sessions.filter(session => session.pipeline.id)
    const sessionPipelineIds = new Set(savedSessions.map(session => session.pipeline.id))
    if (!loadedPipelineIds.every(pipelineId => sessionPipelineIds.has(pipelineId))) return
    hasValidatedOnLoadRef.current = true

    const results = savedSessions.map(
      session =>
        [
          session.id,
          validatePipelineWithNodeStatus(currentPipelineOf(session.pipeline), validationContextFor(session.id)),
        ] as const,
    )
    setValidationResults(previous => ({ ...previous, ...Object.fromEntries(results) }))
    showValidationPanelFor(savedSessions.map(session => session.id))
  }, [
    isFetchingDatasources,
    isReadOnly,
    sessionManager,
    sessionManager.sessions,
    currentPipelineOf,
    validationContextFor,
    showValidationPanelFor,
  ])

  // ===== Pipeline Operations: Rename =====
  const renamePipeline = useCallback(
    (newName: string) => {
      if (!activeSession) return
      sessionManager.updateSessionName(activeSession.id, newName.trim() || pipeline.name)
    },
    [activeSession, pipeline.name, sessionManager],
  )

  // ===== Pipeline Operations: Delete =====
  const [isDeleting, setIsDeleting] = useState(false)
  const { confirm: confirmDelete, dialog: deleteDialog } = useConfirmation()

  const deletePipeline = useCallback(async () => {
    if (!activeSession || isReadOnly) return

    const sessionId = activeSession.id
    const pipelineId = activeSession.pipeline.id

    // A never-saved pipeline exists only in the session, so discarding it needs no permission.
    if (!pipelineId) {
      sessionManager.closeSession(sessionId)
      return
    }

    if (!canDelete) return

    const isConfirmed = await confirmDelete()
    if (!isConfirmed) return

    setIsDeleting(true)
    try {
      await deletePipelineMutation.mutateAsync({ pipelineId })
      sessionManager.closeSession(sessionId)
    } catch (error) {
      if (isNotDraftError(error)) {
        toast.error(t('header.notDraftError'))
      } else if (isSagaInFlightError(error)) {
        toast.error(t('header.sagaInFlightError'))
      } else {
        console.error('Failed to delete pipeline:', error)
        toast.error(t('toolbar.deleteFailed'))
      }
    } finally {
      setIsDeleting(false)
    }
  }, [activeSession, isReadOnly, sessionManager, canDelete, confirmDelete, deletePipelineMutation, t])

  // ===== Loading State =====
  // The editor waits for the pipelines, the Data storages and the datasources before it opens, so a
  // sink node resolves to its storage and the palette offers only the available types.
  const isLoadingEditor = pipelinesQuery.isLoading || isLoadingStorages || !hasSettledDatasourcesOnOpen

  // ===== Cross-session state =====
  const hasAnyDirtySession = useMemo(() => sessionManager.sessions.some(s => s.isDirty), [sessionManager.sessions])

  const [isSavingAll, setIsSavingAll] = useState(false)

  const saveAllPipelines = useCallback(async (): Promise<boolean> => {
    if (isSavingAll || isReadOnly) return false

    const dirtySessions = sessionManager.sessions.filter(s => s.isDirty)
    if (dirtySessions.length === 0) return true

    // Check for duplicate pipeline names across ALL sessions (not just dirty —
    // a clean session could share a name with a new dirty one)
    const allNames = sessionManager.sessions.map(s => s.pipeline.name.trim().toLowerCase())
    const duplicateNames = new Set<string>()
    const seen = new Set<string>()
    for (const name of allNames) {
      if (seen.has(name)) duplicateNames.add(name)
      seen.add(name)
    }

    if (duplicateNames.size > 0) {
      const displayNames = sessionManager.sessions
        .filter(s => duplicateNames.has(s.pipeline.name.trim().toLowerCase()))
        .map(s => s.pipeline.name)
      toast.error(t('header.duplicateNames', { names: [...new Set(displayNames)].join(', ') }))
      return false
    }

    const failedNames: string[] = []
    for (const session of dirtySessions) {
      const result = validatePipelineWithNodeStatus(
        currentPipelineOf(session.pipeline),
        validationContextFor(session.id),
      )
      setValidationResultFor(session.id, result)
      if (!result.isValid) failedNames.push(session.name)
    }
    dirtySessions.forEach(session => sessionManager.updateSessionPipeline(session.id, withoutSelection))
    showValidationPanelFor(dirtySessions.map(session => session.id))

    if (failedNames.length > 0) {
      toast.error(t('header.validationFailed', { names: failedNames.join(', ') }))
      return false
    }

    // Claim the guard before the first await: without it a second trigger (double-click, shortcut)
    // would slip past the isSavingAll check above and start a concurrent save.
    setIsSavingAll(true)
    const saveFailedNames: string[] = []
    const scopeViolationNames: string[] = []
    const notDraftNames: string[] = []
    const sagaInFlightNames: string[] = []
    const mappingInUseNames: string[] = []
    const mappingCleanupFailedNames: string[] = []

    const classifySaveError = (name: string, error: unknown) => {
      // After a failed save the Data storages may have changed server-side; refresh them so the user
      // sees the current state. The session keeps its node settings.
      queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, datasetId] })
      if (isNotDraftError(error)) {
        notDraftNames.push(name)
      } else if (isSagaInFlightError(error)) {
        sagaInFlightNames.push(name)
      } else if (isDatapoolScopeViolationError(error)) {
        scopeViolationNames.push(name)
      } else {
        saveFailedNames.push(name)
      }
    }

    try {
      // Phase 1 creates/versions the mapping artifacts of every dirty session. No Data storage is
      // created or changed here; a sink node writes into a storage that already exists. The returned
      // versioned URN (→ CORE model `mappingRef`) and logical URN (→ future PUT-versioning) are
      // stashed back onto the node. Validation happens inside buildMappingArtifacts, which throws on a
      // schema-invalid mapping document.
      const preparedSessions: PreparedSession[] = []
      for (const session of dirtySessions) {
        // Declared outside the try below so the catch can still see whatever refs were stashed
        // onto it before the failing step.
        let currentPipeline = withoutSelection(currentPipelineOf(session.pipeline))
        try {
          const mappingArtifacts = buildMappingArtifacts(currentPipeline)
          const mappingSnapshot = mappingSnapshotsRef.current[session.id] ?? {}
          for (const { nodeId, logicalUrn, body } of mappingArtifacts) {
            if (logicalUrn && !hasMappingChanged(nodeId, body, mappingSnapshot)) continue

            const response = logicalUrn
              ? await updateMappingMutation.mutateAsync({ logicalUrn, ...body })
              : await createMappingMutation.mutateAsync(body)
            currentPipeline = updateNodeData(currentPipeline, nodeId, {
              mappingRef: response.data.versionedUrn,
              mappingLogicalUrn: response.data.logicalUrn,
            })
          }

          preparedSessions.push({ session, pipeline: currentPipeline })
        } catch (error) {
          // A later step may fail after an earlier step already created a mapping and stashed its refs
          // onto currentPipeline. Persist that partial progress — still dirty — so a retry sees the
          // stashed logicalUrn and PUT-updates the existing mapping instead of re-POSTing a duplicate.
          sessionManager.updateSessionPipeline(session.id, currentPipeline)
          classifySaveError(session.name, error)
        }
      }

      // Phase 2 saves the pipelines. The payload references the Dataset's existing Data storages by
      // the sink nodes' types; no confirmDataLoss is sent, as the pipeline save neither creates nor
      // changes a storage.
      for (const { session, pipeline: prepared } of preparedSessions) {
        let currentPipeline = prepared
        try {
          // The CORE `model` is validated against the generated schema inside buildPipelinePayload.
          const pipelinePayload = buildPipelinePayload(currentPipeline, dataSinks)
          const pipelineId = currentPipeline.id

          if (pipelineId) {
            await updatePipelineMutation.mutateAsync({ pipelineId, data: pipelinePayload })
          } else {
            const response = await createPipelineMutation.mutateAsync(pipelinePayload)
            currentPipeline = { ...currentPipeline, id: response.data.id }
          }

          // Delete removed mappings. Has to be executed after the pipeline save, otherwise the backend
          // refuses with 409.
          const mappingSnapshot = mappingSnapshotsRef.current[session.id] ?? {}
          for (const logicalUrn of getRemovedMappingUrns(currentPipeline, mappingSnapshot)) {
            try {
              await deleteMappingMutation.mutateAsync(logicalUrn)
            } catch (error) {
              // The save itself already succeeded, so a failed cleanup is reported on its own below.
              console.error('Failed to delete removed mapping of pipeline:', session.name, logicalUrn, error)
              const names = isResourceInUseError(error) ? mappingInUseNames : mappingCleanupFailedNames
              if (!names.includes(session.name)) names.push(session.name)
            }
          }

          sessionManager.updateSessionPipeline(session.id, { ...currentPipeline, isDirty: false })
          sessionManager.markSessionClean(session.id)
          mappingSnapshotsRef.current[session.id] = createMappingSnapshot(currentPipeline)
          toast.success(t('header.saveSuccess', { name: currentPipeline.name }))
        } catch (error) {
          sessionManager.updateSessionPipeline(session.id, currentPipeline)
          classifySaveError(session.name, error)
        }
      }

      if (notDraftNames.length > 0) {
        toast.error(t('header.notDraftError'))
      }
      if (sagaInFlightNames.length > 0) {
        toast.error(t('header.sagaInFlightError'))
      }
      if (scopeViolationNames.length > 0) {
        toast.error(t('header.datasourceScopeViolation', { name: scopeViolationNames.join(', ') }))
      }
      if (saveFailedNames.length > 0) {
        toast.error(t('header.saveFailed', { names: saveFailedNames.join(', ') }))
      }
      // The pipeline itself was saved in both cases, so neither fails the save.
      if (mappingInUseNames.length > 0) {
        toast.error(t('header.mappingStillInUse', { name: mappingInUseNames.join(', ') }))
      }
      if (mappingCleanupFailedNames.length > 0) {
        toast.error(t('header.mappingCleanupFailed', { name: mappingCleanupFailedNames.join(', ') }))
      }

      return !(
        notDraftNames.length > 0 ||
        sagaInFlightNames.length > 0 ||
        scopeViolationNames.length > 0 ||
        saveFailedNames.length > 0
      )
    } finally {
      setIsSavingAll(false)
    }
  }, [
    isSavingAll,
    sessionManager,
    createPipelineMutation,
    updatePipelineMutation,
    createMappingMutation,
    updateMappingMutation,
    deleteMappingMutation,
    datasetId,
    dataSinks,
    queryClient,
    validationContextFor,
    currentPipelineOf,
    setValidationResultFor,
    showValidationPanelFor,
    t,
    isReadOnly,
  ])

  useRegisterUnsavedChanges(hasAnyDirtySession && !isReadOnly, saveAllPipelines)

  // ===== Context Value =====
  const contextValue: ActivePipelineContextValue = useMemo(
    () => ({
      // State
      pipeline: activeSession ? pipeline : null,
      stats,
      isDirty: activeSession?.isDirty || false,

      // Selected elements
      selectedNode,
      selectedEdge,

      // Dispatch
      dispatch,

      // Node operations
      addNode,
      updateNode,
      deleteNodes,
      selectNode,
      addStorageNodeAtCentre,

      // Canvas
      canvasElementRef,
      registerScreenToFlowPosition,

      // Edge operations
      addEdge,
      deleteEdges,
      selectEdge,

      // Selection operations
      clearSelection,
      getSelectedNodes: getSelectedNodesCallback,
      getSelectedEdges: getSelectedEdgesCallback,
      deleteSelected,

      // Validation
      validateConnection: validateConnectionCallback,
      validationResult,
      runValidation,
      clearValidation,
      pipelineWithOtherNgsiLdVersion,
      shouldShowValidationPanel,
      hideValidationPanel,
      sessionIdsWithErrors,

      // Pipeline operations
      renamePipeline,
      deletePipeline,
      isDeleting,
      isLoadingEditor,

      // Cross-session operations
      saveAllPipelines,
      isSavingAll,
      hasAnyDirtySession,

      // Session info
      activeSessionId: activeSession?.id || null,
    }),
    [
      activeSession,
      pipeline,
      stats,
      selectedNode,
      selectedEdge,
      dispatch,
      addNode,
      updateNode,
      deleteNodes,
      selectNode,
      addStorageNodeAtCentre,
      registerScreenToFlowPosition,
      addEdge,
      deleteEdges,
      selectEdge,
      clearSelection,
      getSelectedNodesCallback,
      getSelectedEdgesCallback,
      deleteSelected,
      validateConnectionCallback,
      validationResult,
      runValidation,
      clearValidation,
      pipelineWithOtherNgsiLdVersion,
      shouldShowValidationPanel,
      hideValidationPanel,
      sessionIdsWithErrors,
      renamePipeline,
      deletePipeline,
      isDeleting,
      isLoadingEditor,
      saveAllPipelines,
      isSavingAll,
      hasAnyDirtySession,
    ],
  )

  return (
    <ActivePipelineProvider value={contextValue}>
      <NodeValidationContext.Provider value={getNodeValidationSeverity}>{children}</NodeValidationContext.Provider>
      <WarningModal
        open={deleteDialog.open}
        onOpenChange={isOpen => {
          if (!isOpen) deleteDialog.onCancel()
        }}
        title={t('toolbar.deleteConfirmTitle')}
        description={t('toolbar.deleteConfirmDescription')}
        confirmButtonTitle={t('toolbar.deletePipeline')}
        onConfirm={deleteDialog.onConfirm}
        onDiscard={deleteDialog.onCancel}
      />
    </ActivePipelineProvider>
  )
}
