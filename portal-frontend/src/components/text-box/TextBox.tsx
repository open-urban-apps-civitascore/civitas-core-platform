import { Info, LucideIcon, TriangleAlert } from 'lucide-react'

import { cn } from '@/lib/utils'

interface BaseTextBoxProps {
  text: string
  icon?: LucideIcon
}

export const BaseTextBox = (props: BaseTextBoxProps) => {
  const { text, icon } = props
  const Icon = icon
  return (
    <div className="flex items-center gap-2 bg-background border border-border rounded-lg px-4 py-2 text-sm font-medium">
      {Icon && <Icon className="h-4 w-4 shrink-0" />}
      <span>{text}</span>
    </div>
  )
}

export const InfoBox = ({ text }: Omit<BaseTextBoxProps, 'icon'>) => <BaseTextBox text={text} icon={Info} />

export const AlertBox = ({ text }: Omit<BaseTextBoxProps, 'icon'>) => <BaseTextBox text={text} icon={TriangleAlert} />

interface InfoBoxBlueProps {
  text: string
  className?: string
}

export const InfoBoxBlue = (props: InfoBoxBlueProps) => {
  const { text, className } = props
  return (
    <div className={cn('flex items-start gap-2 rounded-md bg-blue-50 p-3 dark:bg-blue-950/30', className)}>
      <Info className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
      <p className="text-sm text-gray-700 dark:text-gray-300">{text}</p>
    </div>
  )
}
