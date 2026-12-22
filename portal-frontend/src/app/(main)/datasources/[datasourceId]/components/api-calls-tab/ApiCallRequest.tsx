import { ChevronDown, Copy } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useFieldArray, UseFormReturn, useFormState, useWatch } from 'react-hook-form'

import { FormTextArea } from '@/components/form/fields/FormTextArea'
import { TextField } from '@/components/form/fields/TextField'
import { HttpMethodBadge } from '@/components/http-method-badge/HttpMethodBadge'
import { Button } from '@/components/ui/button'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import { FormControl, FormField, FormItem, FormMessage } from '@/components/ui/form'
import { InputGroup, InputGroupAddon, InputGroupButton, InputGroupInput } from '@/components/ui/input-group'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { HTTP_BODY_METHODS, HTTP_METHODS } from '@/const/connectors'
import { useCopyToClipboard } from '@/hooks/use-copy-to-clipboard'
import { cn } from '@/lib/utils'
import { HttpMethod } from '@/types/connectors'
import { getParameterNameCollisionPaths, HttpApiCallsForm } from '@/types/httpApiCalls'
import { buildApiCallUrl } from '@/utils/connectors'
import { triggerKeepingServerErrors } from '@/utils/form'

import { ApiCallParameterRows } from './ApiCallParameterRows'

const EMPTY_PARAMETER = { name: '', value: '' }

interface ApiCallRequestProps {
  form: UseFormReturn<HttpApiCallsForm>
  index: number
  isOpen: boolean
  isDisabled: boolean
  hasError: boolean
  onOpenChange: (isOpen: boolean) => void
}

