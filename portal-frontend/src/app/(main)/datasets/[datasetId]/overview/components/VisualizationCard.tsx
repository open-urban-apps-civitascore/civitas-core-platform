'use client'

import { Copy, ExternalLink, MoreVertical, PieChart } from 'lucide-react'
import { useRouter } from 'next/navigation'
import { useLocale, useTranslations } from 'next-intl'
import { ComponentType, MouseEvent, useEffect, useRef, useState } from 'react'
import { toast } from 'sonner'

import { useDeleteVisualization } from '@/app/services/api/visualizations/clientRequests'
import { GuardedLink } from '@/components/guarded-link/GuardedLink'
import { WarningModal } from '@/components/modals/warning-modal/WarningModal'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { toDashboardUrl, Visualization, VISUALIZATION_TYPE_QUERY, VisualizationTypeQuery } from '@/types/visualizations'
import { isSagaInFlightError } from '@/utils/errors'
import { formatDateTime } from '@/utils/formatDate'

const TYPE_ICONS: Record<VisualizationTypeQuery, ComponentType<{ className?: string }>> = {
  [VISUALIZATION_TYPE_QUERY.DASHBOARD]: PieChart,
}

interface VisualizationCardProps {
  visualization: Visualization
  datasetId: string
  canEdit: boolean
  // The dataset is available, so the dashboard service sets up a dashboard that has no id yet.
  isDatasetAvailable: boolean
  isOpenDataAccess: boolean
  dashboardPublicUrl: string
}

/** Splits a URL into its origin and the rest, so that the card can highlight the rest. */
const splitUrl = (url: string) => {
  try {
    const { origin } = new URL(url)
    return { origin, rest: url.slice(origin.length) }
  } catch {
    return { origin: '', rest: url }
  }
}

