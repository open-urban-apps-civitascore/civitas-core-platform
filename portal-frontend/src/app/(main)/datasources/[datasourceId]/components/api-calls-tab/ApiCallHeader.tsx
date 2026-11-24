import { ChevronDown, ChevronRight } from 'lucide-react'

import { HttpMethodBadge } from '@/components/http-method-badge/HttpMethodBadge'
import { Badge } from '@/components/ui/badge'
import { HttpMethod } from '@/types/connectors'

interface ApiCallHeaderProps {
  method: HttpMethod
  name: string
  pathWithQuery: string
  dataStructureName?: string
  dataStructureVersion?: string
  isOpen: boolean
}

export const ApiCallHeader = (props: ApiCallHeaderProps) => {
  const { method, name, pathWithQuery, dataStructureName, dataStructureVersion, isOpen } = props
  const Chevron = isOpen ? ChevronDown : ChevronRight
  return (
    <span className="flex min-w-0 flex-1 items-center gap-3">
      <Chevron aria-hidden className="size-5 shrink-0 text-muted-foreground" />
      <HttpMethodBadge method={method} />
      <span className="flex min-w-0 flex-1 flex-col">
        <span className="text-sm font-medium">{name}</span>
        <span className="truncate font-mono text-xs text-muted-foreground">{pathWithQuery}</span>
      </span>
      {dataStructureName && (
        <Badge variant="secondary" className="font-mono">
          {dataStructureVersion ? `${dataStructureName} ${dataStructureVersion}` : dataStructureName}
        </Badge>
      )}
    </span>
  )
}
