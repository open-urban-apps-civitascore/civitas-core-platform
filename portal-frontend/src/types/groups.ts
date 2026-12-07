import { z } from 'zod'

import type { MessageKey } from '@/i18n/messageKeys'

import { AssignmentApiResponseSchema, AssignmentScopeEnum } from './assignments'
import { ItemSchema, MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH, MIN_NAME_LENGTH, WithId } from './common'

export type GroupTab = 'info' | 'roles' | 'users'

export const GroupApiResponseSchema = z.object({
  id: z.string(),
  name: z.string().min(MIN_NAME_LENGTH, {
    message: 'common.errors.nameRequired' satisfies MessageKey,
  }),
  description: z.string(),
  members: z.array(ItemSchema).nullable(),
  contactUser: ItemSchema.nullable(),
  assignments: z.array(AssignmentApiResponseSchema).nullable(),
  createdAt: z.string(),
  modifiedAt: z.string(),
})

export type Group = z.infer<typeof GroupApiResponseSchema>

export type UserGroupsListData = Pick<Group, 'id' | 'name' | 'description' | 'contactUser'> & {
  membersCount: number
}

export const AssignmentFormDataSchema = z.object({
  groupId: z.string(),
  roleId: z.string(),
  scopeType: AssignmentScopeEnum.nullable().optional(),
  scopeId: z.string().nullable().optional(),
})

export type AssignmentFormData = z.infer<typeof AssignmentFormDataSchema>

export const GroupApiDataSchema = z.object({
  id: z.string(),
  name: z
    .string()
    .trim()
    .min(MIN_NAME_LENGTH, {
      message: 'common.errors.nameRequired' satisfies MessageKey,
    }),
  description: z.string().trim().optional(),
  contactUserId: z.string().optional(),
  roleIds: z.array(z.string()).optional(),
  memberIds: z.array(z.string()).optional(),
})

export type GroupApiData = z.infer<typeof GroupApiDataSchema>

export const GroupBaseFormDataSchema = z.object({
  id: z.string(),
  name: z
    .string()
    .trim()
    .min(MIN_NAME_LENGTH, {
      message: 'common.errors.nameRequired' satisfies MessageKey,
    })
    .max(MAX_NAME_LENGTH, 'common.errors.nameMaxLength' satisfies MessageKey),
  description: z
    .string()
    .trim()
    .max(MAX_DESCRIPTION_LENGTH, 'common.errors.descriptionMaxLength' satisfies MessageKey)
    .optional(),
  contactUserId: z.string(),
  members: z.array(z.string()),
  assignments: z.array(AssignmentFormDataSchema),
})

export type GroupBaseFormData = z.infer<typeof GroupBaseFormDataSchema>

export type CreateGroupData = Omit<GroupApiData, 'id'> & { name: string }
export type UpdateGroupData = Partial<CreateGroupData> & WithId
