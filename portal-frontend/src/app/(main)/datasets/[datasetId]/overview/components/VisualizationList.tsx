'use client'

import { ChevronDown, Info } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { GuardedLink } from '@/components/guarded-link/GuardedLink'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Visualization } from '@/types/visualizations'

import { VisualizationCard } from './VisualizationCard'

interface VisualizationListProps {
  datasetId: string
  visualizations: Visualization[]
  canEdit: boolean
  canCreate: boolean
  isDatasetAvailable: boolean
  // A change of dashboard rights has not reached the dashboard service yet.
  isAccessPending?: boolean
  isOpenDataAccess: boolean
  dashboardPublicUrl: string
  // The list could not be loaded, so an empty list does not mean that the Dataset has no dashboards.
  isLoadError?: boolean
  onRetry?: () => void
}

export const VisualizationList = (props: VisualizationListProps) => {
  const {
    datasetId,
    visualizations,
    canEdit,
    canCreate,
    isDatasetAvailable,
    isAccessPending = false,
    isOpenDataAccess,
    dashboardPublicUrl,
    isLoadError = false,
    onRetry,
  } = props
  const t = useTranslations('datasets.overview.completion.visualizations')
  const tCommon = useTranslations('common')

  const renderContent = () => {
    if (isLoadError) {
      return (
        <div className="flex items-center gap-4 mt-4 text-sm" role="alert" data-testid="visualizationLoadError">
          <span>{t('loadError')}</span>
          {onRetry && (
            <Button type="button" variant="outline" size="sm" onClick={onRetry}>
              {tCommon('errors.tryAgain')}
            </Button>
          )}
        </div>
      )
    }
    if (!visualizations.length) {
      return <p className="mt-4 text-sm font-normal">{t('empty')}</p>
    }
    return (
      <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-1 lg:grid-cols-2 xl:grid-cols-3 gap-4 mt-4">
        {visualizations.map(visualization => (
          <VisualizationCard
            key={visualization.id}
            visualization={visualization}
            datasetId={datasetId}
            canEdit={canEdit}
            isDatasetAvailable={isDatasetAvailable}
            isOpenDataAccess={isOpenDataAccess}
            dashboardPublicUrl={dashboardPublicUrl}
          />
        ))}
      </div>
    )
  }

  return (
    <div>
      <div className="flex justify-end">
        {canCreate && (
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button variant="outline">
                {t('addButton')}
                <ChevronDown className="ml-2 h-4 w-4" />
              </Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end">
              <DropdownMenuItem asChild>
                <GuardedLink
                  href={`/datasets/${datasetId}/visualizations?type=dashboard`}
                  className="flex items-center gap-3"
                >
                  <span>{t('dashboard')}</span>
                  <span className="text-xs text-muted-foreground">{t('dashboardSubtitle')}</span>
                </GuardedLink>
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
        )}
      </div>

      {isAccessPending && visualizations.length > 0 && (
        <div
          className="flex items-center gap-2 p-3 mt-4 rounded-md bg-muted text-muted-foreground text-sm"
          data-testid="visualizationAccessPending"
        >
          <Info className="h-4 w-4 shrink-0" />
          <span>{t('accessPending')}</span>
        </div>
      )}

      {renderContent()}
    </div>
  )
}
