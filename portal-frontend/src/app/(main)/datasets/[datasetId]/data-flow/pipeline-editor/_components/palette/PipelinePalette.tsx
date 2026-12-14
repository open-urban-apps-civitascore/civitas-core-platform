'use client'

/**
 * PipelinePalette Component
 *
 * Left sidebar containing categorized draggable node items.
 * Categories and items are DERIVED from the node registry — adding a node type only
 * requires a new registry entry, not edits here.
 *
 */

import { useParams } from 'next/navigation'
import { useTranslations } from 'next-intl'
import { useMemo, useRef, useState } from 'react'

import { CreateDataStorageMenu } from '@/app/(main)/datasets/[datasetId]/components/data-storage/CreateDataStorageMenu'
import { PaletteCategory } from '@/components/node-editor/palette/PaletteCategory'
import { PaletteItem } from '@/components/node-editor/palette/PaletteItem'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { usePlatformFeatures } from '@/hooks/use-platform-features'

import { PIPELINE_NODE_DEFS, type PipelineNodeDef } from '../../_config/nodeRegistry'
import { NODE_CATEGORIES, NODE_CATEGORY_ORDER, type NodeCategory } from '../../_constants/nodeCategories'
import { LAYOUT_DIMENSIONS } from '../../_constants/pipelineStyles'
import { useActivePipeline } from '../../_hooks/use-active-pipeline'
import { useDatasetStorages } from '../../_hooks/use-dataset-storages'
import { useReadOnly } from '../../_hooks/use-pipeline-read-only'

// ============================================================================
// Derived data
// ============================================================================

// Group registry node defs by category, preserving the configured category order.
// Nodes that need a platform feature are offered only when the feature is on.
const paletteCategories = (isNgsiLdEnabled: boolean) => {
  const byCategory = new Map<NodeCategory, PipelineNodeDef[]>()
  for (const def of PIPELINE_NODE_DEFS) {
    if (def.requiresFeature === 'ngsiLd' && !isNgsiLdEnabled) continue
    const list = byCategory.get(def.category) ?? []
    list.push(def)
    byCategory.set(def.category, list)
  }
  return NODE_CATEGORY_ORDER.filter(id => byCategory.has(id)).map(id => ({
    id,
    defs: byCategory.get(id) ?? [],
  }))
}

// ============================================================================
// Props
// ============================================================================

interface PipelinePaletteProps {
  className?: string
}

// ============================================================================
// Component
// ============================================================================

/**
 * Pipeline palette component.
 * Contains all draggable node types organized by category.
 *
 */
export const PipelinePalette: React.FC<PipelinePaletteProps> = ({ className = '' }) => {
  const t = useTranslations('pipelineEditor')
  const { datasetId } = useParams<{ datasetId: string }>()
  const { isReadOnly } = useReadOnly()
  const { isNgsiLdEnabled } = usePlatformFeatures()
  const { canEditDataStorages } = useDatasetPermissionsById(datasetId)
  const { pipeline, addStorageNodeAtCentre } = useActivePipeline()
  const { dataSinks, activeDataSinkOfType, isLoaded } = useDatasetStorages()
  const titleRef = useRef<HTMLHeadingElement>(null)
  const canCreateStorage = !isReadOnly && canEditDataStorages && isLoaded && !!pipeline
  const categories = useMemo(() => paletteCategories(isNgsiLdEnabled), [isNgsiLdEnabled])

  // Track expanded state for each category (all expanded by default)
  const [expandedCategories, setExpandedCategories] = useState<Record<string, boolean>>(() =>
    Object.fromEntries(categories.map(c => [c.id, true])),
  )

  const toggleCategory = (categoryId: string) => {
    setExpandedCategories(prev => ({
      ...prev,
      [categoryId]: !prev[categoryId],
    }))
  }

  return (
    <div
      className={`flex h-full flex-shrink-0 flex-col overflow-hidden bg-background ${className}`}
      style={{ width: LAYOUT_DIMENSIONS.paletteWidth }}
    >
      {/* Palette Header */}
      <div className="border-b border-border px-3 py-2">
        <h3 ref={titleRef} tabIndex={-1} className="text-sm font-medium text-foreground outline-none">
          {t('palette.title')}
        </h3>
      </div>

      {/* Categories */}
      <div className="flex-1 overflow-y-auto">
        {categories.map(category => {
          // A sink node is offered only while an active Data storage of its type exists; its label is
          // the storage name and its description is the storage type name.
          const items = category.defs
            .map(def => {
              const storage = def.dataSinkType ? activeDataSinkOfType(def.dataSinkType) : undefined
              if (def.dataSinkType && !storage) return null
              return {
                def,
                label: storage ? storage.name : t(`paletteItems.${def.paletteKey}`),
                description: def.dataSinkType
                  ? t(`paletteItems.${def.paletteKey}`)
                  : t(`paletteItems.${def.paletteKey}Desc` as Parameters<typeof t>[0]),
              }
            })
            .filter((item): item is { def: PipelineNodeDef; label: string; description: string } => item !== null)
          const isStorageCategory = category.id === NODE_CATEGORIES.STORAGE
          if (items.length === 0 && !isStorageCategory) return null
          return (
            <PaletteCategory
              key={category.id}
              isCollapsible
              label={t(`categories.${category.id}`)}
              isExpanded={expandedCategories[category.id] ?? true}
              onToggle={() => toggleCategory(category.id)}
            >
              <div className="space-y-1">
                {isStorageCategory && canCreateStorage && (
                  <CreateDataStorageMenu
                    datasetId={datasetId}
                    dataSinks={dataSinks}
                    fallbackFocusRef={titleRef}
                    onCreated={dataSink => addStorageNodeAtCentre(dataSink.dataSinkType)}
                    variant="palette"
                  />
                )}
                {items.map(({ def, label, description }) => (
                  <PaletteItem
                    key={def.type}
                    type={def.type}
                    label={label}
                    icon={def.icon}
                    description={description}
                    isDisabled={isReadOnly}
                  />
                ))}
              </div>
            </PaletteCategory>
          )
        })}
      </div>
    </div>
  )
}
