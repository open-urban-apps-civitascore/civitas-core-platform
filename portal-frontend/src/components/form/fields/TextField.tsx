import { DetailedHTMLProps, HTMLAttributes, useMemo } from 'react'
import { FieldValues, Path, UseFormReturn } from 'react-hook-form'

import { isDelayedErrorShown } from '@/components/form/delayedErrors'
import { FormControl, FormDescription, FormField, FormItem, FormLabel, FormMessage } from '@/components/ui/form'
import { Input } from '@/components/ui/input'
import { useIsMobile } from '@/hooks/use-mobile'
import { cn } from '@/lib/utils'
import { InputPropsWithoutForm } from '@/types/common'

import { DISABLED_INPUT_CLASS_NAME } from './disabledFieldClassNames'

interface TextFieldProps<T extends FieldValues> extends InputPropsWithoutForm {
  form: UseFormReturn<T>
  name: Path<T>
  placeholder?: string
  shouldShowPlaceholderWhenDisabled?: boolean
  label: string
  hint?: string
  isHintBelowInput?: boolean
  // eslint-disable-next-line react/boolean-prop-naming
  required?: boolean
  formItemProps?: DetailedHTMLProps<HTMLAttributes<HTMLDivElement>, HTMLDivElement>
  shouldShowErrors?: boolean
  manualError?: string
  maxLength?: number
  hasCharacterCount?: boolean
  normalize?: (value: string) => string
  onValueChange?: (value: string) => void
  inputClassName?: string
  shouldDelayErrorsUntilBlur?: boolean
}

export const TextField = <T extends FieldValues>(props: TextFieldProps<T>) => {
  const {
    form,
    name,
    placeholder,
    shouldShowPlaceholderWhenDisabled = false,
    label,
    hint,
    isHintBelowInput = false,
    required = false,
    formItemProps,
    disabled,
    shouldShowErrors = true,
    manualError,
    type,
    maxLength,
    hasCharacterCount,
    autoComplete,
    inputMode,
    normalize,
    onValueChange,
    inputClassName,
    shouldDelayErrorsUntilBlur = false,
  } = props
  const isMobile = useIsMobile()
  const fieldValue = form.watch(name)
  const characterCount = useMemo(() => (fieldValue as string)?.length || 0, [fieldValue])
  const isHintShown = !!hint && !disabled
  const isErrorHidden = (isTouched: boolean, errorType?: string) =>
    !isDelayedErrorShown({ isDelayed: shouldDelayErrorsUntilBlur, isTouched, errorType })
  const renderFormLabel = (isFieldErrorHidden: boolean) => (
    <FormLabel {...(isFieldErrorHidden && { 'data-error': false })}>
      {label}
      {required && <span className="text-red-500 ml-1">*</span>}
    </FormLabel>
  )
  return (
    <FormField
      control={form.control}
      name={name}
      render={({ field, fieldState }) => {
        const isFieldErrorHidden = isErrorHidden(fieldState.isTouched, fieldState.error?.type)
        return (
          <FormItem
            className={cn(
              isMobile ? 'grid gap-4' : 'grid grid-cols-[minmax(0,270px)_minmax(0,384px)]',
              formItemProps?.className,
            )}
          >
            {isHintShown && !isHintBelowInput ? (
              <div>
                {renderFormLabel(isFieldErrorHidden)}
                <FormDescription data-testid={`${name}Hint`} className="mt-1">
                  {hint}
                </FormDescription>
              </div>
            ) : (
              renderFormLabel(isFieldErrorHidden)
            )}
            <div>
              <FormControl>
                <Input
                  data-testid={`${name}TextField`}
                  data-test-element="formField"
                  type={type}
                  inputMode={inputMode}
                  autoComplete={autoComplete ?? (type === 'password' ? 'new-password' : undefined)}
                  className={cn(DISABLED_INPUT_CLASS_NAME, inputClassName)}
                  placeholder={disabled && !shouldShowPlaceholderWhenDisabled ? undefined : placeholder}
                  maxLength={maxLength}
                  {...field}
                  onChange={event => {
                    field.onChange(event)
                    onValueChange?.(event.target.value)
                  }}
                  onBlur={() => {
                    if (normalize && typeof field.value === 'string') {
                      const normalized = normalize(field.value)
                      if (normalized !== field.value) field.onChange(normalized)
                    }
                    field.onBlur()
                  }}
                  disabled={disabled}
                  aria-invalid={!!manualError || (!!fieldState.error && !isFieldErrorHidden)}
                />
              </FormControl>
              <div className="flex justify-between">
                <div>
                  {shouldShowErrors && !isFieldErrorHidden && (
                    <FormMessage data-testid={`${name}FormMessage`} className="mt-2" />
                  )}
                  {manualError && (
                    <FormMessage data-testid={`${name}ManualFormMessage`} className="mt-2">
                      {manualError}
                    </FormMessage>
                  )}
                  {isHintShown && isHintBelowInput && (
                    <FormDescription data-testid={`${name}Hint`} className="mt-2">
                      {hint}
                    </FormDescription>
                  )}
                </div>
                {hasCharacterCount && maxLength && !disabled && (
                  <span className="text-sm text-muted-foreground ml-auto mt-2">
                    {characterCount}/{maxLength}
                  </span>
                )}
              </div>
            </div>
          </FormItem>
        )
      }}
    />
  )
}
