import { VisualizationApiResponse } from '@/types/visualizations'

export interface DatasetDashboardGroup {
  dataSetId: string
  dataSetName?: string
  dashboards: VisualizationApiResponse[]
}

/**
 * Groups dashboards by their dataset. The groups keep the order in which their datasets first occur,
 * and each group keeps the order of its dashboards.
 */
export const groupDashboardsByDataset = (dashboards: VisualizationApiResponse[]): DatasetDashboardGroup[] => {
  const groups = new Map<string, DatasetDashboardGroup>()
  for (const dashboard of dashboards) {
    const group = groups.get(dashboard.dataSetId)
    if (group) {
      group.dashboards.push(dashboard)
    } else {
      groups.set(dashboard.dataSetId, {
        dataSetId: dashboard.dataSetId,
        dataSetName: dashboard.dataSetName,
        dashboards: [dashboard],
      })
    }
  }
  return [...groups.values()]
}
