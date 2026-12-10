'use client'

import { useTranslations } from 'next-intl'
import type { UseFormReturn } from 'react-hook-form'

import { FormTextArea } from '@/components/form/fields/FormTextArea'
import { TextField } from '@/components/form/fields/TextField'
import { Form } from '@/components/ui/form'
import { MAX_DESCRIPTION_LENGTH } from '@/types/common'
import type { DatastructureCreateFormData } from '@/types/datastructures'

interface NewDatastructureFieldsProps {
  formId: string
  form: UseFormReturn<DatastructureCreateFormData>
  onSubmit: (data: DatastructureCreateFormData) => void
  isDisabled: boolean
}

export const NewDatastructureFields = (props: NewDatastructureFieldsProps) => {
  const { formId, form, onSubmit, isDisabled } = props
  const t = useTranslations('datastructureEditor.duplicate')
  const tForm = useTranslations('datastructures.form')
  const formItemProps = { className: 'flex flex-col gap-2' }

  return (
    <Form {...form}>
      <form id={formId} onSubmit={form.handleSubmit(onSubmit)} className="flex flex-col gap-4 border-t pt-4">
        <h3 className="font-semibold">{t('newDatastructure')}</h3>
        <TextField
          form={form}
          name="name"
          label={tForm('name')}
          formItemProps={formItemProps}
          disabled={isDisabled}
          required
        />
        <FormTextArea
          form={form}
          name="description"
          label={tForm('description')}
          placeholder={t('descriptionPlaceholder')}
          maxLength={MAX_DESCRIPTION_LENGTH}
          formItemProps={formItemProps}
          disabled={isDisabled}
          required
        />
      </form>
    </Form>
  )
}
