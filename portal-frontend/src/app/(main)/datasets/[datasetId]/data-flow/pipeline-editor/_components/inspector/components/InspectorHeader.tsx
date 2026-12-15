'use client'

/**
 * InspectorHeader Component
 *
 * Displays the header for the inspector panel with node type icon,
 * label, and configuration status badge.
 *
 */

import { Clock, Database, MoreVertical, Network, Play, Radio, Square, Workflow } from 'lucide-react'
import { type Messages, useTranslations } from 'next-intl'
import type { ReactNode, Ref } from 'react'

import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import type { MessageKeysOf } from '@/i18n/messageKeys'

import type { PipelineNodeType } from '../../../_types/pipeline'

// ============================================================================
// Props
// ============================================================================

interface InspectorHeaderProps {
  nodeType: PipelineNodeType
  label: string
  description?: string
  isConfigured: boolean
  onEditDataStorage?: () => void
  menuTriggerRef?: Ref<HTMLButtonElement>
}

// ============================================================================
// Icon Mapping
// ============================================================================

const NODE_TYPE_ICONS: Record<PipelineNodeType, ReactNode> = {
  start: <Play className="h-4 w-4" />,
  end: <Square className="h-4 w-4" />,
  dataSource: <Radio className="h-4 w-4" />,
  cron: <Clock className="h-4 w-4" />,
  frost: <Database className="h-4 w-4" />,
  geoPersistence: <Database className="h-4 w-4" />,
  ngsiLd: <Network className="h-4 w-4" />,
  mapping: <Workflow className="h-4 w-4" />,
}

// Mapping from PipelineNodeType to translation key
const NODE_TYPE_TO_TRANSLATION_KEY: Record<PipelineNodeType, MessageKeysOf<Messages['pipelineEditor']['nodeTypes']>> = {
  start: 'start',
  end: 'end',
  dataSource: 'dataSource',
  cron: 'cronTrigger',
  frost: 'frostStorage',
  geoPersistence: 'geoPersistence',
  ngsiLd: 'ngsiLd',
  mapping: 'mapping',
}

// ============================================================================
// Component
// ============================================================================

export const InspectorHeader: React.FC<InspectorHeaderProps> = props => {
  const { nodeType, label, description, isConfigured, onEditDataStorage, menuTriggerRef } = props
  const t = useTranslations('pipelineEditor')
  const tActions = useTranslations('dataStorages.actions')
  const icon = NODE_TYPE_ICONS[nodeType]
  const translationKey = NODE_TYPE_TO_TRANSLATION_KEY[nodeType]
  const typeLabel = t(`nodeTypes.${translationKey}`)

  return (
    <div className="flex items-center gap-3 border-b border-border p-3">
      {/* Icon */}
      <div className="flex h-8 w-8 items-center justify-center rounded-md bg-muted text-muted-foreground">{icon}</div>

      {/* Label & Type */}
      <div className="flex flex-1 flex-col overflow-hidden">
        <span className="truncate text-sm font-medium text-foreground">{label}</span>
        {label !== typeLabel && <span className="text-xs text-muted-foreground">{typeLabel}</span>}
        {description && <span className="line-clamp-2 text-xs text-muted-foreground">{description}</span>}
      </div>

      {/* Configuration Status Badge */}
      <div
        className={`shrink-0 rounded-full px-2 py-0.5 text-xs font-medium ${
          isConfigured
            ? 'bg-green-100 text-green-800 dark:bg-green-900/30 dark:text-green-400'
            : 'bg-amber-100 text-amber-800 dark:bg-amber-900/30 dark:text-amber-400'
        }`}
      >
        {isConfigured ? t('inspector.configured') : t('inspector.notConfigured')}
      </div>

      {onEditDataStorage && (
        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <Button
              ref={menuTriggerRef}
              variant="ghost"
              size="icon"
              className="h-7 w-7 shrink-0"
              aria-label={tActions('menuLabel', { name: label })}
            >
              <MoreVertical className="h-4 w-4" />
            </Button>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="end">
            <DropdownMenuItem onSelect={onEditDataStorage}>{tActions('edit')}</DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
      )}
    </div>
  )
}
