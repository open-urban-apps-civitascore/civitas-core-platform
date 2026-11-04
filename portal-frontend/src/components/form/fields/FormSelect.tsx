import { SelectTriggerProps } from '@radix-ui/react-select'
import { Check } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { DetailedHTMLProps, HTMLAttributes } from 'react'
import { FieldValues, Path, UseFormReturn } from 'react-hook-form'

import { FormControl, FormField, FormItem, FormLabel, FormMessage } from '@/components/ui/form'
import { Select as ShadcnSelect, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { useIsMobile } from '@/hooks/use-mobile'
import { cn } from '@/lib/utils'
import { SelectOption } from '@/types/common'

import { DISABLED_INPUT_CLASS_NAME } from './disabledFieldClassNames'

export interface AccessibleSelectProps<T extends FieldValues> {
  id: string
  label: string
  placeholder?: string
  options: SelectOption[]
  form: UseFormReturn<T>
  name: Path<T>
  // eslint-disable-next-line react/boolean-prop-naming
  required?: boolean
  // eslint-disable-next-line react/boolean-prop-naming
  disabled?: boolean
  hasPlaceholderWhenDisabled?: boolean
  isPlaceholderDisabled?: boolean
  selectTriggerProps?: SelectTriggerProps
  onChange?: (value: string) => void
  formItemProps?: DetailedHTMLProps<HTMLAttributes<HTMLDivElement>, HTMLDivElement>
}

export const FormSelect = <T extends FieldValues>(props: AccessibleSelectProps<T>) => {
  const {
    id,
    label,
    placeholder,
    options,
    form,
    name,
    required = false,
    disabled = false,
    hasPlaceholderWhenDisabled = false,
    isPlaceholderDisabled = false,
    selectTriggerProps,
    onChange,
    formItemProps,
  } = props

  const t = useTranslations('common')
  const isMobile = useIsMobile()

  return (
    <FormField
      control={form.control}
      name={name}
      rules={{ required: required ? t('errors.required') : false }}
      render={({ field }) => {
        return (
          <FormItem
            className={cn(
              isMobile ? 'grid gap-4' : 'grid grid-cols-[minmax(0,270px)_minmax(0,384px)]',
              formItemProps?.className,
            )}
          >
            <FormLabel htmlFor={id}>
              {label}
              {required && <span className="text-red-500 ml-1">*</span>}
            </FormLabel>

            <ShadcnSelect
              key={field.value ?? 'empty'}
              value={field.value ?? ''}
              onValueChange={onChange ?? field.onChange}
            >
              <FormControl>
                <SelectTrigger
                  id={id}
                  data-testid={`${name}SelectTrigger`}
                  data-test-element="formField"
                  aria-label={label}
                  className={cn(
                    'w-full',
                    DISABLED_INPUT_CLASS_NAME,
                    'disabled:pointer-events-none',
                    selectTriggerProps?.className,
                  )}
                  disabled={disabled}
                >
                  <SelectValue placeholder={disabled && !hasPlaceholderWhenDisabled ? undefined : placeholder} />
                </SelectTrigger>
              </FormControl>
              <SelectContent data-testid={`${name}SelectContent`}>
                {placeholder && (
                  <SelectItem
                    data-testid={`${name}SelectItemPlaceholder`}
                    value="none"
                    disabled={required || isPlaceholderDisabled}
                  >
                    {placeholder}
                  </SelectItem>
                )}

                {options.map((option, index) => (
                  <SelectItem data-testid={`${name}SelectItem${index}`} key={option.value} value={option.value}>
                    <span>{option.label}</span>
                    <Check className="ml-auto h-4 w-4 opacity-0 group-data-[state=checked]:opacity-100" />
                  </SelectItem>
                ))}
              </SelectContent>
            </ShadcnSelect>
            <FormMessage />
          </FormItem>
        )
      }}
    />
  )
}
