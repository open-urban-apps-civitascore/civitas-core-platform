'use client'

import { ArrowRight } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { useActiveDiagram } from '../../hooks/use-active-diagram'
import { getOutgoingRelationships } from '../../services/diagramService'

interface OutgoingRelationshipsProps {
  nodeId: string
}

export const OutgoingRelationships = (props: OutgoingRelationshipsProps) => {
  const { nodeId } = props
  const { diagram } = useActiveDiagram()
  const t = useTranslations('datastructureEditor.inspector.relationships')
  const relationships = getOutgoingRelationships(diagram, nodeId)

  return (
    <section className="flex flex-col gap-3">
      <h5 className="text-sm font-semibold">{t('title', { count: relationships.length })}</h5>

      {relationships.length === 0 ? (
        <p className="text-xs text-muted-foreground">{t('none')}</p>
      ) : (
        <ul className="flex flex-col gap-2">
          {relationships.map(relationship => (
            <li key={relationship.edgeId} className="flex items-center gap-2 rounded-md border px-3 py-2 text-xs">
              {/* Without a role, the property is named after the target. */}
              <span className="min-w-0 truncate font-mono font-medium">
                {relationship.role ?? relationship.targetName}
              </span>
              <ArrowRight className="ml-auto size-3.5 shrink-0 text-muted-foreground" aria-hidden="true" />
              <span className="min-w-0 truncate text-muted-foreground">{relationship.targetName}</span>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
