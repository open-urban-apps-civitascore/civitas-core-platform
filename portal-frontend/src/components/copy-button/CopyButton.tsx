'use client'

import { Copy } from 'lucide-react'
import { ComponentProps, MouseEvent } from 'react'

import { Button } from '@/components/ui/button'
import { useCopyToClipboard } from '@/hooks/use-copy-to-clipboard'
import { cn } from '@/lib/utils'

interface CopyButtonProps extends Omit<ComponentProps<typeof Button>, 'children' | 'aria-label'> {
  text: string | (() => string)
  successMessage: string
  ariaLabel: string
}

export const CopyButton = ({ text, successMessage, ariaLabel, onClick, className, ...props }: CopyButtonProps) => {
  const copyToClipboard = useCopyToClipboard()

  const handleClick = (e: MouseEvent<HTMLButtonElement>) => {
    onClick?.(e)
    copyToClipboard(typeof text === 'function' ? text() : text, successMessage)
  }

  return (
    <Button
      type="button"
      variant="ghost"
      size="icon"
      {...props}
      onClick={handleClick}
      className={cn('h-8 w-8 shrink-0 text-muted-foreground hover:text-foreground', className)}
      aria-label={ariaLabel}
    >
      <Copy className="h-4 w-4" />
    </Button>
  )
}
