import { z } from 'zod'

import type { MessageKey } from '@/i18n/messageKeys'

export const VISUALIZATION_TYPE_QUERY = {
  DASHBOARD: 'dashboard',
} as const

export type VisualizationTypeQuery = (typeof VISUALIZATION_TYPE_QUERY)[keyof typeof VISUALIZATION_TYPE_QUERY]

export const isVisualizationTypeQuery = (value: unknown): value is VisualizationTypeQuery =>
  value === VISUALIZATION_TYPE_QUERY.DASHBOARD

// The standalone modes of the dashboard service: from the normal view (0) to the view without
// navigation, title and tabs (3).
export const STANDALONE_MODES = [0, 1, 2, 3] as const

export type StandaloneMode = (typeof STANDALONE_MODES)[number]

// Without top navigation; the same default as the backend.
export const DEFAULT_STANDALONE_MODE: StandaloneMode = 1

export interface Visualization {
  id: string
  name: string
  description?: string
  type: VisualizationTypeQuery
  // Null until the dashboard service has materialized the dashboard.
  externalDashboardId: string | null
  syncFailed?: boolean
  // Only users who may edit the dashboard get the error text.
  syncError?: string
  // When the automatic retry syncs the dashboard again; absent when no retry is planned.
  nextSyncAttemptAt?: string
  // CORE owns the publication state; the dashboard service only mirrors it.
  released: boolean
  standaloneMode: StandaloneMode
  showFilters: boolean
  filterExpansion: 'DEFAULT' | 'COLLAPSED' | 'EXPANDED'
}

const VISUALIZATION_SYNC_ERROR_MAX_LENGTH = 2000

// --- Backend schema (DashboardOutputDTO; visualizationType is the DTO's uppercase discriminator
// - the API currently only has one visualization kind, but the union is meant to grow)

export const VisualizationApiResponseSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  description: z.string().nullable().optional(),
  visualizationType: z.literal('DASHBOARD'),
  dataSetId: z.uuid(),
  dataSetName: z.string().optional(),
  dataPoolId: z.uuid().nullable().optional(),
  dataSetOpenDataAccess: z.boolean().optional(),
  externalDashboardId: z.string().nullable(),
  syncFailed: z.boolean(),
  // Null for users who may not edit the dashboard.
  syncError: z.string().max(VISUALIZATION_SYNC_ERROR_MAX_LENGTH).nullable(),
  syncAttempts: z.number().int().min(0),
  // Null when no retry is planned, also after the last allowed retry.
  nextSyncAttemptAt: z.iso.datetime({ offset: true }).nullable(),
  released: z.boolean().optional(),
  standaloneMode: z.literal(STANDALONE_MODES),
  showFilters: z.boolean(),
  filterExpansion: z.enum(['DEFAULT', 'COLLAPSED', 'EXPANDED']),
  createdAt: z.string(),
  modifiedAt: z.string(),
})

export type VisualizationApiResponse = z.infer<typeof VisualizationApiResponseSchema>

export const VisualizationListApiResponseSchema = z.array(VisualizationApiResponseSchema)

export const toVisualization = (dto: VisualizationApiResponse): Visualization => ({
  id: dto.id,
  name: dto.name,
  description: dto.description ?? undefined,
  type: VISUALIZATION_TYPE_QUERY.DASHBOARD,
  externalDashboardId: dto.externalDashboardId,
  syncFailed: dto.syncFailed,
  syncError: dto.syncError ?? undefined,
  nextSyncAttemptAt: dto.nextSyncAttemptAt ?? undefined,
  released: dto.released ?? false,
  standaloneMode: dto.standaloneMode,
  showFilters: dto.showFilters,
  filterExpansion: dto.filterExpansion,
})

// `locale` makes the dashboard service use the portal language (its `_l_` parameter; the CORE security
// manager keeps it for the session). Pass it only for links the user opens, not for URLs the user
// copies and shares, so a shared link does not set the sender's language for the recipient.
export const toDashboardUrl = (
  visualization: Visualization,
  dashboardPublicUrl: string,
  locale?: string,
): string | undefined => {
  if (!visualization.externalDashboardId || !dashboardPublicUrl) return undefined

  const params = new URLSearchParams({
    standalone: String(visualization.standaloneMode),
  })
  params.set('show_filters', visualization.showFilters ? '1' : '0')
  if (visualization.filterExpansion !== 'DEFAULT') {
    params.set('expand_filters', visualization.filterExpansion === 'EXPANDED' ? '1' : '0')
  }
  if (locale) {
    params.set('_l_', locale)
  }
  return `${dashboardPublicUrl.replace(/\/$/, '')}/dashboard/${encodeURIComponent(visualization.externalDashboardId)}/?${params}`
}

export const VISUALIZATION_DESCRIPTION_MAX_LENGTH = 150
// The same limit as the backend.
export const VISUALIZATION_NAME_MAX_LENGTH = 255

export const visualizationFormSchema = z.object({
  name: z
    .string()
    .trim()
    .min(1, 'datasets.overview.completion.visualizations.config.errors.title.required' satisfies MessageKey)
    .max(
      VISUALIZATION_NAME_MAX_LENGTH,
      'datasets.overview.completion.visualizations.config.errors.title.maxLength' satisfies MessageKey,
    ),
  description: z.string().max(VISUALIZATION_DESCRIPTION_MAX_LENGTH).optional(),
  released: z.boolean(),
  // A string, because the select field of the form works with strings.
  standaloneMode: z.enum(['0', '1', '2', '3']),
  showFilters: z.boolean(),
  filterExpansion: z.enum(['DEFAULT', 'COLLAPSED', 'EXPANDED']),
})

export type VisualizationFormData = z.infer<typeof visualizationFormSchema>

export type CreateVisualizationInput = {
  datasetId: string
  visualization: VisualizationFormData
}

export type DeleteVisualizationInput = {
  datasetId: string
  visualizationId: string
}

export type UpdateVisualizationInput = {
  datasetId: string
  visualizationId: string
  visualization: VisualizationFormData
}

// VisualizationInputDTO's @JsonTypeInfo discriminator lives on the abstract base class, so Jackson
// requires it on the wire even though the controller binds directly to the concrete
// DashboardInputDTO — the form itself never lets the user pick a type, so it's added here rather
// than carried around in VisualizationFormData.
export const toVisualizationPayload = (data: VisualizationFormData) => ({
  ...data,
  standaloneMode: Number(data.standaloneMode),
  visualizationType: 'DASHBOARD',
})
