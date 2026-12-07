import z from 'zod'

import { DatastructureEdge, DatastructureNode } from '@/components/datastructure-editor/types/diagram'
import type { MessageKey } from '@/i18n/messageKeys'
import { enumFromConst } from '@/utils/common'

import { AssignmentSchema } from './assignments'
import {
  ItemSchema,
  MAX_DESCRIPTION_LENGTH,
  MAX_NAME_LENGTH,
  MIN_DESCRIPTION_LENGTH,
  MIN_NAME_LENGTH,
  STATUS_TYPES,
  WithId,
} from './common'

export const DATASTRUCTURE_STATUS_TYPES = {
  DRAFT: 'DRAFT',
  AVAILABLE: 'AVAILABLE',
} as const satisfies Partial<typeof STATUS_TYPES>

export const DatastructureStatusEnum = enumFromConst(DATASTRUCTURE_STATUS_TYPES)

export type DatastructureStatusType = (typeof DATASTRUCTURE_STATUS_TYPES)[keyof typeof DATASTRUCTURE_STATUS_TYPES]

export type DatastructureTab = 'basicInfo' | 'structureDefinition' | 'accessManagement'

export const DATASTRUCTURE_VERSION_SOURCE = {
  OWN: 'OWN',
} as const

export const DATASTRUCTURE_VERSION_TYPES = {
  STANDARD: 'STANDARD',
  ADAPTED: 'ADAPTED',
  CUSTOM: 'CUSTOM',
} as const

export type DatastructureVersionType = (typeof DATASTRUCTURE_VERSION_TYPES)[keyof typeof DATASTRUCTURE_VERSION_TYPES]

export const DATASTRUCTURE_VERSION_ORIGINS = {
  INDIVIDUAL: 'INDIVIDUAL',
} as const

export type DatastructureVersionOrigin =
  (typeof DATASTRUCTURE_VERSION_ORIGINS)[keyof typeof DATASTRUCTURE_VERSION_ORIGINS]

// A later origin, such as a repository, brings its own name.
export interface DatastructureVersionOriginInfo {
  kind: DatastructureVersionOrigin
  name?: string
}

export const DatastructureStylesSchema = z.object({
  nodePositions: z.record(z.string(), z.object({ x: z.number(), y: z.number() })),
})

export type DatastructureStyles = z.infer<typeof DatastructureStylesSchema>

export const DatastructureVersionSourceEnum = enumFromConst(DATASTRUCTURE_VERSION_SOURCE)

export type DatastructureVersionSource =
  (typeof DATASTRUCTURE_VERSION_SOURCE)[keyof typeof DATASTRUCTURE_VERSION_SOURCE]

// DATASTRUCTURE VERSIONS

export const DatastructureVersionApiResponseSchema = z.object({
  id: z.string(),
  // Assigned by the registry when the model is stored, so a version that carries no model yet
  // — a draft whose diagram is still empty — has no number.
  version: z.string().nullable(),
  description: z.string().nullable(),
  dataStructureVersionStatus: DatastructureStatusEnum,
  dataStructureVersionSource: DatastructureVersionSourceEnum,
  modelName: z.string().nullable(),
  // Versioned CORE URN of this version's model (DataStructure) artifact in Model Forge.
  modelUrn: z.string().nullable().optional(),
  model: z.record(z.string(), z.unknown()).nullable(),
  styles: z.record(z.string(), z.unknown()).nullable(),
  // Versioned CORE URNs of the published structures this version was built from. The import pins
  // the version, so a later version of a structure leaves this one untouched.
  importedStructureUrns: z.array(z.string()).nullable().optional(),
  inUse: z.boolean().optional(),
  inUseByReleased: z.boolean().optional(),
  dataStructure: ItemSchema,
  createdAt: z.string(),
  modifiedAt: z.string(),
})

export const DatastructureVersionSummaryApiResponseSchema = z.object({
  id: z.string(),
  version: z.string().nullable(),
  description: z.string().nullable(),
  dataStructureVersionStatus: DatastructureStatusEnum,
  dataStructureVersionSource: DatastructureVersionSourceEnum,
  createdAt: z.string(),
  modifiedAt: z.string(),
  dataStructureId: z.string(),
  // Versioned CORE URN of this version's model in Model Forge; absent while the version has none.
  modelUrn: z.string().nullable().optional(),
  inUse: z.boolean().optional(),
  inUseByReleased: z.boolean().optional(),
})

// The version is assigned by the registry on store, never authored: the form carries it only to
// display the assigned value, so it has no shape to enforce and is empty until the first store.
const versionSchema = z.string()

export const DatastructureVersionFormDraftSchema = z.object({
  id: z.string(),
  version: versionSchema,
  description: z.string().trim(),
  dataStructureVersionSource: DatastructureVersionSourceEnum,
  dataStructureVersionStatus: DatastructureStatusEnum,
  modelName: z.string().trim().nullable(),
  nodes: z.array(z.custom<DatastructureNode>()),
  edges: z.array(z.custom<DatastructureEdge>()),
})

