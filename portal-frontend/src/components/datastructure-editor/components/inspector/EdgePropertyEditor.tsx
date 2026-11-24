'use client'

import { ArrowLeftRight, ArrowRight, Trash2 } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ChangeEvent, useCallback } from 'react'
import { toast } from 'sonner'

import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { cn } from '@/lib/utils'

import { MULTIPLICITY_VALUES } from '../../constants/attributeTypes'
import { RELATIONSHIP_PALETTE_ITEMS } from '../../constants/paletteItems'
import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { useReadOnly } from '../../hooks/use-read-only'
import { classifyStructuralEdge } from '../../services/containment'
import { canReverseEdge, findNodeById, isRelationshipAllowedBetween } from '../../services/diagramService'
import type { DatastructureEdge } from '../../types/diagram'
import type { RelationshipType } from '../../types/elements'

// The supported relationship scope, so retyping an edge can never leave it.
const RELATIONSHIP_TYPES = RELATIONSHIP_PALETTE_ITEMS.map(item => item.type)

// Radix Select has no empty value.
const NO_CARDINALITY = 'none'
const CARDINALITIES = MULTIPLICITY_VALUES.filter(value => value !== '')
// A class that contains itself may only do so optionally.
const SELF_COMPOSITION_CARDINALITIES = ['0..1', '*']

interface EdgePropertyEditorProps {
  edge: DatastructureEdge
  /** Off until navigability is supported end to end. */
  isNavigationVisible?: boolean
}

