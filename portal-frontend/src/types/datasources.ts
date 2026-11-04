import type { Messages } from 'next-intl'
import { HTMLInputAutoCompleteAttribute } from 'react'
import z from 'zod'

import { CONNECTOR_TYPES, HTTP_PAGINATION_TYPES } from '@/const/connectors'
import type { MessageKey, MessageKeysOf } from '@/i18n/messageKeys'

import { AssignmentScopedInput } from './assignments'
import {
  MAX_DESCRIPTION_LENGTH,
  MAX_NAME_LENGTH,
  MIN_DESCRIPTION_LENGTH,
  MIN_NAME_LENGTH,
  STATUS_TYPES,
  WithId,
} from './common'
import {
  ConnectorApiResponseSchema,
  ConnectorApiToFormSchema,
  ConnectorFormToApiSchema,
  ConnectorLooseSchema,
  ConnectorStrictSchema,
  HttpLooseSchema,
  toConnectorFormShape,
} from './connectors'
import { DatastructureVersionSummaryApiResponseSchema } from './datastructures'

export type DatasourceTab = 'basicInfo' | 'connector' | 'dataStructure' | 'apiCalls' | 'datapools' | 'accessManagement'

export const DATASOURCE_STATUS_TYPES = {
  DRAFT: 'DRAFT',
  AVAILABLE: 'AVAILABLE',
} as const satisfies Partial<typeof STATUS_TYPES>

export type DatasourceStatusType = (typeof DATASOURCE_STATUS_TYPES)[keyof typeof DATASOURCE_STATUS_TYPES]

const enumFromConst = <T extends Record<string, string>>(obj: T) =>
  z.enum(Object.values(obj) as [T[keyof T], ...T[keyof T][]])

export const ConnectorTypeSchema = enumFromConst(CONNECTOR_TYPES)
export const DatasourceStatusSchema = enumFromConst(DATASOURCE_STATUS_TYPES)

export type FormFieldType = 'input' | 'textArea' | 'select' | 'checkbox' | 'file'

export type FormInputType = 'text' | 'password'

type ConnectorTabKey = MessageKeysOf<Messages['datasources']['connectorTab']>

export type ConnectorFieldLabel = { labelKey: ConnectorTabKey; hintKey?: ConnectorTabKey }

export type ConnectorFieldOption = string | { value: string; labelKey: ConnectorTabKey }

export type ConnectorFieldVisibility = { key: string; value: string }

export type ConnectorField = {
  // A dot path such as `authentication.type` addresses a nested configuration field.
  key: string
  type: FormFieldType
  inputType?: FormInputType
  autoComplete?: HTMLInputAutoCompleteAttribute
  normalize?: (value: string) => string
  label: ConnectorFieldLabel
  options?: ConnectorFieldOption[]
  // Shows the field only while the configuration field `key` has the given `value`.
  visibleWhen?: ConnectorFieldVisibility
  defaultValue?: unknown
  required?: boolean
  // Set `placeholderKey` to use a translation string for the placeholder
  // or `placeholder` to set a literal string (for non-translateable technical
  // terms such as URIs, durations, SQL statements).
  placeholderKey?: ConnectorTabKey
  placeholder?: string
  rows?: number
  expert?: boolean
  accept?: string
}

export const DATAPOOL_SCOPE_TYPES = {
  NONE: 'NONE',
  ALL: 'ALL',
  SPECIFIC: 'SPECIFIC',
} as const

export type DatapoolScopeType = (typeof DATAPOOL_SCOPE_TYPES)[keyof typeof DATAPOOL_SCOPE_TYPES]

export const DatapoolScopeSchema = z.discriminatedUnion('type', [
  z.object({ type: z.literal(DATAPOOL_SCOPE_TYPES.NONE) }),
  z.object({ type: z.literal(DATAPOOL_SCOPE_TYPES.ALL) }),
  z.object({ type: z.literal(DATAPOOL_SCOPE_TYPES.SPECIFIC), datapoolIds: z.array(z.string()) }),
])

export type DatapoolScope = z.infer<typeof DatapoolScopeSchema>

export const DatasourceApiResponseSchema = z.object({
  id: z.string(),
  createdAt: z.string(),
  modifiedAt: z.string(),
  name: z.string(),
  description: z.string().nullable(),
  dataSourceStatus: DatasourceStatusSchema,
  connector: ConnectorApiResponseSchema.nullable(),
  dataStructureVersion: DatastructureVersionSummaryApiResponseSchema.nullable(),
  // The API calls that name a Data structure of their own; every other API call uses dataStructureVersion.
  apiCallDataStructureVersions: z
    .array(z.object({ apiCallId: z.string(), dataStructureVersion: DatastructureVersionSummaryApiResponseSchema }))
    .optional(),
  inUse: z.boolean(),
  inUseByReleased: z.boolean(),
  datapoolScope: DatapoolScopeSchema,
  // Versioned CORE URN of this DataSource's configuration artifact in Model Forge. Absent on drafts
  // that have no configuration yet.
  configurationUrn: z.string().nullable().optional(),
})