export const DatastructureVersionFormAvailableSchema = DatastructureVersionFormDraftSchema.extend({
  description: z
    .string()
    .trim()
    .min(1, 'common.errors.required' satisfies MessageKey),
  modelName: z
    .string()
    .trim()
    .min(1, 'common.errors.required' satisfies MessageKey),
  // Available datastructure models must have at least one node
  nodes: z.array(z.custom<DatastructureNode>()).min(1),
  edges: z.array(z.custom<DatastructureEdge>()),
})

export const DatastructureVersionCreateSchema = z.object({
  description: z
    .string()
    .trim()
    .max(MAX_DESCRIPTION_LENGTH, 'common.errors.descriptionMaxLength' satisfies MessageKey)
    .optional(),
  dataStructureVersionStatus: DatastructureStatusEnum.optional(),
  modelName: z.string().trim().nullable().optional(),
  model: z.record(z.string(), z.unknown()).nullable().optional(),
  styles: DatastructureStylesSchema.nullable().optional(),
  importedStructureUrns: z.array(z.string()).nullable().optional(),
})

export type DatastructureVersion = z.infer<typeof DatastructureVersionApiResponseSchema>
export type DatastructureVersionSummary = z.infer<typeof DatastructureVersionSummaryApiResponseSchema>

export type DatastructureVersionFormData = z.infer<typeof DatastructureVersionFormDraftSchema>
export type DatastructureVersionCreateData = z.infer<typeof DatastructureVersionCreateSchema>
export type DatastructureVersionPutData = DatastructureVersionCreateData & WithId
export type DatastructureVersionPatchData = Partial<DatastructureVersionCreateData>

// DATASTRUCTURE TYPES

export const DatastructureApiResponseSchema = z.object({
  id: z.string(),
  name: z.string(),
  description: z.string().nullable(),
  assignments: z.array(AssignmentSchema).optional(),
  inUse: z.boolean().optional(),
  inUseByReleased: z.boolean().optional(),
  createdAt: z.string(),
  modifiedAt: z.string(),
  dataStructureVersions: z.array(DatastructureVersionSummaryApiResponseSchema),
})

export type Datastructure = z.infer<typeof DatastructureApiResponseSchema>

export const DatastructureApiResponseSummarySchema = z.object({
  id: z.string(),
  name: z.string(),
  description: z.string().nullable(),
})

export const DatastructureFormSchema = z.object({
  id: z.string(),
  name: z
    .string()
    .trim()
    .min(MIN_NAME_LENGTH, 'common.errors.nameRequired' satisfies MessageKey)
    .max(MAX_NAME_LENGTH, 'common.errors.nameMaxLength' satisfies MessageKey),
  description: z
    .string()
    .trim()
    .min(MIN_DESCRIPTION_LENGTH, 'common.errors.descriptionRequired' satisfies MessageKey)
    .max(MAX_DESCRIPTION_LENGTH, 'common.errors.descriptionMaxLength' satisfies MessageKey),
})

export type DatastructureFormData = z.infer<typeof DatastructureFormSchema>

export const DatastructureCreateFormSchema = z.object({
  name: z
    .string()
    .trim()
    .min(MIN_NAME_LENGTH, 'common.errors.nameRequired' satisfies MessageKey)
    .max(MAX_NAME_LENGTH, 'common.errors.nameMaxLength' satisfies MessageKey),
  description: z
    .string()
    .trim()
    .min(MIN_DESCRIPTION_LENGTH, 'common.errors.descriptionRequired' satisfies MessageKey)
    .max(MAX_DESCRIPTION_LENGTH, 'common.errors.descriptionMaxLength' satisfies MessageKey),
})

export const DatastructureCreateDataSchema = z.object({
  name: z
    .string()
    .trim()
    .min(MIN_NAME_LENGTH, 'common.errors.nameRequired' satisfies MessageKey)
    .max(MAX_NAME_LENGTH, 'common.errors.nameMaxLength' satisfies MessageKey),
  description: z
    .string()
    .trim()
    .min(MIN_DESCRIPTION_LENGTH, 'common.errors.descriptionRequired' satisfies MessageKey)
    .max(MAX_DESCRIPTION_LENGTH, 'common.errors.descriptionMaxLength' satisfies MessageKey),
  assignments: z.array(AssignmentSchema).optional(),
})

export type DatastructureCreateFormData = z.infer<typeof DatastructureCreateFormSchema>
export type DatastructureCreateData = z.infer<typeof DatastructureCreateDataSchema>

export type DatastructurePatchData = Partial<DatastructureCreateData> & WithId

// DATASTRUCTURE LIST DATA

export type DatastructuresListData = {
  id: string
  name: string
  description: string
  status: DatastructureStatusType | null
  type: DatastructureVersionType | null
  origin: DatastructureVersionOriginInfo | null
  versionNumber: string | null
  modelUrn?: string | null
  versions: DatastructuresListData[]
  inUse?: boolean
  inUseByReleased?: boolean
  versionCountByStatus?: Record<DatastructureStatusType, number>
  inUseByReleasedVersionCount?: number
}