export const EdgePropertyEditor: React.FC<EdgePropertyEditorProps> = ({ edge, isNavigationVisible = false }) => {
  const { diagram, updateEdge, reverseEdge, deleteEdges, newEdgeId, clearNewEdgeId } = useActiveDiagram()
  const { isReadOnly } = useReadOnly()
  const t = useTranslations('datastructureEditor.inspector.relation')

  const relationship = edge.data.relationship
  const isNewEdge = edge.id === newEdgeId
  const isInheritance = relationship.type === 'inheritance'
  const typeId = `relation-type-${edge.id}`
  const cardinalityId = `relation-cardinality-${edge.id}`
  const roleId = `relation-role-${edge.id}`

  const nameOf = (nodeId: string) => findNodeById(diagram, nodeId)?.data.element.name ?? nodeId

  // From the specialization to its base, or from the whole to its part.
  const containment = classifyStructuralEdge(relationship)
  const from = containment ? containment.containerId : edge.source
  const to = containment ? containment.partId : edge.target
  const fromName = nameOf(from)
  const toName = nameOf(to)

  // The current type is kept even when disallowed, so a legacy edge does not read as another type.
  const sourceType = findNodeById(diagram, edge.source)?.data.element.type
  const targetType = findNodeById(diagram, edge.target)?.data.element.type
  const isSelfRelation = edge.source === edge.target
  const isTypeAllowed = (type: RelationshipType) =>
    (!isSelfRelation || type === 'composition') &&
    !!sourceType &&
    !!targetType &&
    isRelationshipAllowedBetween(sourceType, targetType, type)
  const typeOptions =
    sourceType && targetType
      ? RELATIONSHIP_TYPES.filter(type => type === relationship.type || isTypeAllowed(type))
      : RELATIONSHIP_TYPES
  const isReversible = canReverseEdge(diagram, edge)
  // An imported cardinality such as 2..* stays selectable.
  const storedCardinality = relationship.sourceMultiplicity
  const offeredCardinalities = isSelfRelation ? SELF_COMPOSITION_CARDINALITIES : CARDINALITIES
  const cardinalities =
    storedCardinality && !offeredCardinalities.includes(storedCardinality)
      ? [...offeredCardinalities, storedCardinality]
      : offeredCardinalities

  const handleTypeChange = useCallback(
    (type: string) => updateEdge(edge.id, { type: type as RelationshipType }),
    [edge.id, updateEdge],
  )

  const handleTypeOpenChange = useCallback(
    (isOpen: boolean) => {
      if (!isOpen && isNewEdge) clearNewEdgeId()
    },
    [isNewEdge, clearNewEdgeId],
  )

  const handleSourceMultiplicityChange = useCallback(
    (value: string) => updateEdge(edge.id, { sourceMultiplicity: value === NO_CARDINALITY ? undefined : value }),
    [edge.id, updateEdge],
  )

  const handleSourceRoleChange = useCallback(
    (event: ChangeEvent<HTMLInputElement>) => updateEdge(edge.id, { sourceRole: event.target.value || undefined }),
    [edge.id, updateEdge],
  )

  const handleNavigableChange = useCallback(
    (event: ChangeEvent<HTMLInputElement>) => updateEdge(edge.id, { isNavigable: event.target.checked }),
    [edge.id, updateEdge],
  )

  const handleBidirectionalChange = useCallback(
    (event: ChangeEvent<HTMLInputElement>) => updateEdge(edge.id, { isBidirectional: event.target.checked }),
    [edge.id, updateEdge],
  )

  const handleSwap = useCallback(() => reverseEdge(edge.id), [edge.id, reverseEdge])

  const handleDelete = () => {
    deleteEdges([edge.id])
    toast.success(t('deleted'))
  }

  const swapButton = (
    <Button
      type="button"
      variant="outline"
      size="icon"
      onClick={handleSwap}
      disabled={isReadOnly || !isReversible}
      aria-label={t('swap')}
    >
      <ArrowLeftRight className="size-4" />
    </Button>
  )

  return (
    <div className="flex flex-col gap-6">
      <section className="flex flex-col gap-4">
        <h4 className="text-sm font-semibold">{t('title')}</h4>

        <div className="flex flex-col gap-1.5">
          <Label htmlFor={typeId} className="gap-0">
            {t('type')}
            {!isReadOnly && <span className="ml-1 text-red-500">*</span>}
          </Label>
          <Select
            value={relationship.type}
            onValueChange={handleTypeChange}
            defaultOpen={isNewEdge}
            onOpenChange={handleTypeOpenChange}
            disabled={isReadOnly}
          >
            <SelectTrigger
              id={typeId}
              className={cn('w-full', isNewEdge && 'border-primary ring-[3px] ring-primary/20')}
            >
              <SelectValue />
            </SelectTrigger>
            <SelectContent className={cn(isNewEdge && 'border-primary ring-[3px] ring-primary/20')}>
              {typeOptions.map(type => (
                <SelectItem key={type} value={type}>
                  {t(`types.${type}`)}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
        </div>

        <div className="flex flex-col gap-1.5">
          <span className="text-sm font-medium">{t('direction')}</span>
          <div className="flex items-center gap-3">
            <div className="flex min-w-0 flex-1 items-end gap-3 text-sm">
              <div className="flex min-w-0 flex-col">
                <span className="text-xs text-muted-foreground">
                  {isInheritance ? t('specialization') : t('whole')}
                </span>
                <span className="truncate" data-testid="relationFrom">
                  {fromName}
                </span>
              </div>
              <ArrowRight className="mb-0.5 size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
              <div className="flex min-w-0 flex-col">
                <span className="text-xs text-muted-foreground">{isInheritance ? t('base') : t('part')}</span>
                <span className="truncate" data-testid="relationTo">
                  {toName}
                </span>
              </div>
            </div>
            <Tooltip>
              <TooltipTrigger asChild>
                {/* A disabled button gets no pointer events. */}
                {isReversible ? swapButton : <span tabIndex={0}>{swapButton}</span>}
              </TooltipTrigger>
              <TooltipContent>{isReversible ? t('swap') : t('swapNotAllowed')}</TooltipContent>
            </Tooltip>
          </div>
          <p className="text-xs text-muted-foreground">
            {isInheritance
              ? t('inheritsFrom', { source: fromName, target: toName })
              : t('contains', { source: fromName, target: toName })}
          </p>
        </div>

        {isInheritance && <p className="text-xs text-muted-foreground">{t('inheritanceHint')}</p>}
      </section>

      {!isInheritance && (
        <section className="flex flex-col gap-3">
          <h5 className="text-sm font-semibold">{t('partSection')}</h5>
          {/* The end of the part. */}
          <div className="grid grid-cols-2 gap-3">
            <div className="flex flex-col gap-1.5">
              <Label htmlFor={cardinalityId}>{t('cardinality')}</Label>
              <Select
                value={relationship.sourceMultiplicity || NO_CARDINALITY}
                onValueChange={handleSourceMultiplicityChange}
                disabled={isReadOnly}
              >
                <SelectTrigger id={cardinalityId} className="w-full">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  {!isSelfRelation && <SelectItem value={NO_CARDINALITY}>{t('noCardinality')}</SelectItem>}
                  {cardinalities.map(value => (
                    <SelectItem key={value} value={value}>
                      {value}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor={roleId}>{t('role')}</Label>
              <Input
                id={roleId}
                value={relationship.sourceRole || ''}
                onChange={handleSourceRoleChange}
                placeholder={t('optional')}
                disabled={isReadOnly}
              />
            </div>
          </div>
          <p className="text-xs text-muted-foreground">{t('roleHint')}</p>
        </section>
      )}

      {isNavigationVisible && (
        <section className="flex flex-col gap-2 text-sm">
          <label className="flex items-center gap-2">
            <input
              type="checkbox"
              checked={relationship.isNavigable || false}
              onChange={handleNavigableChange}
              disabled={isReadOnly}
            />
            Navigable relationship
          </label>
          <label className="flex items-center gap-2">
            <input
              type="checkbox"
              checked={relationship.isBidirectional || false}
              onChange={handleBidirectionalChange}
              disabled={isReadOnly}
            />
            Bidirectional navigation
          </label>
        </section>
      )}

      <Button
        type="button"
        variant="outline"
        size="sm"
        className="self-start text-destructive hover:text-destructive"
        onClick={handleDelete}
        disabled={isReadOnly}
      >
        <Trash2 className="size-4" />
        {t('delete')}
      </Button>
    </div>
  )
}
