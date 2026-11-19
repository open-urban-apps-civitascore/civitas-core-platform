import { X } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { FieldArrayWithId, UseFormReturn, useWatch } from 'react-hook-form'

import { DISABLED_INPUT_CLASS_NAME } from '@/components/form/fields/disabledFieldClassNames'
import { Button } from '@/components/ui/button'
import { FormControl, FormField, FormItem, FormMessage } from '@/components/ui/form'
import { Input } from '@/components/ui/input'
import { HTTP_HEADER_NAME_SUGGESTIONS, HTTP_HEADER_SUGGESTIONS } from '@/const/connectors'
import { HttpApiCallsForm, HttpParameterListPath } from '@/types/httpApiCalls'

import { SuggestionInput } from './SuggestionInput'

const PARAMETER_KEYS = ['name', 'value'] as const

interface ApiCallParameterRowsProps {
  form: UseFormReturn<HttpApiCallsForm>
  name: HttpParameterListPath
  fields: FieldArrayWithId<HttpApiCallsForm, HttpParameterListPath>[]
  typeLabel: string
  isDisabled: boolean
  onRemove: (index: number) => void
  onNameChange: (editedPath: string) => void
  onValueChange?: () => void
  hasHeaderSuggestions?: boolean
}

export const ApiCallParameterRows = (props: ApiCallParameterRowsProps) => {
  const { form, name, fields, typeLabel, isDisabled, onRemove, onNameChange, onValueChange, hasHeaderSuggestions } =
    props
  const t = useTranslations('datasources.apiCallsTab.parameters')
  const parameters = useWatch({ control: form.control, name })

  // Own keys only: a header name such as "constructor" would find an inherited property.
  const valueSuggestionsFor = (headerName: string) =>
    Object.hasOwn(HTTP_HEADER_SUGGESTIONS, headerName) ? HTTP_HEADER_SUGGESTIONS[headerName] : []

  const suggestionsFor = (key: (typeof PARAMETER_KEYS)[number], index: number) =>
    key === 'name'
      ? HTTP_HEADER_NAME_SUGGESTIONS
      : valueSuggestionsFor(parameters?.[index]?.name.trim().toLowerCase() ?? '')

  const handleChange = (key: (typeof PARAMETER_KEYS)[number], path: string) => {
    if (key === 'name') onNameChange(path)
    else onValueChange?.()
  }

  const inputProps = (key: (typeof PARAMETER_KEYS)[number]) => ({
    'aria-label': `${typeLabel} ${t(key)}`,
    className: DISABLED_INPUT_CLASS_NAME,
    placeholder: isDisabled ? undefined : t(key),
    disabled: isDisabled,
  })

  return (
    <>
      {fields.map((field, index) => (
        <div key={field.id} className="grid grid-cols-[80px_1fr_1fr_36px] items-start gap-3">
          <span className="text-sm font-semibold leading-9">{typeLabel}</span>
          {PARAMETER_KEYS.map(key => (
            <FormField
              key={key}
              control={form.control}
              name={`${name}.${index}.${key}`}
              render={({ field: inputField }) => (
                <FormItem>
                  <FormControl>
                    {hasHeaderSuggestions && !isDisabled ? (
                      <SuggestionInput
                        {...inputProps(key)}
                        ref={inputField.ref}
                        name={inputField.name}
                        onBlur={inputField.onBlur}
                        value={inputField.value}
                        suggestions={suggestionsFor(key, index)}
                        onValueChange={value => {
                          inputField.onChange(value)
                          handleChange(key, inputField.name)
                        }}
                      />
                    ) : (
                      <Input
                        {...inputField}
                        {...inputProps(key)}
                        onChange={event => {
                          inputField.onChange(event)
                          handleChange(key, inputField.name)
                        }}
                      />
                    )}
                  </FormControl>
                  <FormMessage />
                </FormItem>
              )}
            />
          ))}
          {!isDisabled && (
            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label={`${typeLabel} ${t('remove')}`}
              onClick={() => onRemove(index)}
            >
              <X />
            </Button>
          )}
        </div>
      ))}
    </>
  )
}
