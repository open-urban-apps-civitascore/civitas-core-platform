import { z } from 'zod'

import type { MessageKey } from '@/i18n/messageKeys'
import { enumFromConst } from '@/utils/common'
import { isNgsiLdCoreTerm, isValidNgsiLdEntityType } from '@/utils/ngsiLdEntityTypes'

import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH, MIN_NAME_LENGTH } from './common'
import { DatastructureVersionSummary } from './datastructures'

export const DATASINK_TYPES = {
  FROST: 'FROST',
  POSTGIS: 'POSTGIS',
  NGSI_LD: 'NGSI_LD',
} as const

export const DataSinkTypeEnum = enumFromConst(DATASINK_TYPES)

export type DataSinkType = (typeof DATASINK_TYPES)[keyof typeof DATASINK_TYPES]

/** Lifecycle status of a Data storage, one of its tables or one of its entity types (backend `DataSinkStatus`). */
export const DATASINK_STATUS = {
  CONFIGURED: 'CONFIGURED',
  PROVISIONED: 'PROVISIONED',
  SCHEDULED_FOR_DELETION: 'SCHEDULED_FOR_DELETION',
} as const

export type DataSinkStatus = (typeof DATASINK_STATUS)[keyof typeof DATASINK_STATUS]

/** One table of a Geospatial (PostGIS) Data storage. */
export type DataSinkTable = {
  id: string
  dataSetId: string
  dataSinkId: string
  /** Name of the PostGIS table. */
  name: string
  /** Versioned CORE URN of the Data structure version of the rows; unset for a migrated table without one. */
  element?: string
  /** The Data structure version that `element` pins; unset if none is stored. */
  dataStructureVersion?: DatastructureVersionSummary
  status: DataSinkStatus
  /** True while a Layer shows this table. */
  inUseByLayer: boolean
  createdAt: string
  modifiedAt: string
}

/** One entity type of an NGSI-LD Data storage. */
export type DataSinkEntityType = {
  id: string
  dataSinkId: string
  entityType: string
  /** Versioned CORE URN of the Data structure version of the entities. */
  element: string
  /** The Data structure version that `element` pins; unset if none is stored. */
  dataStructureVersion?: DatastructureVersionSummary
  status: DataSinkStatus
  createdAt: string
  modifiedAt: string
}

/** The content of a Data storage: its tables (PostGIS) and its entity types (NGSI-LD). */
export type DataSinkConfiguration = {
  tables: DataSinkTable[]
  entityTypes: DataSinkEntityType[]
}

export type DataSink = {
  id: string
  dataSetId: string
  /** The name of the Data storage. */
  name: string
  /** Optional description of the Data storage. */
  description?: string
  /** The Pipelines that write into this Data storage. More than one only for an NGSI_LD storage. */
  pipelineIds: string[]
  dataSinkType: DataSinkType
  status: DataSinkStatus
  /** True while a Pipeline writes into this Data storage. */
  inUseByPipeline: boolean
  /** True while a Layer shows a table of this Data storage. */
  inUseByLayer: boolean
  /** The tables and entity types of the storage, each with its own status. */
  configuration: DataSinkConfiguration
  /**
   * Versioned CORE URN of this Data storage's configuration artifact in Model Forge; a sink node's
   * `sinkRef` is its `:latest` form.
   */
  configurationUrn?: string
  createdAt: string
  modifiedAt: string
}

/** One table in a create/update request body (`id` set = keep, absent = new, omitted from the list = remove). */
export type DataSinkTableInput = { id?: string; name: string; element: string }

/** One entity type in a create/update request body (entity types are add-only on the backend). */
export type DataSinkEntityTypeInput = { id?: string; entityType: string; element: string }

/** The configuration sent on create/update: the whole set of tables and entity types replaces the stored one. */
export type DataSinkConfigurationInput = {
  tables?: DataSinkTableInput[]
  entityTypes?: DataSinkEntityTypeInput[]
}

export type CreateDataSinkInput = {
  datasetId: string
  data: { dataSinkType: DataSinkType; name: string; description?: string; configuration?: DataSinkConfigurationInput }
}

export type UpdateDataSinkInput = {
  datasetId: string
  dataSinkId: string
  data: { dataSinkType: DataSinkType; name: string; description?: string; configuration: DataSinkConfigurationInput }
  /** Acknowledges that the update discards a provisioned table and its stored data (backend query `confirmDataLoss`). */
  isDataLossConfirmed?: boolean
}

export type DeleteDataSinkInput = {
  datasetId: string
  dataSinkId: string
  /** Acknowledges that the delete discards stored data (backend query `confirmDataLoss`). */
  isDataLossConfirmed?: boolean
}

export const DataStorageFormSchema = z.object({
  name: z
    .string()
    .trim()
    .min(MIN_NAME_LENGTH, 'common.errors.nameRequired' satisfies MessageKey)
    .max(MAX_NAME_LENGTH, 'common.errors.nameMaxLength' satisfies MessageKey),
  description: z
    .string()
    .trim()
    .max(MAX_DESCRIPTION_LENGTH, 'common.errors.descriptionMaxLength' satisfies MessageKey),
})

export type DataStorageFormData = z.infer<typeof DataStorageFormSchema>

