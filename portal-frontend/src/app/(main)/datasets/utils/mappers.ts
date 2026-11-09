import { Dataset } from '@/types/datasets'

export const mapDatasetToFormData = (dataset: Dataset) => {
  return {
    id: dataset.id,
    name: dataset.name,
    description: dataset.description ?? '',
    openDataAccess: dataset.openDataAccess,
    dataSetStatus: dataset.dataSetStatus,
    datapoolId: dataset.datapool?.id ?? null,
  }
}

export const omitDatapoolId = <T extends { datapoolId?: unknown }>(payload: T): Omit<T, 'datapoolId'> => {
  const { datapoolId: _datapoolId, ...rest } = payload
  return rest
}
