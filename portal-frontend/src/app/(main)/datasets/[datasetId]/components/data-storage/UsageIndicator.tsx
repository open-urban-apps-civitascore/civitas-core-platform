'use client'

import { LinkIcon } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useId } from 'react'

import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'

export interface StorageUsage {
  pipelineNames: string[]
  hints: string[]
}

interface UsageIndicatorProps {
  usage: StorageUsage
}

export const UsageIndicator = (props: UsageIndicatorProps) => {
  const { usage } = props
  const t = useTranslations('dataStorages.usage')
  const usageId = useId()
  const pipelinesText =
    usage.pipelineNames.length > 0
      ? `${t('usedByPipelines', { count: usage.pipelineNames.length })} ${usage.pipelineNames.join(', ')}`
      : null

  return (
    <>
      <Tooltip>
        <TooltipTrigger asChild>
          <button
            type="button"
            className="rounded-sm text-muted-foreground outline-none hover:text-foreground focus-visible:ring-[3px] focus-visible:ring-ring/50"
            aria-label={t('inUse')}
            aria-describedby={usageId}
          >
            <LinkIcon className="h-4 w-4" />
          </button>
        </TooltipTrigger>
        <TooltipContent variant="inverse" className="flex max-w-sm flex-col gap-1 text-sm">
          <span className="font-semibold">{t('inUse')}</span>
          {usage.pipelineNames.length > 0 && (
            <span>
              <span className="text-background/60">{t('usedByPipelines', { count: usage.pipelineNames.length })}</span>{' '}
              {usage.pipelineNames.join(', ')}
            </span>
          )}
          {usage.hints.map(hint => (
            <span key={hint}>{hint}</span>
          ))}
        </TooltipContent>
      </Tooltip>
      <span id={usageId} className="sr-only">
        {pipelinesText && `${pipelinesText}. `}
        {usage.hints.join(' ')}
      </span>
    </>
  )
}
