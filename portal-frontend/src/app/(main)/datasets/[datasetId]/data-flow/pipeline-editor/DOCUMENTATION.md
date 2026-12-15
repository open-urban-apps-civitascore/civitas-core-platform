# Pipeline Editor

A visual pipeline editor for defining data processing pipelines in CIVITAS/CORE, using a UML activity diagram style.

## Table of Contents

- [Overview](#overview)
- [Architecture](#architecture)
- [Core Concepts](#core-concepts)
- [State Management](#state-management)
- [Key Components](#key-components)
- [Data Flow](#data-flow)
- [Extending the Editor](#extending-the-editor)
- [Validation](#validation)
- [Backend Integration](#backend-integration)

---

## Overview

The Pipeline Editor provides a visual interface for creating and configuring data processing pipelines. Users can drag nodes from a palette onto a canvas, connect them to define data flow, and configure each node through an inspector panel.

### Features

- **Multi-tab support** – Edit multiple pipelines simultaneously
- **Drag & drop palette** – Categorized node types for easy access
- **React Flow canvas** – Interactive diagram editing with zoom, pan, and selection
- **Inspector panel** – Context-sensitive configuration for selected nodes
- **Validation** – Pipeline validation before saving
- **Entity binding** – Nodes can reference datasources, APIs, and FROST servers

### Technology Stack

- React 18 with TypeScript
- React Flow for canvas rendering
- Node-based visual mapping editor (Schema-as-MegaNode) for field mappings
- Zustand-like state management via React Context + useReducer

---

## Architecture

### Folder Structure

```
pipeline-editor/
├── page.tsx                        # Entry point
├── _components/
│   ├── layout/
│   │   ├── PipelineEditorLayout.tsx    # Main 3-panel layout
│   │   └── PipelineEditorWrapper.tsx   # Read-only state
│   ├── canvas/
│   │   ├── PipelineCanvas.tsx          # React Flow canvas
│   │   └── ScreenToFlowPositionBridge.tsx  # Screen-to-canvas conversion for the provider
│   ├── nodes/
│   │   ├── base/
│   │   │   └── BasePipelineNode.tsx    # Base node component
│   │   ├── control/
│   │   │   ├── StartNode.tsx
│   │   │   └── EndNode.tsx
│   │   ├── source/
│   │   │   └── DataSourceNode.tsx
│   │   ├── trigger/
│   │   │   ├── ApiRequestNode.tsx
│   │   │   ├── ApiResponseNode.tsx
│   │   │   └── CronNode.tsx
│   │   ├── storage/
│   │   │   └── FrostNode.tsx
│   │   ├── transform/
│   │   │   └── MappingNode.tsx
│   │   └── nodeTypes.ts                # Node type registry
│   ├── edges/
│   │   ├── FlowEdge.tsx                # Custom edge component
│   │   └── edgeTypes.ts                # Edge type registry
│   ├── palette/
│   │   ├── PipelinePalette.tsx         # Left sidebar
│   │   ├── PaletteCategory.tsx
│   │   └── PaletteItem.tsx
│   ├── inspector/
│   │   ├── PipelineInspector.tsx       # Right sidebar
│   │   ├── components/
│   │   │   ├── InspectorHeader.tsx
│   │   │   ├── DataSourceSelectModal.tsx
│   │   │   └── EntityMetadata.tsx
│   │   ├── panels/
│   │   │   ├── ControlPanel.tsx
│   │   │   ├── DataSourcePanel.tsx
│   │   │   ├── ApiPanel.tsx
│   │   │   ├── FrostPanel.tsx
│   │   │   ├── CronPanel.tsx
│   │   │   └── MappingPanel.tsx
│   │   └── validation/
│   │       ├── ValidationPanel.tsx
│   │       └── ValidationIssueItem.tsx
│   ├── tabs/
│   │   ├── PipelineTabBar.tsx
│   │   └── PipelineToolbar.tsx
│   └── providers/
│       └── PipelineEditorProvider.tsx  # Main context provider
├── _hooks/
│   ├── use-pipeline-session.ts         # Multi-session management
│   ├── use-active-pipeline.ts          # Active pipeline context hook
│   └── use-node-validation-severity.ts # Validation severity of a node
├── _services/
│   ├── pipelineService.ts              # Pipeline state operations
│   ├── sessionService.ts               # Session management
│   ├── validationService.ts            # Pipeline validation
│   ├── entityService.ts                # Entity data fetching
│   └── payloadBuilderService.ts        # Backend payload assembly
├── _types/
│   ├── pipeline.ts                     # Core types
│   ├── nodes.ts                        # Node data types
│   ├── session.ts                      # Session types
│   └── context.ts                      # Context value types
└── _constants/
    ├── nodeCategories.ts               # Category definitions
    ├── paletteItems.ts                 # Palette configuration
    ├── pipelineStyles.ts               # Visual constants
```

### Layout

```
┌─────────────────────────────────────────────────────────────────┐
│                          Tab Bar                                 │
├──────────┬────────────────────────────────────────┬─────────────┤
│          │               Toolbar                   │             │
│          ├────────────────────────────────────────┤             │
│          │                                        │             │
│ Palette  │                                        │  Inspector  │
│  (Left)  │              Canvas                    │   (Right)   │
│          │          (React Flow)                  │             │
│          │                                        │             │
│          │                                        │             │
└──────────┴────────────────────────────────────────┴─────────────┘
```

---

## Core Concepts

### Pipeline

A pipeline represents a complete data processing workflow. It contains:

```typescript
interface Pipeline {
  id: string
  name: string
  description: string
  nodes: PipelineNode[]
  edges: PipelineEdge[]
  createdAt: string
  updatedAt: string
}
```

### Nodes

Nodes are the building blocks of a pipeline. Each node has a type, position, and configuration data.

```typescript
interface PipelineNode {
  id: string
  type: PipelineNodeType
  position: { x: number; y: number }
  data: PipelineNodeData
  selected?: boolean
}
```

#### Node Types

| Category       | Node Type     | Description                    | Configurable         |
| -------------- | ------------- | ------------------------------ | -------------------- |
| Control        | `start`       | Pipeline entry point (●)       | No                   |
| Control        | `end`         | Pipeline exit point (○)        | No                   |
| Sources        | `dataSource`  | Input data source              | Yes (entity)         |
| Trigger        | `apiRequest`  | REST API trigger               | Yes (entity)         |
| Trigger        | `apiResponse` | REST API response              | Yes (entity)         |
| Trigger        | `cron`        | Scheduled trigger              | Yes (expression)     |
| Storage        | `frost`       | FROST/SensorThings persistence | Yes (entity)         |
| Transformation | `mapping`     | Mapping                        | Yes (Mapping Editor) |

### Edges

Edges connect nodes and define data flow direction. Flow direction is left-to-right.

```typescript
interface PipelineEdge {
  id: string
  source: string // Source node ID
  target: string // Target node ID
  sourceHandle?: string
  targetHandle?: string
}
```

### Sessions

A session represents an open pipeline in a tab. Multiple sessions can be active simultaneously.

```typescript
interface PipelineSession {
  id: string
  name: string
  pipeline: Pipeline
  isDirty: boolean // Has unsaved changes
  createdAt: Date
  updatedAt: Date
}
```

---

## State Management

### Context Provider

The `PipelineEditorProvider` wraps the editor and provides state to all child components.

```typescript
// Access state and actions in any component
const {
  pipeline, // Current pipeline
  isDirty, // Has unsaved changes
  selectedNode, // Currently selected node

  // Node operations
  addNode,
  updateNode,
  deleteNodes,

  // Edge operations
  addEdge,
  deleteEdges,

  // Validation
  runValidation,
  validationResult,

  // Save
  savePipeline, // POST to backend API
  isSaving, // True during save request
} = useActivePipeline()
```

### Key Hooks

#### `useActivePipeline()`

Primary hook for accessing the current pipeline and operations. Use this in canvas components, nodes, and the inspector.

#### `usePipelineSession()`

Hook for session management (tabs). Use this for creating, closing, and switching between pipelines.

```typescript
const { sessions, activeSessionId, createSession, closeSession, switchToSession, updateSessionName } =
  usePipelineSession()
```

### Services

| Service                 | Purpose                                      |
| ----------------------- | -------------------------------------------- |
| `pipelineService`       | Pipeline reducer, node/edge operations       |
| `sessionService`        | Session reducer, multi-tab management        |
| `validationService`     | Pipeline validation rules                    |
| `entityService`         | Entity data fetching (datasources, APIs)     |
| `payloadBuilderService` | Assembles full backend payload from pipeline |

---

## Key Components

### BasePipelineNode

All activity-style nodes extend from `BasePipelineNode`. It provides:

- Connection handles (input on left, output on right)
- Configured/unconfigured visual states
- Selection highlighting
- Validation border: red for errors, orange for warnings

```typescript
<BasePipelineNode
  category="sources"
  label="DataSource"
  sublabel="sensor-data"
  icon={Database}
  isConfigured={true}
  isSelected={false}
  validationSeverity="none"
/>
```

`ActivityNode` reads the severity with `useNodeValidationSeverity(id)`. This hook reads a small separate context, so changes elsewhere in the editor context do not re-render the node.

### Inspector Panels

The `InspectorHeader` shows the node name, the type and, for a sink node, the description of its Data storage. For a sink node of an active storage it has a menu with "Edit Data storage" when the user may edit storages (`canEditDataStorages`) and the pipeline is not read-only. The `PipelineInspector` renders the storage modal and gives the focus back to the menu when it closes.

Each node type has a corresponding inspector panel:

| Node Type   | Panel Component   | Features                                 |
| ----------- | ----------------- | ---------------------------------------- |
| Start/End   | `ControlPanel`    | Static description                       |
| DataSource  | `DataSourcePanel` | Selection dialog + metadata              |
| ApiRequest  | `ApiPanel`        | Entity dropdown + metadata               |
| ApiResponse | `ApiPanel`        | Entity dropdown + metadata               |
| Cron        | `CronPanel`       | Expression input                         |
| Frost       | `FrostPanel`      | Entity dropdown + metadata               |
| Mapping     | `MappingPanel`    | Source/target selectors + mapping editor |

### DataSourceSelectModal

Selection dialog for the Data source of a Data source node: search, sortable table, single selection.
Unchecking the selected Data source and confirming clears the selection.

```typescript
<DataSourceSelectModal
  isOpen={isOpen}
  onOpenChange={setIsOpen}
  datasources={entities}
  isLoading={isLoading}
  selectedId={nodeData.entityId}
  onSelect={datasource => onUpdate({ entityId: datasource?.id })}
/>
```

---

## Data Flow

### Drag & Drop from Palette

The palette offers one entry per Data storage type of the Dataset: a sink entry (Sensor, Geospatial, NGSI) appears only while an active Data storage of that type exists (`useDatasetStorages().activeDataSinkOfType`). The entry's label is the storage name, its description the type name.

1. User drags a `PaletteItem`
2. `onDragStart` sets `dataTransfer` with node type
3. User drops on `PipelineCanvas`
4. `onDrop` handler extracts node type and position
5. `addNode()` creates node with default data
6. React Flow renders the new node

### Creating a Data storage

The category "Sinks" (`categories.storage`) is always shown, also without a storage. With `canEditDataStorages` and outside read-only mode, it starts with `CreateDataStorageMenu` (`variant="palette"`). The menu offers the types the Dataset has no storage of yet and opens `DataStorageModal`. The menu shows only while the storage list has data and a pipeline is open.

After the storage is created, the palette calls `addStorageNodeAtCentre(dataSinkType)`. The provider places an unconfigured node of that type in the centre of the visible canvas:

1. It takes the centre of `canvasElementRef` (`getBoundingClientRect`).
2. It converts it with the canvas's `screenToFlowPosition` (without snapping) and subtracts half the activity node size.
3. It puts the top-left corner on the grid. While another node sits there, it moves two grid steps down and right.
4. It calls `addNode()` with the node type whose registry entry has this `dataSinkType`.

`CanvasScaffold` brings its own `ReactFlowProvider`, so only components inside the canvas reach the canvas's store with its pan and zoom. `ScreenToFlowPositionBridge` renders inside `CanvasScaffold` and registers `screenToFlowPosition` with the provider (`registerScreenToFlowPosition`). Without a canvas, no node is added.

Until the storage list has reloaded, the node shows the type name; then it shows the storage name (`useNodeName`).

### Node Configuration

1. User selects a node on canvas
2. `PipelineInspector` detects selection via `selectedNode`
3. Inspector renders appropriate panel based on node type
4. User changes configuration (e.g., selects entity)
5. Panel calls `updateNode(nodeId, { ...newData })`
6. Node re-renders with updated data

### Validation Flow

1. The editor validates every saved pipeline once after load (not in read-only mode). It waits until the Data sources are loaded.
2. The user clicks "Validate" in the toolbar to validate the active pipeline again (`runValidation()`).
3. Validation and save use the current connector type from the Data source list, on a copy of the pipeline.
4. Each pipeline keeps its own result. `validationResult` in the context is the result of the active pipeline.
5. The inspector shows `ValidationPanel` after "Validate" for the active pipeline, after load for every saved pipeline and after save for every changed pipeline, with or without errors.
6. Nodes show a red border for errors and an orange border for warnings. Tabs of pipelines with errors show a red dot.
7. When the active pipeline becomes dirty, or a node or edge is added or removed, its result is cleared. A tab switch keeps the result.
8. Each pipeline keeps its own panel state. Selecting a node or an edge, or a change, closes the panel only in this pipeline.

---

## Extending the Editor

### Adding a New Node Type

1. **Define the node type** in `_types/pipeline.ts`:

```typescript
export type PipelineNodeType =
  | 'start'
  | 'end'
  | 'dataSource'
  // ... existing types
  | 'newNodeType' // Add here
```

2. **Create node data interface** in `_types/nodes.ts`:

```typescript
export interface NewNodeData extends BasePipelineNodeData {
  nodeType: 'newNodeType'
  // Add node-specific fields
  customField?: string
}

// Add to union type
export type PipelineNodeData =
  | ControlNodeData
  | DataSourceNodeData
  // ...
  | NewNodeData

// Add type guard
export function isNewNodeData(data: PipelineNodeData): data is NewNodeData {
  return data.nodeType === 'newNodeType'
}

// Add to createDefaultNodeData factory
case 'newNodeType':
  return {
    nodeType: 'newNodeType',
    label: 'New Node',
    configured: false,
    customField: undefined,
  }
```

3. **Create the node component** in `_components/nodes/[category]/NewNode.tsx`:

```typescript
import { memo } from 'react'
import { NodeProps } from 'reactflow'
import { BasePipelineNode } from '../base/BasePipelineNode'
import { useNodeValidationSeverity } from '../../../_hooks/use-node-validation-severity'
import { SomeIcon } from 'lucide-react'

export const NewNode = memo(function NewNode({ id, data, selected }: NodeProps) {
  const validationSeverity = useNodeValidationSeverity(id)

  return (
    <BasePipelineNode
      nodeId={id}
      category="yourCategory"
      label={data.label}
      sublabel={data.customField || 'Not configured'}
      icon={<SomeIcon size={18} />}
      configured={data.configured}
      selected={selected}
      validationSeverity={validationSeverity}
    />
  )
})
```

4. **Register the node type** in `_components/nodes/nodeTypes.ts`:

```typescript
import { NewNode } from './[category]/NewNode'

export const pipelineNodeTypes = {
  // ... existing types
  newNodeType: NewNode,
}
```

5. **Add to palette** in `_constants/paletteItems.ts`:

```typescript
{
  id: 'yourCategory',
  title: 'Your Category',
  items: [
    {
      type: 'newNodeType',
      label: 'New Node',
      icon: 'IconName',
      description: 'Description for tooltip',
    },
  ],
}
```

6. **Create inspector panel** in `_components/inspector/panels/NewNodePanel.tsx`:

```typescript
interface NewNodePanelProps {
  nodeId: string
  data: NewNodeData
  onUpdate: (data: Partial<NewNodeData>) => void
}

export function NewNodePanel({ nodeId, data, onUpdate }: NewNodePanelProps) {
  return (
    <div className="space-y-4">
      {/* Your panel UI */}
    </div>
  )
}
```

7. **Add panel routing** in `PipelineInspector.tsx`:

```typescript
import { isNewNodeData } from '../../_types'
import { NewNodePanel } from './panels/NewNodePanel'

// In the render logic:
if (isNewNodeData(selectedNode.data)) {
  return <NewNodePanel nodeId={selectedNode.id} data={selectedNode.data} onUpdate={handleUpdate} />
}
```

### Adding Validation Rules

Add rules to `_services/validationService.ts`:

```typescript
// In validatePipeline function:
const newNodes = nodes.filter(n => n.type === 'newNodeType')

// Example: Require at least one newNode
if (newNodes.length === 0) {
  errors.push({
    message: 'Pipeline must have at least one New Node',
    severity: 'error',
  })
}

// Example: newNode must be configured
for (const node of newNodes) {
  if (!node.data.configured) {
    errors.push({
      message: `New Node "${node.data.label}" is not configured`,
      severity: 'error',
      nodeId: node.id,
    })
  }
}
```

---

## Validation

### Rules

| Rule                         | Severity | Description                                  |
| ---------------------------- | -------- | -------------------------------------------- |
| Missing Start node           | Error    | Pipeline must have at least one Start        |
| Missing End node             | Error    | Pipeline must have at least one End          |
| API Request without Response | Error    | ApiRequest requires matching ApiResponse     |
| Unconfigured entity node     | Error    | Entity-referencing nodes need selection      |
| Disconnected nodes           | Error    | All nodes must be connected to the flow      |
| Source requires CRON         | Error    | An HTTP source needs a CRON node wired to it |
| API call missing             | Error    | An HTTP source needs an API call             |
| API call not found           | Error    | The API call must exist in the Data source   |
| Sink node references         | Error    | The sink's Data storage (and PostGIS table or NGSI-LD entity type) must be available (`validateSinkNodeReferences`) |

### Validation & Save Behavior

- Save All validates every changed pipeline. Unchanged pipelines are not validated.
- An error in a changed pipeline blocks the save. Nothing is saved.
- Results of the save validation appear as node borders, as a red dot on the tab and in the inspector.

---

## Backend Integration

### API Endpoint

Pipelines belong to a dataset: `POST /datasets/{datasetId}/pipelines` creates one, `PUT /datasets/{datasetId}/pipelines/{pipelineId}` replaces one. Both requests are routed through the Next.js API proxy with the `x-api-request: true` header (same pattern as other backend APIs like users).

```typescript
// src/app/services/api/pipelines/clientRequests.ts
export const useCreatePipeline = (datasetId: string) => {
  const queryClient = useQueryClient()

  return useMutation<ApiServiceResponse<PipelineOutputDTO>, unknown, PipelinePayload>({
    mutationFn: (data: PipelinePayload) =>
      apiRequest<PipelineOutputDTO>({
        method: 'POST',
        endpoint: `/datasets/${datasetId}/pipelines`,
        headers: { [API_REQUEST_HEADER]: 'true' },
        data,
        errorMessage: 'An error occurred while creating the pipeline.',
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: [PIPELINES_QUERY_KEY, datasetId] })
    },
    onError: error => {
      console.error('Failed to create pipeline:', error)
    },
  })
}
```

### Save Payload

When saving a pipeline, the `payloadBuilderService` assembles the following payload:

```typescript
interface PipelinePayload {
  name: string // Pipeline name from session
  description: string // "-" when empty
  styles: PipelineStylesPayload // Viewport + node positions (for reload)
  dataSourceIds: string[] // Entity IDs from DataSource nodes
  dataSinkIds: string[] // Entity IDs from FROST and GeoPersistence nodes
  model: CorePipelineModel // CORE Pipeline document
}

interface PipelineStylesPayload {
  viewport?: Viewport // React Flow viewport (zoom, pan)
  nodePositions: Record<string, { x: number; y: number }> // Node ID → position
}
```

### Payload Assembly (`payloadBuilderService`)

The `buildPipelinePayload()` function extracts data from the pipeline graph:

1. **Styles** – Captures viewport and all node positions for frontend reload
2. **Model** – The CORE Pipeline document from `buildPipelineModel()`, validated against `PipelineDraftSchema`. An invalid document throws `PipelineModelValidationError` and blocks the save.
3. **DataSourceIds / DataSinkIds** – The DataSource entity ids, and the ids of the Dataset's Data storages that the sink nodes reference (one per type, deduplicated). The storages are resolved from the Dataset's `dataSinks` list by the sink node's type, not from node data.

Both `buildPipelineModel()` and `buildPipelinePayload()` take the Dataset's `dataSinks` list as a parameter so they can resolve each sink's storage.

### Model Generation (`buildPipelineModel`)

`buildPipelineModel()` maps every editor node to a CORE node with `id`, `kind` and `x-ui-position`, and every edge to a CORE edge. The backend stores the document as it is; Model Forge validates it against `pipeline.schema.json`. A sink node references the Dataset's Data storage of its type (`sinkRef` = `latestUrnOf(storage.configurationUrn)`) and, for PostGIS, the chosen table.

| Node Type        | `kind`    | Reference                                            |
| ---------------- | --------- | ---------------------------------------------------- |
| `dataSource`     | `source`  | `sourceRef`, and `apiCallId` for an HTTP connector   |
| `mapping`        | `mapping` | `mappingRef`                                         |
| `geoPersistence` | `sink`    | `sinkRef`, `tableId`                                 |
| `frost`          | `sink`    | `sinkRef`, `port`, `element`                         |
| `ngsiLd`         | `sink`    | `sinkRef`, `entityTypeId`                            |
| `cron`           | `cron`    | `cronExpression`                                     |
| `start`, `end`   | same name | none                                                 |

A reference is left out while its node is not configured, so a draft pipeline is still a valid document.

### Save Flow

`saveAllPipelines()` in `PipelineEditorProvider` saves every dirty session, one after the other, in two phases. It no longer creates, updates or deletes Data storages: a sink node writes into a storage of the Dataset that already exists, and several pipelines can write into the same storage. There is no removal planning, no data-loss dialog and no `confirmDataLoss`.

Phase 1, per session:

1. **Save the mappings** – create or version the mapping artifacts. An unchanged mapping is skipped, so a save sends a request only for the mappings that changed. The returned versioned and logical URNs are stashed on the node (`mappingRef`, `mappingLogicalUrn`).

Phase 2, per session:

2. **Save the pipeline** – `POST` for a new pipeline, `PUT` for an existing one. `buildPipelinePayload()` references the Dataset's existing Data storages by the sink nodes' types (`dataSinkIds`); `PipelineService` only wires those ids and validates no sink references, so no sink/table/entity-type error comes back here. Missing storages, tables or entity types are shown in the editor by the client rule `validateSinkNodeReferences` instead.
3. **Delete the removed mappings** – `getRemovedMappingUrns()` collects the logical URNs of mapping nodes that were removed since the last save. A node that was never saved has no URN and is skipped. The delete stays behind the pipeline save; before it, the backend refuses with `409 RESOURCE_IN_USE` because the stored pipeline still points at the mapping through `mappingRef`. A failed delete gives an error toast (`mappingStillInUse` or `mappingCleanupFailed`) but keeps the save successful.
4. **Clean the session** – mark it clean, write the new mapping snapshot, show the success toast.

If a step throws, the partial progress is written back to the session — still dirty — so a retry versions the mappings that were already created instead of creating duplicates. After every failed save the Dataset's `DATASINKS_QUERY_KEY` is invalidated, so the user sees the current storage state; the session keeps its node settings. `classifySaveError()` reports `notDraftError`, `sagaInFlightError`, `datasourceScopeViolation` or the generic `saveFailed`.

### Pipeline Delete

`deletePipeline()` asks a plain confirmation (`WarningModal` with `toolbar.deleteConfirm*`), then sends the `DELETE` (`deletePipelineMutation.mutateAsync({ pipelineId })`). Removing a node or deleting a pipeline leaves the Data storage; a storage is deleted on its own page, not here. The Dataset overview (`PipelineCard`) works the same way with `useConfirmation()` and the `pipelines.deleteConfirm.*` texts.

**NGSI-LD entity types:** the Dataset owns one NGSI-LD Data storage, and several pipelines can write into it. The entity types belong to the storage's `configuration`: each has a name and a Data structure version (`element`). They are add-only: a saved entity type cannot change or go. The storage modal (`DataStorageModal`) adds them. The entity type is read-only and derived from the root class of the chosen Data structure version (`rootClassKeyOf`, the class the Data structure editor marks as root; #2692); without a valid root class the block reports an error and cannot be saved.

An NGSI-LD node picks one entity type of the storage by id (`entityTypeId`, `''` while none is picked). The `NgsiLdPanel` offers the active entity types, shows the Data structure of the picked one read-only, and ends the list with "+ Create another entity type": it opens the storage modal with an empty block and leaves the node value as it is. The node's sublabel is the entity type name (`NgsiLdSublabel`). Name rules and core context terms live in `utils/ngsiLdEntityTypes.ts`; the backend enforces one Data structure version per entity type.

The allowlist of notification targets is not a setting of the NGSI-LD storage: it is a setting of the named NGSI-LD API, on the API page (R-49).

**Geospatial tables:** a Geospatial node picks one table of the Dataset's Geospatial Data storage by id (`tableId`). The `GeoPersistencePanel` offers the active tables, shows the Data structure of the picked one read-only, and ends the list with "+ Create another table": it opens the storage modal with an empty table block and leaves the node value as it is. After the save the storage list reloads and the new table is offered; it is not picked by itself. The node's sublabel is the table name (`GeoPersistenceSublabel`).

### Read-only Mode

`PipelineEditorWrapper` sets the editor to read-only (`ReadOnlyProvider`) in two cases:

- The user has neither edit nor create permission for pipelines.
- The first load of the pipelines, the Data storages or the dataset fails (`useEditorLoadError`). Without this data, a sink node cannot resolve its storage. The editor then shows one error toast (`header.loadFailed`).

In read-only mode:

- Nodes cannot be added, moved, connected or deleted. Changes in the inspector are ignored.
- "Save all", the "New pipeline" tab button and the pipeline menu (rename, delete) are hidden. `deletePipeline` also returns early.
- "Validate" stays available.
- "Exit" stays available. It goes back to the Dataset detail page without the save/discard dialog.
- The inspector panels disable their edit fields (`isLocked`). "Show Data structure" and "Open Mapping Editor" stay available. The Mapping Editor opens without "Apply".

A failed refetch after a successful first load does not change the mode. The editor keeps the data of the first load.

### Save Button States

- `isSavingAll` is exposed via `useActivePipeline()` context
- The Save button is disabled while no session is dirty and while a save runs. It is hidden in read-only mode
- It shows a loading spinner and "Saving..." text while the save runs

---

## External References

- [React Flow Documentation](https://reactflow.dev/)
