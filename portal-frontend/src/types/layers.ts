import z from 'zod'

import type { MessageKey } from '@/i18n/messageKeys'
import { getCqlFilterError } from '@/utils/cqlFilter'

export const LAYER_DESCRIPTION_MAX_LENGTH = 150
export const LAYER_TITLE_MAX_LENGTH = 80

export const BoundingBoxResponseSchema = z.object({
  minX: z.number(),
  minY: z.number(),
  maxX: z.number(),
  maxY: z.number(),
  crs: z.string(),
})

export type BoundingBox = z.infer<typeof BoundingBoxResponseSchema>

export const BoundingBoxPayloadSchema = z.object({
  minX: z.number(),
  minY: z.number(),
  maxX: z.number(),
  maxY: z.number(),
  crs: z.string(),
})

const LayerBaseSchema = z.object({
  dataSinkId: z.uuid(),
  layerName: z.string(),
  title: z.string(),
  description: z.string().optional(),
  attribute: z.array(z.string()),
  geometryColumnRef: z.string(),
  cqlFilter: z.string().nullable(),
  alternativeStyleIds: z.array(z.uuid()),
  crs: z.string(),
})

export const LayerSchema = LayerBaseSchema.extend({
  id: z.uuid(),
  datasetId: z.uuid(),
  defaultStyleId: z.uuid().nullable(),
  namedApiId: z.uuid().nullable(),
  nativeBoundingBox: BoundingBoxResponseSchema.nullable(),
  latLonBoundingBox: BoundingBoxResponseSchema.nullable(),
  createdAt: z.string(),
  modifiedAt: z.string(),
})

const boundingBoxCoord = z
  .string()
  .trim()
  .refine(v => v !== '', { message: 'common.errors.required' satisfies MessageKey })
  .refine(v => Number.isFinite(Number(v)), { message: 'common.errors.invalidNumber' satisfies MessageKey })

export const BoundingBoxStrictSchema = z.object({
  minX: boundingBoxCoord,
  minY: boundingBoxCoord,
  maxX: boundingBoxCoord,
  maxY: boundingBoxCoord,
  crs: z.string(),
})

const BoundingBoxFormFieldsSchema = z.object({
  minX: z.string(),
  minY: z.string(),
  maxX: z.string(),
  maxY: z.string(),
  crs: z.string(),
})

export const LayerFormSchema = z
  .object({
    id: z.string(),
    title: z
      .string()
      .trim()
      .min(1, 'common.errors.required' satisfies MessageKey)
      .max(
        LAYER_TITLE_MAX_LENGTH,
        'datasets.overview.completion.apis.config.errors.title.tooLong' satisfies MessageKey,
      ),
    layerName: z
      .string()
      .trim()
      .min(1, 'common.errors.required' satisfies MessageKey)
      .max(
        LAYER_TITLE_MAX_LENGTH,
        'datasets.overview.completion.apis.config.errors.layerName.tooLong' satisfies MessageKey,
      )
      .regex(/^[A-Za-z0-9_-]*$/, 'common.errors.invalidCharacters' satisfies MessageKey)
      .regex(/^[^0-9]/, 'common.errors.mustNotStartWithNumber' satisfies MessageKey),
    description: z
      .string()
      .trim()
      .max(
        LAYER_DESCRIPTION_MAX_LENGTH,
        'datasets.overview.completion.apis.config.errors.description.tooLong' satisfies MessageKey,
      )
      .optional()
      .or(z.literal('')),
    dataSinkId: z.string().min(1, 'common.errors.required' satisfies MessageKey),
    attribute: z.array(z.string()).min(1, 'common.errors.required' satisfies MessageKey),
    cqlFilter: z
      .string()
      .trim()
      .superRefine((value, ctx) => {
        const error = getCqlFilterError(value)
        if (error) {
          ctx.addIssue({
            code: 'custom',
            message: `datasets.overview.completion.apis.config.errors.cqlFilter.${error}` satisfies MessageKey,
          })
        }
      }),
    geometryColumnRef: z.string().min(1, 'common.errors.required' satisfies MessageKey),
    nativeCRS: z.string().min(1, 'common.errors.required' satisfies MessageKey),
    crs: z.string().min(1, 'common.errors.required' satisfies MessageKey),
    nativeBoundingBox: BoundingBoxFormFieldsSchema,
    latLonBoundingBox: BoundingBoxFormFieldsSchema,
    defaultStyleId: z.string().nullable(),
    alternativeStyleIds: z.array(z.string()),
  })
  .superRefine((data, ctx) => {
    const result = BoundingBoxStrictSchema.safeParse(data.nativeBoundingBox)
    if (!result.success) {
      result.error.issues.forEach(issue => {
        ctx.addIssue({ code: 'custom', message: issue.message, path: ['nativeBoundingBox', ...issue.path] })
      })
    }
  })

export const LayersFormSchema = z.array(LayerFormSchema).superRefine((layers, ctx) => {
  const seenNames = new Set<string>()
  layers.forEach((layer, index) => {
    if (!layer.layerName) return
    if (seenNames.has(layer.layerName))
      ctx.addIssue({
        code: 'custom',
        message: 'common.errors.nameExists' satisfies MessageKey,
        path: [index, 'layerName'],
      })
    seenNames.add(layer.layerName)
  })
})

export const LayerPayloadSchema = LayerBaseSchema.extend({
  defaultStyleId: z.uuid().optional().nullable(),
  nativeBoundingBox: BoundingBoxPayloadSchema.nullable(),
  latLonBoundingBox: BoundingBoxPayloadSchema.nullable(),
})

export type Layer = z.infer<typeof LayerSchema>
export type LayerFormData = z.infer<typeof LayerFormSchema>
export type LayerApiPayload = z.infer<typeof LayerPayloadSchema>

export type CreateLayerInput = {
  datasetId: string
  data: LayerApiPayload
}

export type UpdateLayerInput = {
  datasetId: string
  layerId: string
  data: LayerApiPayload
}