export const VisualizationCard = (props: VisualizationCardProps) => {
  const { visualization, datasetId, canEdit, isDatasetAvailable, isOpenDataAccess, dashboardPublicUrl } = props

  const tCard = useTranslations('datasets.overview.completion.visualizations.card')
  const tConfig = useTranslations('datasets.overview.completion.visualizations.config')

  const router = useRouter()
  const locale = useLocale()
  const [isDeleteOpen, setIsDeleteOpen] = useState(false)
  const deleteVisualization = useDeleteVisualization()
  const wasSyncFailed = useRef(visualization.syncFailed)

  useEffect(() => {
    if (visualization.syncFailed && !wasSyncFailed.current) {
      toast.error(tCard('messages.syncError', { name: visualization.name }))
    }
    wasSyncFailed.current = visualization.syncFailed
  }, [visualization.syncFailed, visualization.name, tCard])

  const Icon = TYPE_ICONS[visualization.type]
  const typeLabel = tConfig(`type.${visualization.type}`)

  const viewUrl = `/datasets/${datasetId}/visualizations/${visualization.id}`
  const editUrl = `${viewUrl}?mode=edit`

  const dashboardUrl = toDashboardUrl(visualization, dashboardPublicUrl)
  const dashboardOpenUrl = toDashboardUrl(visualization, dashboardPublicUrl, locale)
  const isProvisioning = isDatasetAvailable && !visualization.externalDashboardId && !visualization.syncFailed
  // Without a planned retry, the automatic attempts have ended.
  const syncFailedReason = visualization.nextSyncAttemptAt
    ? tCard('syncFailedRetryScheduled', { time: formatDateTime(visualization.nextSyncAttemptAt, locale) })
    : tCard('syncFailedRetryExhausted')

  const suppressCardNavigation = (e: MouseEvent) => {
    e.preventDefault()
    e.stopPropagation()
  }

  const handleCopyUrl = async () => {
    if (!dashboardUrl) return

    try {
      await navigator.clipboard.writeText(dashboardUrl)
      toast.success(tCard('messages.copySuccess'))
    } catch {
      // Clipboard access can fail in insecure contexts; do not report a successful copy.
    }
  }

  const handleConfirmDelete = async () => {
    try {
      await deleteVisualization.mutateAsync({ datasetId, visualizationId: visualization.id })
      toast.success(tCard('messages.deleteSuccess'))
      setIsDeleteOpen(false)
      router.refresh()
    } catch (error) {
      toast.error(isSagaInFlightError(error) ? tCard('messages.sagaInFlightError') : tCard('messages.deleteError'))
    }
  }

  const renderUrl = (url: string) => {
    const { origin, rest } = splitUrl(url)
    return (
      <span className="flex-1">
        <span className="text-muted-foreground font-normal">{origin}</span>
        <strong>{rest}</strong>
      </span>
    )
  }

  return (
    <>
      <GuardedLink
        data-testid={`visualizationCard-${visualization.id}`}
        className="flex flex-col bg-white border rounded-sm overflow-hidden group cursor-pointer"
        href={viewUrl}
      >
        <div className="flex items-start gap-3 p-5">
          <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-muted">
            <Icon className="h-5 w-5 text-muted-foreground" />
          </div>

          <div className="flex min-w-0 flex-1 flex-col gap-2">
            <div className="flex flex-wrap items-center gap-2">
              <span className="text-sm font-normal text-muted-foreground">{typeLabel}</span>
              {visualization.syncFailed && (
                <Tooltip>
                  <TooltipTrigger asChild>
                    <Badge variant="destructive">{tCard('syncFailedBadge')}</Badge>
                  </TooltipTrigger>
                  <TooltipContent>{syncFailedReason}</TooltipContent>
                </Tooltip>
              )}
              {isProvisioning && (
                <Tooltip>
                  <TooltipTrigger asChild>
                    <Badge variant="secondary">{tCard('provisioningBadge')}</Badge>
                  </TooltipTrigger>
                  <TooltipContent>{tCard('provisioningTooltip')}</TooltipContent>
                </Tooltip>
              )}
              {!visualization.released && <Badge variant="secondary">{tCard('draftBadge')}</Badge>}
              {isOpenDataAccess ? (
                <Badge variant="secondary">{tConfig('openDataBadge')}</Badge>
              ) : (
                <Tooltip>
                  <TooltipTrigger asChild>
                    <Badge variant="secondary">{tConfig('protectedBadge')}</Badge>
                  </TooltipTrigger>
                  <TooltipContent>{tConfig('protectedBadgeTooltip')}</TooltipContent>
                </Tooltip>
              )}
            </div>
            <span className="font-medium truncate group-hover:underline">{visualization.name}</span>
            {visualization.description && (
              <span className="text-sm font-normal text-muted-foreground line-clamp-2">
                {visualization.description}
              </span>
            )}
          </div>

          <div className="flex items-center shrink-0">
            {dashboardOpenUrl ? (
              // A button, not a link: the card itself is a link, and links must not be nested.
              <Button
                type="button"
                variant="ghost"
                size="icon"
                className="h-8 w-8"
                aria-label={tCard('actions.openDashboard')}
                data-testid={`visualizationCardOpen-${visualization.id}`}
                onClick={e => {
                  suppressCardNavigation(e)
                  globalThis.open(dashboardOpenUrl, '_blank', 'noopener,noreferrer')
                }}
              >
                <ExternalLink className="h-4 w-4" />
              </Button>
            ) : (
              <Tooltip>
                <TooltipTrigger asChild>
                  <span>
                    <Button
                      variant="ghost"
                      size="icon"
                      className="h-8 w-8"
                      disabled
                      aria-label={tCard('actions.openDashboard')}
                      onClick={suppressCardNavigation}
                    >
                      <ExternalLink className="h-4 w-4" />
                    </Button>
                  </span>
                </TooltipTrigger>
                <TooltipContent>{tCard('notYetProvisionedTooltip')}</TooltipContent>
              </Tooltip>
            )}

            <DropdownMenu>
              <DropdownMenuTrigger asChild>
                <Button
                  variant="ghost"
                  size="icon"
                  className="h-8 w-8"
                  data-testid={`visualizationCardMenu-${visualization.id}`}
                  aria-label={tCard('menuLabel', { name: visualization.name })}
                  onClick={suppressCardNavigation}
                >
                  <MoreVertical className="h-4 w-4" />
                </Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end">
                {canEdit && (
                  <DropdownMenuItem asChild data-testid={`visualizationCardMenuEdit-${visualization.id}`}>
                    <GuardedLink href={editUrl}>{tCard('actions.edit')}</GuardedLink>
                  </DropdownMenuItem>
                )}
                <DropdownMenuItem asChild data-testid={`visualizationCardMenuView-${visualization.id}`}>
                  <GuardedLink href={viewUrl}>{tCard('actions.view')}</GuardedLink>
                </DropdownMenuItem>
                {dashboardUrl && (
                  <DropdownMenuItem
                    onClick={e => {
                      e.stopPropagation()
                      void handleCopyUrl()
                    }}
                    data-testid={`visualizationCardMenuCopy-${visualization.id}`}
                  >
                    {tCard('actions.copyUrl')}
                  </DropdownMenuItem>
                )}
                {canEdit && (
                  <DropdownMenuItem
                    variant="destructive"
                    onClick={e => {
                      e.stopPropagation()
                      setIsDeleteOpen(true)
                    }}
                    data-testid={`visualizationCardMenuDelete-${visualization.id}`}
                  >
                    {tCard('actions.delete')}
                  </DropdownMenuItem>
                )}
              </DropdownMenuContent>
            </DropdownMenu>
          </div>
        </div>
        {dashboardUrl && (
          <>
            <div className="border-t" />
            <div className="pl-17 pr-4 py-6 text-sm break-all flex items-center gap-2">
              {renderUrl(dashboardUrl)}
              <Button
                type="button"
                variant="ghost"
                size="icon"
                onClick={e => {
                  suppressCardNavigation(e)
                  void handleCopyUrl()
                }}
                className="h-8 w-8 shrink-0 text-muted-foreground hover:text-foreground"
                data-testid={`visualizationCardCopy-${visualization.id}`}
                aria-label={tCard('actions.copyUrl')}
              >
                <Copy className="h-4 w-4" />
              </Button>
            </div>
          </>
        )}
      </GuardedLink>

      <WarningModal
        open={isDeleteOpen}
        onOpenChange={setIsDeleteOpen}
        title={tCard('deleteConfirm.title')}
        description={tCard('deleteConfirm.description', { name: visualization.name })}
        confirmButtonTitle={tCard('deleteConfirm.confirm')}
        onDiscard={() => setIsDeleteOpen(false)}
        onConfirm={handleConfirmDelete}
        isLoading={deleteVisualization.isPending}
      />
    </>
  )
}