// The naming rule of a new entity type, or null when the name is fine.
const entityTypeNameIssue = (entityType: string): MessageKey | null => {
  if (isNgsiLdCoreTerm(entityType)) return 'dataStorages.messages.entityTypeCoreTerm' satisfies MessageKey
  if (!isValidNgsiLdEntityType(entityType)) return 'dataStorages.messages.entityTypeInvalid' satisfies MessageKey
  return null
}

export const DataSinkEntityTypeFormSchema = z
  .object({
    id: z.string().optional(),
    /** "datastructureId/versionId" composite key of the Data structure version */
    dataStructureVersionKey: z.string(),
    element: z.string(),
    entityType: z.string().trim(),
    isDataStructureLoadFailed: z.boolean().optional(),
  })
  .superRefine(({ id, dataStructureVersionKey, entityType, isDataStructureLoadFailed }, context) => {
    if (id) return
    if (!dataStructureVersionKey) {
      context.addIssue({
        code: 'custom',
        path: ['dataStructureVersionKey'],
        message: 'common.errors.required' satisfies MessageKey,
      })
      return
    }
    if (isDataStructureLoadFailed) {
      context.addIssue({
        code: 'custom',
        path: ['dataStructureVersionKey'],
        message: 'dataStorages.modal.dataStructureLoadError' satisfies MessageKey,
      })
      return
    }
    if (entityType === '') {
      context.addIssue({
        code: 'custom',
        path: ['dataStructureVersionKey'],
        message: 'dataStorages.modal.entityTypeNotDerivable' satisfies MessageKey,
      })
      return
    }
    const nameIssue = entityTypeNameIssue(entityType)
    if (nameIssue) context.addIssue({ code: 'custom', path: ['entityType'], message: nameIssue })
  })

export type DataSinkEntityTypeFormData = z.infer<typeof DataSinkEntityTypeFormSchema>

const EntityTypesSchema = z.array(DataSinkEntityTypeFormSchema)

// The UI rule for a main table name is stricter than the backend rule.
export const MAX_MAIN_TABLE_NAME_LENGTH = 30
const MAIN_TABLE_NAME_PATTERN = /^[a-z_][a-z0-9_]*$/

const isValidMainTableName = (name: string): boolean =>
  name.length <= MAX_MAIN_TABLE_NAME_LENGTH && MAIN_TABLE_NAME_PATTERN.test(name)

export const GeoTableFormSchema = z
  .object({
    id: z.string().optional(),
    /** "datastructureId/versionId" composite key of the Data structure version */
    dataStructureVersionKey: z.string(),
    element: z.string(),
    name: z.string().trim(),
    /** The name of a saved table as the backend has it. */
    savedName: z.string().optional(),
  })
  .superRefine(({ id, dataStructureVersionKey, element, name, savedName }, context) => {
    const isDataStructureSaved = !!id && element !== ''
    if (!isDataStructureSaved && !dataStructureVersionKey) {
      context.addIssue({
        code: 'custom',
        path: ['dataStructureVersionKey'],
        message: 'common.errors.required' satisfies MessageKey,
      })
    }
    if (id && name === savedName) return
    if (name === '') {
      context.addIssue({ code: 'custom', path: ['name'], message: 'common.errors.required' satisfies MessageKey })
    } else if (!isValidMainTableName(name)) {
      context.addIssue({
        code: 'custom',
        path: ['name'],
        message: 'dataStorages.modal.mainTableNameInvalid' satisfies MessageKey,
      })
    }
  })

export type GeoTableFormData = z.infer<typeof GeoTableFormSchema>

const TablesSchema = z.array(GeoTableFormSchema)

interface DataStorageFormSchemaOptions {
  isEdit?: boolean
  reservedTableNames?: string[]
}

export const dataStorageFormSchemaFor = (
  dataSinkType: DataSinkType,
  { isEdit = false, reservedTableNames = [] }: DataStorageFormSchemaOptions = {},
) =>
  DataStorageFormSchema.extend({
    entityTypes:
      dataSinkType === DATASINK_TYPES.NGSI_LD
        ? EntityTypesSchema.min(1, 'dataStorages.modal.entityTypesRequired' satisfies MessageKey)
        : EntityTypesSchema,
    tables:
      dataSinkType === DATASINK_TYPES.POSTGIS && !isEdit
        ? TablesSchema.min(1, 'dataStorages.modal.tablesRequired' satisfies MessageKey)
        : TablesSchema,
  }).superRefine(({ entityTypes, tables }, context) => {
    const entityTypeNames = new Set<string>()
    entityTypes.forEach(({ entityType }, index) => {
      if (!entityType) return
      if (entityTypeNames.has(entityType)) {
        context.addIssue({
          code: 'custom',
          path: ['entityTypes', index, 'entityType'],
          message: 'dataStorages.messages.entityTypeExists' satisfies MessageKey,
        })
      }
      entityTypeNames.add(entityType)
    })
    // Table names are unique in the Dataset ignoring case.
    const tableNames = new Set(reservedTableNames.map(name => name.toLowerCase()))
    tables.forEach(({ name }, index) => {
      if (!name) return
      const key = name.toLowerCase()
      if (tableNames.has(key)) {
        context.addIssue({
          code: 'custom',
          path: ['tables', index, 'name'],
          message: 'dataStorages.modal.mainTableNameTaken' satisfies MessageKey,
        })
      }
      tableNames.add(key)
    })
  })

export type DataStorageFormValues = z.infer<ReturnType<typeof dataStorageFormSchemaFor>>
