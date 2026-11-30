import { ChevronDown, Info } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ReactElement } from 'react'
import { UseFormReturn, useWatch } from 'react-hook-form'

import { FormSelect } from '@/components/form/fields/FormSelect'
import { TextField } from '@/components/form/fields/TextField'
import { Checkbox } from '@/components/ui/checkbox'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import { FormField } from '@/components/ui/form'
import { Label } from '@/components/ui/label'
import { EMPTY_PAGINATIONS, HTTP_PAGINATION_TYPES, HTTP_PARAMETER_LOCATIONS } from '@/const/connectors'
import {
  getParameterNameCollisionPaths,
  HttpApiCallsForm,
  HttpCursorPaginationForm,
  HttpLimitOffsetPaginationForm,
  HttpPageNumberPaginationForm,
  HttpPaginationType,
  HttpParameterLocation,
} from '@/types/httpApiCalls'
import { triggerKeepingServerErrors } from '@/utils/form'

type PageNumberField = Exclude<keyof HttpPageNumberPaginationForm, 'isEnabled' | 'type'>
type CursorField = Exclude<keyof HttpCursorPaginationForm, 'isEnabled' | 'type' | 'cursorIn'>
type LimitField = 'limitParameter' | 'limit'
type LimitOffsetField = Exclude<keyof HttpLimitOffsetPaginationForm, 'isEnabled' | 'type'>

interface PaginationFieldConfig<T> {
  name: T
  isRequired: boolean
  isNumeric: boolean
}

const PAGE_NUMBER_FIELDS: PaginationFieldConfig<PageNumberField>[] = [
  { name: 'pageParameter', isRequired: true, isNumeric: false },
  { name: 'pageSizeParameter', isRequired: true, isNumeric: false },
  { name: 'pageSize', isRequired: true, isNumeric: true },
  { name: 'startPage', isRequired: false, isNumeric: true },
  { name: 'endPage', isRequired: false, isNumeric: true },
]

const CURSOR_FIELDS: PaginationFieldConfig<CursorField>[] = [
  { name: 'cursorPath', isRequired: true, isNumeric: false },
  { name: 'cursorParameter', isRequired: true, isNumeric: false },
]

const LIMIT_FIELDS: PaginationFieldConfig<LimitField>[] = [
  { name: 'limitParameter', isRequired: false, isNumeric: false },
  { name: 'limit', isRequired: false, isNumeric: true },
]

const LIMIT_OFFSET_FIELDS: PaginationFieldConfig<LimitOffsetField>[] = [
  { name: 'offsetParameter', isRequired: true, isNumeric: false },
  { name: 'offset', isRequired: false, isNumeric: true },
  ...LIMIT_FIELDS,
  { name: 'countPath', isRequired: false, isNumeric: false },
]

const PAGINATION_TYPE_LABELS: Record<HttpPaginationType, string> = {
  [HTTP_PAGINATION_TYPES.PAGE_NUMBER]: 'type.pageNumber',
  [HTTP_PAGINATION_TYPES.LIMIT_OFFSET]: 'type.limitOffset',
  [HTTP_PAGINATION_TYPES.CURSOR]: 'type.cursor',
}

const CURSOR_IN_LABELS: Record<HttpParameterLocation, string> = {
  [HTTP_PARAMETER_LOCATIONS.QUERY]: 'cursorIn.query',
  [HTTP_PARAMETER_LOCATIONS.HEADER]: 'cursorIn.header',
}

const ROW_CLASS_NAME = 'grid grid-cols-[220px_1fr] xl:grid-cols-[220px_calc(50%_-_220px)] items-center gap-x-4 gap-y-2'

interface ApiCallPaginationProps {
  form: UseFormReturn<HttpApiCallsForm>
  index: number
  isOpen: boolean
  isDisabled: boolean
  onOpenChange: (isOpen: boolean) => void
}

