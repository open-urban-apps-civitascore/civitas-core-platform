import { ChevronDown } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { UseFormReturn, useWatch } from 'react-hook-form'

import { DISABLED_INPUT_CLASS_NAME } from '@/components/form/fields/disabledFieldClassNames'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import { FormControl, FormDescription, FormField, FormItem, FormLabel, FormMessage } from '@/components/ui/form'
import { Input } from '@/components/ui/input'
import { cn } from '@/lib/utils'
import { HttpApiCallsForm } from '@/types/httpApiCalls'

const ROW_CLASS_NAME = 'grid grid-cols-[220px_1fr] xl:grid-cols-[220px_calc(50%_-_220px)] items-center gap-x-4 gap-y-2'

interface ApiCallEntriesProps {
  form: UseFormReturn<HttpApiCallsForm>
  index: number
  isOpen: boolean
  isDisabled: boolean
  hasError: boolean
  onOpenChange: (isOpen: boolean) => void
}

export const ApiCallEntries = (props: ApiCallEntriesProps) => {
  const { form, index, isOpen, isDisabled, hasError, onOpenChange } = props
  const t = useTranslations('datasources.apiCallsTab')

  const entriesPathName = `configuration.apiCalls.${index}.entriesPath` as const
  const entriesPath = useWatch({ control: form.control, name: entriesPathName })
  const summary = entriesPath?.trim() ? t('entries.summaryWithPath', { path: entriesPath }) : t('entries.summaryEmpty')

  return (
    <Collapsible
      open={isOpen}
      onOpenChange={onOpenChange}
      className={cn('group/entries rounded-md border px-4 py-3', hasError && 'border-destructive')}
    >
      <CollapsibleTrigger asChild>
        <button type="button" className="flex w-full items-center gap-3 text-left">
          <span className="text-sm font-semibold uppercase tracking-wide text-primary">{t('entries.title')}</span>
          <span className="min-w-0 truncate text-sm text-muted-foreground">{summary}</span>
          <ChevronDown className="ml-auto size-4 group-data-[state=open]/entries:rotate-180" />
        </button>
      </CollapsibleTrigger>

      <CollapsibleContent className="flex flex-col gap-4 pt-4">
        <p className="text-sm text-muted-foreground">{t('entries.description')}</p>

        <FormField
          control={form.control}
          name={entriesPathName}
          render={({ field }) => (
            <FormItem className={ROW_CLASS_NAME}>
              <FormLabel>
                {t('entries.pathLabel')}{' '}
                <span className="font-normal text-muted-foreground">{t('entries.optional')}</span>
              </FormLabel>
              <FormControl>
                <Input
                  {...field}
                  className={DISABLED_INPUT_CLASS_NAME}
                  placeholder={isDisabled ? undefined : '$.data'}
                  disabled={isDisabled}
                />
              </FormControl>
              {!isDisabled && <FormDescription className="col-start-2">{t('entries.pathHint')}</FormDescription>}
              <FormMessage className="col-start-2" />
            </FormItem>
          )}
        />
      </CollapsibleContent>
    </Collapsible>
  )
}