export const ApiCallRequest = (props: ApiCallRequestProps) => {
  const { form, index, isOpen, isDisabled, hasError, onOpenChange } = props
  const t = useTranslations('datasources.apiCallsTab')
  const copyToClipboard = useCopyToClipboard()

  const apiCallPath = `configuration.apiCalls.${index}` as const
  const apiCall = useWatch({ control: form.control, name: apiCallPath })
  const baseUrl = useWatch({ control: form.control, name: 'configuration.baseUrl' })
  const queryParameters = useFieldArray({ control: form.control, name: `${apiCallPath}.queryParameters` })
  const headers = useFieldArray({ control: form.control, name: `${apiCallPath}.headers` })

  const bodyPath = `${apiCallPath}.body` as const
  const bodyFormState = useFormState({ control: form.control, name: bodyPath })

  const hasParameters = queryParameters.fields.length > 0 || headers.fields.length > 0
  const method = apiCall?.method ?? HTTP_METHODS.GET
  const hasBody = HTTP_BODY_METHODS.includes(method)
  // The body error already names the missing header.
  const isContentTypeMissing =
    hasBody &&
    !form.getFieldState(bodyPath, bodyFormState).error &&
    !!apiCall?.body?.trim() &&
    !apiCall.headers.some(header => header.name.trim().toLowerCase() === 'content-type' && header.value.trim())

  const revalidateParameterNameCollisions = (editedPath?: string) =>
    triggerKeepingServerErrors(form, [...getParameterNameCollisionPaths(index)], editedPath ? [editedPath] : [])

  // The body's Content-Type error depends on the headers, so a header change checks an existing body error again.
  const revalidateBody = () => {
    if (form.getFieldState(bodyPath).error) void triggerKeepingServerErrors(form, bodyPath, [bodyPath])
  }

  // The body check restores the server errors present at its start, so the name check must finish first or its stale error comes back.
  const handleHeaderChange = async (editedPath?: string) => {
    await revalidateParameterNameCollisions(editedPath)
    revalidateBody()
  }

  const handleQueryParameterRemove = (parameterIndex: number) => {
    queryParameters.remove(parameterIndex)
    void revalidateParameterNameCollisions()
  }

  const handleHeaderRemove = (parameterIndex: number) => {
    headers.remove(parameterIndex)
    void handleHeaderChange()
  }

  // A switch back to a method with a body checks the kept body, because saving marks no field.
  const handleMethodChange = (newMethod: HttpMethod) => {
    form.setValue(`${apiCallPath}.method`, newMethod, { shouldDirty: true })
    if (HTTP_BODY_METHODS.includes(newMethod)) void triggerKeepingServerErrors(form, bodyPath, [bodyPath])
    else form.clearErrors(bodyPath)
  }

  const handleCopyUrl = () =>
    copyToClipboard(
      buildApiCallUrl(baseUrl ?? '', apiCall?.path ?? '', apiCall?.queryParameters ?? []),
      t('copySuccess'),
    )

  return (
    <Collapsible
      open={isOpen}
      onOpenChange={onOpenChange}
      className={cn('group/request rounded-md border px-4 py-3', hasError && 'border-destructive')}
    >
      <CollapsibleTrigger asChild>
        <button type="button" className="flex w-full items-center justify-between text-left">
          <span className="text-sm font-semibold uppercase tracking-wide text-primary">{t('request.title')}</span>
          <ChevronDown className="size-4 group-data-[state=open]/request:rotate-180" />
        </button>
      </CollapsibleTrigger>

      <CollapsibleContent className="flex flex-col gap-4 pt-4">
        <div className="flex flex-col gap-2 mb-2">
          <p className="font-semibold">
            {t('request.question')}
            <span className="text-red-500 ml-1">*</span>
          </p>
          <p className="text-sm text-muted-foreground">{t('path.hint')}</p>
        </div>

        <FormField
          control={form.control}
          name={`${apiCallPath}.path`}
          render={({ field }) => (
            <FormItem>
              <InputGroup className={cn('h-12', isDisabled && 'border-transparent shadow-none')}>
                <Select value={method} onValueChange={handleMethodChange} disabled={isDisabled}>
                  <SelectTrigger
                    aria-label={t('method.label')}
                    disabled={isDisabled}
                    className={cn(
                      'rounded-r-none border-0 shadow-none disabled:opacity-100 data-[size=default]:h-full',
                      isDisabled ? 'bg-transparent pr-0' : 'bg-muted',
                    )}
                  >
                    <SelectValue>
                      <HttpMethodBadge method={method} />
                    </SelectValue>
                  </SelectTrigger>
                  <SelectContent>
                    {Object.values(HTTP_METHODS).map(option => (
                      <SelectItem key={option} value={option}>
                        <HttpMethodBadge method={option} />
                      </SelectItem>
                    ))}
                  </SelectContent>
                </Select>
                <FormControl>
                  <InputGroupInput
                    {...field}
                    aria-label={t('path.label')}
                    className="h-full font-mono disabled:opacity-100"
                    placeholder={isDisabled ? undefined : '/stations'}
                    disabled={isDisabled}
                  />
                </FormControl>
                <InputGroupAddon align="inline-end">
                  <Tooltip>
                    <TooltipTrigger asChild>
                      <InputGroupButton
                        size="icon-sm"
                        aria-label={t('copyUrl')}
                        className="text-muted-foreground"
                        onClick={handleCopyUrl}
                      >
                        <Copy />
                      </InputGroupButton>
                    </TooltipTrigger>
                    <TooltipContent>{t('copyUrl')}</TooltipContent>
                  </Tooltip>
                </InputGroupAddon>
              </InputGroup>
              <FormMessage />
            </FormItem>
          )}
        />

        <TextField
          form={form}
          name={`${apiCallPath}.name`}
          label={t('name.label')}
          placeholder={t('name.placeholder')}
          required
          disabled={isDisabled}
          formItemProps={{ className: 'flex flex-col gap-2 pt-2' }}
          inputClassName="h-12 disabled:h-12"
        />

        {hasParameters && (
          <div className="flex flex-col gap-3">
            <ApiCallParameterRows
              form={form}
              name={`${apiCallPath}.queryParameters`}
              fields={queryParameters.fields}
              typeLabel={t('parameters.query')}
              isDisabled={isDisabled}
              onRemove={handleQueryParameterRemove}
              onNameChange={revalidateParameterNameCollisions}
            />
            <ApiCallParameterRows
              form={form}
              name={`${apiCallPath}.headers`}
              fields={headers.fields}
              typeLabel={t('parameters.header')}
              isDisabled={isDisabled}
              onRemove={handleHeaderRemove}
              onNameChange={handleHeaderChange}
              onValueChange={revalidateBody}
              hasHeaderSuggestions
            />
          </div>
        )}

        {!isDisabled && (
          <div className="flex gap-4">
            <Button
              type="button"
              variant="link"
              className="px-0"
              onClick={() => queryParameters.append(EMPTY_PARAMETER)}
            >
              {t('parameters.addQuery')}
            </Button>
            <Button type="button" variant="link" className="px-0" onClick={() => headers.append(EMPTY_PARAMETER)}>
              {t('parameters.addHeader')}
            </Button>
          </div>
        )}

        {hasBody && (
          <FormTextArea
            form={form}
            name={bodyPath}
            label={t('body.label')}
            hint={t('body.hint')}
            placeholder='{"status": "active"}'
            disabled={isDisabled}
            formItemProps={{ className: 'flex flex-col gap-2 pt-2' }}
            className="min-h-32 font-mono text-sm"
          />
        )}

        {isContentTypeMissing && !isDisabled && (
          <p className="text-sm text-muted-foreground">{t('body.contentTypeMissing')}</p>
        )}
      </CollapsibleContent>
    </Collapsible>
  )
}