export const ApiCallPagination = (props: ApiCallPaginationProps) => {
  const { form, index, isOpen, isDisabled, onOpenChange } = props
  const t = useTranslations('datasources.apiCallsTab.pagination')

  const paginationPath = `configuration.apiCalls.${index}.pagination` as const
  const isEnabled = useWatch({ control: form.control, name: `${paginationPath}.isEnabled` })
  const type = useWatch({ control: form.control, name: `${paginationPath}.type` })
  const isCursor = type === HTTP_PAGINATION_TYPES.CURSOR
  const entriesPath = useWatch({ control: form.control, name: `configuration.apiCalls.${index}.entriesPath` })
  const hasEntriesPath = !!entriesPath?.trim()

  const revalidateParameterNameCollisions = (editedPath: string) =>
    void triggerKeepingServerErrors(form, [...getParameterNameCollisionPaths(index)], [editedPath])

  const handleChangeAndRevalidate = <T,>(value: T, onChange: (value: T) => void, editedPath: string) => {
    onChange(value)
    revalidateParameterNameCollisions(editedPath)
  }

  const handleTypeChange = (newType: HttpPaginationType) => {
    form.setValue(paginationPath, { ...EMPTY_PAGINATIONS[newType], isEnabled: true }, { shouldDirty: true })
    revalidateParameterNameCollisions(`${paginationPath}.type`)
  }

  const handleCursorInChange = (value: string) => {
    form.setValue(`${paginationPath}.cursorIn`, value as HttpParameterLocation, { shouldDirty: true })
    revalidateParameterNameCollisions(`${paginationPath}.cursorIn`)
  }

  const typeId = `${paginationPath}.type` as const
  const paginationTypeOptions = Object.values(HTTP_PAGINATION_TYPES).map(paginationType => ({
    value: paginationType,
    label: t(PAGINATION_TYPE_LABELS[paginationType]),
  }))
  const cursorInOptions = Object.values(HTTP_PARAMETER_LOCATIONS).map(location => ({
    value: location,
    label: t(CURSOR_IN_LABELS[location]),
  }))

  const renderTextField = (config: PaginationFieldConfig<PageNumberField | CursorField | LimitOffsetField>) => {
    const { name, isRequired, isNumeric } = config
    return (
      <TextField
        key={name}
        form={form}
        name={`${paginationPath}.${name}`}
        label={t(`${name}.label`)}
        required={isRequired}
        inputMode={isNumeric ? 'numeric' : undefined}
        disabled={isDisabled}
        formItemProps={{ className: ROW_CLASS_NAME }}
        onValueChange={() => revalidateParameterNameCollisions(`${paginationPath}.${name}`)}
      />
    )
  }

  const renderPaginationFields = (): ReactElement => {
    switch (type) {
      case HTTP_PAGINATION_TYPES.PAGE_NUMBER:
        return <>{PAGE_NUMBER_FIELDS.map(renderTextField)}</>
      case HTTP_PAGINATION_TYPES.LIMIT_OFFSET:
        return <>{LIMIT_OFFSET_FIELDS.map(renderTextField)}</>
      case HTTP_PAGINATION_TYPES.CURSOR:
        return (
          <>
            {CURSOR_FIELDS.map(renderTextField)}
            <FormSelect
              id={`${paginationPath}.cursorIn`}
              form={form}
              name={`${paginationPath}.cursorIn`}
              label={t('cursorIn.label')}
              options={cursorInOptions}
              required
              disabled={isDisabled}
              formItemProps={{ className: ROW_CLASS_NAME }}
              onChange={handleCursorInChange}
            />
            {LIMIT_FIELDS.map(renderTextField)}
          </>
        )
    }
  }

  return (
    <Collapsible open={isOpen} onOpenChange={onOpenChange} className="group/pagination rounded-md border px-4 py-3">
      <CollapsibleTrigger asChild>
        <button type="button" className="flex w-full items-center justify-between text-left">
          <span className="text-sm font-semibold uppercase tracking-wide text-primary">{t('title')}</span>
          <ChevronDown className="size-4 group-data-[state=open]/pagination:rotate-180" />
        </button>
      </CollapsibleTrigger>

      <CollapsibleContent className="flex flex-col pt-6">
        <FormField
          control={form.control}
          name={`${paginationPath}.isEnabled`}
          render={({ field }) => (
            <Label className="w-fit">
              <Checkbox
                checked={field.value}
                onCheckedChange={isChecked => handleChangeAndRevalidate(isChecked === true, field.onChange, field.name)}
                disabled={isDisabled}
              />
              {t('enable')}
            </Label>
          )}
        />

        <Collapsible open={isEnabled}>
          <CollapsibleContent className="flex flex-col gap-4 pt-6">
            <div className={ROW_CLASS_NAME}>
              <FormSelect
                id={typeId}
                form={form}
                name={typeId}
                label={t('type.label')}
                options={paginationTypeOptions}
                disabled={isDisabled}
                formItemProps={{ className: 'contents' }}
                onChange={value => handleTypeChange(value as HttpPaginationType)}
              />
              {!hasEntriesPath && isCursor && (
                <p className="col-start-2 text-sm text-muted-foreground">{t('cursorHint')}</p>
              )}
            </div>

            {hasEntriesPath && (
              <div className={ROW_CLASS_NAME}>
                <div className="col-start-2 flex items-start gap-2 rounded-md bg-blue-50 p-3 dark:bg-blue-950/30">
                  <Info className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
                  <p className="text-sm text-gray-700 dark:text-gray-300">{t('entriesNotice')}</p>
                </div>
              </div>
            )}

            {renderPaginationFields()}
          </CollapsibleContent>
        </Collapsible>
      </CollapsibleContent>
    </Collapsible>
  )
}
