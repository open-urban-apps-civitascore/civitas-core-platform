import { notFound } from 'next/navigation'

import { getVisualization } from '@/app/services/api/visualizations/serverRequests'
import { toVisualization, VisualizationApiResponseSchema } from '@/types/visualizations'

import { VisualizationConfigPage } from '../components/VisualizationConfigPage'

interface VisualizationDetailPageProps {
  params: Promise<{ datasetId: string; visualizationId: string }>
}

const VisualizationDetailPage = async (props: VisualizationDetailPageProps) => {
  const { datasetId, visualizationId } = await props.params

  // Only a missing dashboard shows the 404 page; other errors go to the error boundary.
  const visualizationResult = await getVisualization(datasetId, visualizationId)

  if (!visualizationResult) {
    notFound()
  }

  const parsedVisualization = VisualizationApiResponseSchema.safeParse(visualizationResult.data)
  if (!parsedVisualization.success) {
    console.error('The visualization response does not match the expected schema.', parsedVisualization.error)
    throw new Error()
  }
  const visualization = parsedVisualization.data

  return (
    <VisualizationConfigPage
      testId="visualizationDetailPage"
      dataset={{
        id: visualization.dataSetId,
        openDataAccess: visualization.dataSetOpenDataAccess ?? false,
        datapool: visualization.dataPoolId ? { id: visualization.dataPoolId } : undefined,
      }}
      existingVisualization={toVisualization(visualization)}
    />
  )
}

export default VisualizationDetailPage
