'use client'

import { zodResolver } from '@hookform/resolvers/zod'
import { useQueryClient } from '@tanstack/react-query'
import { Database } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useId } from 'react'
import { useForm } from 'react-hook-form'
import { toast } from 'sonner'

import { DATASINKS_QUERY_KEY, useCreateDataSink } from '@/app/services/api/datasets/datasinks/clientRequests'
import { FormTextArea } from '@/components/form/fields/FormTextArea'
import { TextField } from '@/components/form/fields/TextField'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Form } from '@/components/ui/form'
import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH } from '@/types/common'
import { DataSink, DataSinkType, DataStorageFormData, DataStorageFormSchema } from '@/types/datasinks'
import { isNotDraftError, isSagaInFlightError, isUniqueConstraintViolationError } from '@/utils/errors'

interface DataStorageModalProps {
  datasetId: string
  dataSinkType: DataSinkType
  onClose: () => void
  onCloseAutoFocus?: (event: Event) => void
  onCreated?: (dataSink: DataSink) => void
}

const FORM_ITEM_PROPS = { className: 'flex flex-col gap-2' }

export const DataStorageModal = (props: DataStorageModalProps) => {
  const { datasetId, dataSinkType, onClose, onCloseAutoFocus, onCreated } = props
  const t = useTranslations('dataStorages')
  const tPipelineHeader = useTranslations('pipelineEditor.header')
  const tActions = useTranslations('common.actions')
  const formId = useId()
  const queryClient = useQueryClient()
  const createDataSink = useCreateDataSink()
  const isPending = createDataSink.isPending
  const typeName = t(`types.${dataSinkType}`)

  const form = useForm<DataStorageFormData>({
    resolver: zodResolver(DataStorageFormSchema),
    defaultValues: { name: '', description: '' },
  })

  const handleOpenChange = (isOpen: boolean) => {
    if (!isOpen && !isPending) onClose()
  }

  const showCreateError = (error: unknown) => {
    if (isUniqueConstraintViolationError(error)) {
      queryClient.invalidateQueries({ queryKey: [DATASINKS_QUERY_KEY, datasetId] })
      toast.error(t('messages.createTypeExists', { type: typeName }))
    } else if (isNotDraftError(error)) {
      toast.error(tPipelineHeader('notDraftError'))
    } else if (isSagaInFlightError(error)) {
      toast.error(tPipelineHeader('sagaInFlightError'))
    } else {
      toast.error(t('messages.createError'))
    }
  }

  const handleSubmit = async ({ name, description }: DataStorageFormData) => {
    let createdDataSink: DataSink
    try {
      const response = await createDataSink.mutateAsync({
        datasetId,
        data: { dataSinkType, name, description: description || undefined },
      })
      createdDataSink = response.data
    } catch (error) {
      showCreateError(error)
      return
    }
    toast.success(t('messages.createSuccess'))
    onClose()
    onCreated?.(createdDataSink)
  }

  return (
    <Dialog open onOpenChange={handleOpenChange}>
      <DialogContent data-testid="dataStorageModal" className="sm:max-w-xl" onCloseAutoFocus={onCloseAutoFocus}>
        <DialogHeader className="-mx-6 flex-row items-center gap-3 border-b px-6 pb-4 text-left">
          <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-md border">
            <Database className="h-5 w-5" />
          </div>
          <div className="flex flex-col gap-0.5">
            <DialogTitle>{t('modal.createTitle', { type: typeName })}</DialogTitle>
            <DialogDescription>{t(`typeSubtitles.${dataSinkType}`)}</DialogDescription>
          </div>
        </DialogHeader>

        <Form {...form}>
          <form id={formId} onSubmit={form.handleSubmit(handleSubmit)} className="flex flex-col gap-4">
            <TextField
              form={form}
              name="name"
              label={t('modal.name')}
              maxLength={MAX_NAME_LENGTH}
              formItemProps={FORM_ITEM_PROPS}
              disabled={isPending}
              required
            />
            <FormTextArea
              form={form}
              name="description"
              label={t('modal.description')}
              placeholder={t('modal.descriptionPlaceholder')}
              maxLength={MAX_DESCRIPTION_LENGTH}
              formItemProps={FORM_ITEM_PROPS}
              disabled={isPending}
            />
          </form>
        </Form>

        <DialogFooter className="flex gap-2 sm:justify-end">
          <Button data-testid="discardButton" type="button" variant="outline" disabled={isPending} onClick={onClose}>
            {tActions('cancel')}
          </Button>
          <Button data-testid="confirmButton" type="submit" form={formId} disabled={isPending}>
            {t('modal.create')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