export type Datasource = z.infer<typeof DatasourceApiResponseSchema>

/* Form schemas for edit */
export const DatasourceBaseFormSchema = z.object({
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
  dataSourceStatus: DatasourceStatusSchema,
  connectorType: ConnectorTypeSchema.optional(),
  configuration: z.record(z.string(), z.unknown()).optional(),
  dataStructureVersionId: z
    .string()
    .trim()
    .min(1, 'common.errors.required' satisfies MessageKey)
    .nullable(),
  datapoolScope: DatapoolScopeSchema.optional(),
})

export type DatasourceBaseFormData = z.infer<typeof DatasourceBaseFormSchema>

export const DatasourceFormDraftSchema = DatasourceBaseFormSchema.superRefine((data, ctx) => {
  if (!data.connectorType || !data.configuration) return
  const result = ConnectorLooseSchema.safeParse(data)
  if (!result.success) {
    result.error.issues.forEach(issue => ctx.addIssue({ ...issue }))
    return
  }
  if (data.connectorType === CONNECTOR_TYPES.HTTP) {
    const http = HttpLooseSchema.safeParse(data.configuration)
    if (!http.success) return
    http.data.apiCalls?.forEach((apiCall, index) => {
      const { pagination } = apiCall
      if (pagination.isEnabled && pagination.type === HTTP_PAGINATION_TYPES.NEXT_LINK && !pagination.nextLinkPath) {
        ctx.addIssue({
          code: 'custom',
          path: ['configuration', 'apiCalls', index, 'pagination', 'nextLinkPath'],
          message: 'common.errors.required',
        })
      }
    })
  }
})

export const DatasourceFormAvailableSchema = DatasourceBaseFormSchema.extend({
  description: z
    .string()
    .trim()
    .min(MIN_DESCRIPTION_LENGTH, 'common.errors.descriptionRequired' satisfies MessageKey)
    .max(MAX_DESCRIPTION_LENGTH, 'common.errors.descriptionMaxLength' satisfies MessageKey),
  connectorType: ConnectorTypeSchema,
  configuration: z.record(z.string(), z.unknown()),
  dataStructureVersionId: z
    .string()
    .trim()
    .min(1, 'common.errors.required' satisfies MessageKey),
}).superRefine((data, ctx) => {
  const result = ConnectorStrictSchema.safeParse(data)
  if (!result.success) {
    result.error.issues.forEach(issue => ctx.addIssue({ ...issue }))
  }
})

export type DatasourceFormDraft = z.input<typeof DatasourceFormDraftSchema>

export const DatasourceApiToFormSchema = DatasourceApiResponseSchema.transform(
  ({ id, name, description, dataSourceStatus, dataStructureVersion, connector, datapoolScope }) => {
    const connectorParsed = connector ? ConnectorApiToFormSchema.safeParse(toConnectorFormShape(connector)) : null
    if (connectorParsed && !connectorParsed.success) {
      console.error('ConnectorApiToFormSchema parse failed:', connectorParsed.error.issues)
    }
    return {
      id,
      name: name ?? '',
      description: description ?? '',
      dataSourceStatus,
      dataStructureVersionId: dataStructureVersion?.id,
      datapoolScope,
      ...(connectorParsed?.success ? connectorParsed.data : {}),
    } as DatasourceFormDraft
  },
)

export const getConnectorIssues = (connector: Datasource['connector']) =>
  connector ? (ConnectorApiToFormSchema.safeParse(toConnectorFormShape(connector)).error?.issues ?? []) : []

export const isConnectorReadable = (connector: Datasource['connector']) => getConnectorIssues(connector).length === 0

export const DatasourceCreateFormSchema = z.object({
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

export type DatasourceCreateData = z.infer<typeof DatasourceCreateFormSchema>
export type DatasourcePatchData = Partial<Omit<DatasourceFormDraft, 'connectorType' | 'configuration'>> &
  WithId & { connector?: z.output<typeof ConnectorFormToApiSchema>; assignments?: AssignmentScopedInput[] }
export type DatasourceMetaPatchData = Pick<DatasourceFormDraft, 'name'> &
  Partial<Pick<DatasourceFormDraft, 'description' | 'datapoolScope'>> &
  WithId & { assignments?: AssignmentScopedInput[] }
