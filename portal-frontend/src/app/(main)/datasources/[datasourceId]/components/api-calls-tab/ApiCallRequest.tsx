import { ChevronDown, Copy } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useFieldArray, UseFormReturn, useWatch } from 'react-hook-form'
import { toast } from 'sonner'

import { FormTextArea } from '@/components/form/fields/FormTextArea'
import { TextField } from '@/components/form/fields/TextField'
import { Button } from '@/components/ui/button'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import { FormControl, FormField, FormItem, FormMessage } from '@/components/ui/form'
import { InputGroup, InputGroupInput } from '@/components/ui/input-group'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip'
import { HTTP_BODY_METHODS, HTTP_METHODS } from '@/const/connectors'
import { cn } from '@/lib/utils'
import { HttpMethod } from '@/types/connectors'
import { getParameterNameCollisionPaths, HttpApiCallsForm } from '@/types/httpApiCalls'
import { buildApiCallUrl, formatPathWithQuery } from '@/utils/connectors'
import { triggerKeepingServerErrors } from '@/utils/form'

import { ApiCallParameterRows } from './ApiCallParameterRows'

const EMPTY_PARAMETER = { name: '', value: '' }

interface ApiCallRequestProps {
  form: UseFormReturn<HttpApiCallsForm>
  index: number
  isOpen: boolean
  isDisabled: boolean
  onOpenChange: (isOpen: boolean) => void
}

export const ApiCallRequest = (props: ApiCallRequestProps) => {
  const { form, index, isOpen, isDisabled, onOpenChange } = props
  const t = useTranslations('datasources.apiCallsTab')

  const apiCallPath = `configuration.apiCalls.${index}` as const
  const apiCall = useWatch({ control: form.control, name: apiCallPath })
  const baseUrl = useWatch({ control: form.control, name: 'configuration.baseUrl' })
  const queryParameters = useFieldArray({ control: form.control, name: `${apiCallPath}.queryParameters` })
  const headers = useFieldArray({ control: form.control, name: `${apiCallPath}.headers` })

  const pathWithQuery = formatPathWithQuery(apiCall?.path ?? '', apiCall?.queryParameters ?? [])
  const hasParameters = queryParameters.fields.length > 0 || headers.fields.length > 0
  const method = apiCall?.method ?? HTTP_METHODS.GET
  const hasBody = HTTP_BODY_METHODS.includes(method)
  const isContentTypeMissing =
    hasBody &&
    !!apiCall?.body?.trim() &&
    !apiCall.headers.some(header => header.name.trim().toLowerCase() === 'content-type' && header.value.trim())

  const revalidateParameterNameCollisions = (editedPath?: string) =>
    void triggerKeepingServerErrors(form, [...getParameterNameCollisionPaths(index)], editedPath ? [editedPath] : [])

  // The Content-Type error of the body depends on the headers, so a header edit revalidates it.
  const revalidateBody = () => {
    const bodyPath = `${apiCallPath}.body` as const
    if (form.getFieldState(bodyPath).error) void triggerKeepingServerErrors(form, bodyPath, [bodyPath])
  }

  const handleHeaderNameChange = (editedPath: string) => {
    revalidateParameterNameCollisions(editedPath)
    revalidateBody()
  }

  const handleQueryParameterRemove = (parameterIndex: number) => {
    queryParameters.remove(parameterIndex)
    revalidateParameterNameCollisions()
  }

  const handleHeaderRemove = (parameterIndex: number) => {
    headers.remove(parameterIndex)
    revalidateParameterNameCollisions()
  }

  // The backend refuses a body with a method that sends none
  const handleMethodChange = (newMethod: HttpMethod) => {
    form.setValue(`${apiCallPath}.method`, newMethod, { shouldDirty: true })
    if (!HTTP_BODY_METHODS.includes(newMethod)) {
      form.setValue(`${apiCallPath}.body`, '', { shouldDirty: true })
      form.clearErrors(`${apiCallPath}.body`)
    }
  }

  const handleAddContentType = () => {
    headers.append({ name: 'Content-Type', value: 'application/json' })
    revalidateBody()
  }

  const handleCopyUrl = async () => {
    try {
      await navigator.clipboard.writeText(
        buildApiCallUrl(baseUrl ?? '', apiCall?.path ?? '', apiCall?.queryParameters ?? []),
      )
      toast.success(t('copySuccess'))
    } catch {
      // Clipboard access can fail in insecure contexts.
    }
  }

  return (
    <Collapsible open={isOpen} onOpenChange={onOpenChange} className="group/request">
      <div className="group/request-row flex items-center">
        <CollapsibleTrigger asChild>
          <button type="button" className="flex items-center gap-6 text-left">
            <span className="text-sm font-semibold uppercase tracking-wide text-primary">{t('request.title')}</span>
            <span data-endpoint className="font-mono text-sm text-muted-foreground">
              {method} {pathWithQuery}
            </span>
          </button>
        </CollapsibleTrigger>
        <Tooltip>
          <TooltipTrigger asChild>
            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label={t('copyUrl')}
              className="ml-2 size-8 text-muted-foreground opacity-0 hover:opacity-100 focus-visible:opacity-100 group-has-[[data-endpoint]:hover]/request-row:opacity-100"
              onClick={handleCopyUrl}
            >
              <Copy />
            </Button>
          </TooltipTrigger>
          <TooltipContent>{t('copyUrl')}</TooltipContent>
        </Tooltip>
        <CollapsibleTrigger asChild>
          <button type="button" tabIndex={-1} aria-hidden className="flex flex-1 justify-end self-stretch">
            <ChevronDown className="size-4 group-data-[state=open]/request:rotate-180" />
          </button>
        </CollapsibleTrigger>
      </div>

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
                    className="w-28 rounded-r-none border-0 bg-muted text-primary shadow-none disabled:opacity-100 data-[size=default]:h-full"
                  >
                    <SelectValue>{method}</SelectValue>
                  </SelectTrigger>
                  <SelectContent>
                    {Object.values(HTTP_METHODS).map(option => (
                      <SelectItem key={option} value={option}>
                        {option}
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
              onNameChange={handleHeaderNameChange}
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
            name={`${apiCallPath}.body`}
            label={t('body.label')}
            hint={t('body.hint')}
            placeholder='{"status": "active"}'
            disabled={isDisabled}
            formItemProps={{ className: 'flex flex-col gap-2 pt-2' }}
            className="min-h-32 font-mono text-sm"
          />
        )}

        {isContentTypeMissing && !isDisabled && (
          <div className="flex items-center gap-2 text-sm text-muted-foreground">
            <span>{t('body.contentTypeMissing')}</span>
            <Button type="button" variant="link" className="h-auto px-0" onClick={handleAddContentType}>
              {t('body.addContentType')}
            </Button>
          </div>
        )}
      </CollapsibleContent>
    </Collapsible>
  )
}
