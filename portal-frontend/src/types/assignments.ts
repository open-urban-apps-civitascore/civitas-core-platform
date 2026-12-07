import z from 'zod'

import type { MessageKey } from '@/i18n/messageKeys'
import { enumFromConst } from '@/utils/common'

import { GroupSummarySchema, ItemSchema } from './common'
import { RoleTypeEnum } from './roles'

export const ASSIGNMENT_SCOPE_TYPES = {
  TENANT: 'TENANT',
  DATASTRUCTURE: 'DATASTRUCTURE',
  DATASOURCE: 'DATASOURCE',
  DATASET: 'DATASET',
  DATAPOOL: 'DATAPOOL',
} as const

export const AssignmentScopeEnum = enumFromConst(ASSIGNMENT_SCOPE_TYPES)

export type AssignmentScope = (typeof ASSIGNMENT_SCOPE_TYPES)[keyof typeof ASSIGNMENT_SCOPE_TYPES]

export const AssignmentRoleSchema = z.object({
  id: z.string(),
  name: z.string(),
  roleType: RoleTypeEnum,
  description: z.string(),
  readonly: z.boolean(),
})

export type AssignmentRole = z.infer<typeof AssignmentRoleSchema>

export const AssignmentApiResponseSchema = z.object({
  id: z.string(),
  createdAt: z.string(),
  modifiedAt: z.string(),
  group: GroupSummarySchema,
  role: AssignmentRoleSchema,
  scopeType: AssignmentScopeEnum.nullable(),
  scope: ItemSchema.nullable(),
})

export const AssignmentSchema = z.object({
  groupId: z.string(),
  roleId: z.string(),
})
export type Assignment = z.infer<typeof AssignmentApiResponseSchema>

export type CreateAssignmentData = { groupId: string; roleId: string; scopeType?: string; scopeId?: string }

export type UpdateAssignmentData = CreateAssignmentData & { id: string }

export const AssignmentScopedInputSchema = z.object({
  groupId: z
    .string()
    .trim()
    .min(1, 'common.errors.required' satisfies MessageKey),
  roleId: z
    .string()
    .trim()
    .min(1, 'common.errors.required' satisfies MessageKey),
})

export type AssignmentScopedInput = z.infer<typeof AssignmentScopedInputSchema>
