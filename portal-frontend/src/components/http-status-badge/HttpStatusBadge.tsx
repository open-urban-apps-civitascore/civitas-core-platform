import { Badge } from '@/components/ui/badge'
import { cn } from '@/lib/utils'

const HTTP_SUCCESS_MAX = 299

interface HttpStatusBadgeProps {
  status: number
}

// The status code stays in the badge, so the colour of the dot never carries the meaning alone.
export const HttpStatusBadge = (props: HttpStatusBadgeProps) => {
  const { status } = props
  const isSuccess = status <= HTTP_SUCCESS_MAX
  return (
    <Badge variant="outline" className="gap-1.5 rounded-sm font-mono">
      <span aria-hidden className={cn('size-2 rounded-full', isSuccess ? 'bg-green-600' : 'bg-destructive')} />
      {status}
    </Badge>
  )
}
