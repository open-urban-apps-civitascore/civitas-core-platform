'use client'

import { useCallback } from 'react'

import { useGetDataset } from '@/app/services/api/datasets/clientRequests'
import { usePermissions } from '@/hooks/use-permissions'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES, type PermissionName, type ScopedPermissionCheck } from '@/types/currentUser'
import { Dataset, DATASET_STATUS_TYPES } from '@/types/datasets'

export type DatasetPermissionSubject = Pick<Dataset, 'id' | 'dataSetStatus' | 'datapool'>

// The scoped check for one dataset: a direct grant on the dataset or a grant on the pool it is in.
// A plain function, so a place that holds a different state of the dataset (for example after a move) uses the same rule.
export const hasScopedDatasetPermission = (
  hasScopedPermission: ScopedPermissionCheck,
  permission: PermissionName,
  dataset: DatasetPermissionSubject | undefined,
): boolean =>
  !!dataset &&
  hasScopedPermission(permission, ASSIGNMENT_SCOPE_TYPES.DATASET, dataset.id, dataset.datapool?.id ?? undefined)

export interface DatasetPermissions {
  isDraft: boolean
  isReady: boolean
  canRead: boolean
  canRelease: boolean
  canReadDatastructures: boolean
  canEditMetadata: boolean
  canChangePool: boolean
  canViewApis: boolean
  canEditApis: boolean
  canEditPipeline: boolean
  canCreatePipeline: boolean
  canDeletePipeline: boolean
  canEditDataStorages: boolean
}

// Single source of truth for what may be done with a dataset and the apis and pipelines inside it.
// Fails closed while the dataset or the permissions are still loading.
export const useDatasetPermissions = (dataset: DatasetPermissionSubject | undefined): DatasetPermissions => {
  const { hasPermission, hasScopedPermission } = usePermissions()

  const isDraft = dataset?.dataSetStatus === DATASET_STATUS_TYPES.DRAFT
  const isReady = dataset?.dataSetStatus === DATASET_STATUS_TYPES.READY
  const isAvailable = dataset?.dataSetStatus === DATASET_STATUS_TYPES.AVAILABLE

  const scoped = (permission: PermissionName) => hasScopedDatasetPermission(hasScopedPermission, permission, dataset)

  const canRead = scoped(PERMISSION_NAMES.DATASET_READ)
  const canUpdate = scoped(PERMISSION_NAMES.DATASET_UPDATE)
  const canRelease = scoped(PERMISSION_NAMES.DATASET_RELEASE)
  const canReadDatasources = hasPermission(PERMISSION_NAMES.DATASOURCE_READ)
  const canReadDatastructures = hasPermission(PERMISSION_NAMES.DATASTRUCTURE_READ)

  // Metadata stays editable after release. Updating the released dataset needs DATASET_RELEASE.
  const canEditMetadata = canUpdate && (!isAvailable || canRelease)

  // Moving needs the metadata edit and, for a dataset inside a pool, the right to update that pool.
  const poolId = dataset?.datapool?.id
  const canUpdateCurrentPool =
    !!poolId && hasScopedPermission(PERMISSION_NAMES.DATAPOOL_UPDATE, ASSIGNMENT_SCOPE_TYPES.DATAPOOL, poolId)
  const canChangePool = canEditMetadata && (!poolId || canUpdateCurrentPool)

  // The api layer config additionally needs data structures permissions
  const canViewApis = canRead && canReadDatastructures
  const canEditApis = canViewApis && canUpdate && isDraft

  // Editing a pipeline additionally requires data structures and datasources permissions
  const canEditPipeline = canRead && canUpdate && isDraft && canReadDatasources && canReadDatastructures
  const canCreatePipeline = canEditPipeline
  const canDeletePipeline = canUpdate && isDraft

  const canEditDataStorages = canRead && canUpdate && isDraft

  return {
    isDraft,
    isReady,
    canRead,
    canRelease,
    canReadDatastructures,
    canEditMetadata,
    canChangePool,
    canViewApis,
    canEditApis,
    canEditPipeline,
    canCreatePipeline,
    canDeletePipeline,
    canEditDataStorages,
  }
}

export interface DatasetCreatePermissions {
  canCreateInPool: (poolId: string) => boolean
  canCreateWithoutPool: boolean
}

// Creating a dataset in a pool needs DATASET_CREATE on that pool. Creating one without a pool needs it tenant-wide.
export const useDatasetCreatePermissions = (): DatasetCreatePermissions => {
  const { hasScopedPermission, hasPermissionInScope } = usePermissions()

  const canCreateInPool = useCallback(
    (poolId: string) => hasScopedPermission(PERMISSION_NAMES.DATASET_CREATE, ASSIGNMENT_SCOPE_TYPES.DATAPOOL, poolId),
    [hasScopedPermission],
  )
  const canCreateWithoutPool = hasPermissionInScope(PERMISSION_NAMES.DATASET_CREATE, ASSIGNMENT_SCOPE_TYPES.TENANT)

  return { canCreateInPool, canCreateWithoutPool }
}

export const useDatasetPermissionsById = (datasetId: string): DatasetPermissions & { isLoading: boolean } => {
  const { data, isPending } = useGetDataset({ id: datasetId })
  return { ...useDatasetPermissions(data?.data), isLoading: isPending }
}
