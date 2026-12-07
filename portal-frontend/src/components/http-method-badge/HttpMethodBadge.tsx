import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'
import { HttpMethod } from '@/types/connectors'

const METHOD_CLASS_NAMES: Record<HttpMethod, string> = {
  GET: 'border-method-get-border bg-method-get text-method-get-foreground',
  POST: 'border-method-post-border bg-method-post text-method-post-foreground',
  PUT: 'border-method-put-border bg-method-put text-method-put-foreground',
  PATCH: 'border-method-patch-border bg-method-patch text-method-patch-foreground',
  DELETE: 'border-method-delete-border bg-method-delete text-method-delete-foreground',
}

interface HttpMethodBadgeProps {
  method: HttpMethod
}

// The method name stays in the badge, so the colour never carries the meaning alone.
export const HttpMethodBadge = (props: HttpMethodBadgeProps) => {
  const { method } = props
  return (
    <Badge variant="outline" className={cn('min-w-16 rounded-sm font-mono', METHOD_CLASS_NAMES[method])}>
      {method}
    </Badge>
  )
}
