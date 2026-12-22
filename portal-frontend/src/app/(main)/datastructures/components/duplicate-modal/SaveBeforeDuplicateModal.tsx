'use client'

import { useTranslations } from 'next-intl'

import { InfoBox } from '@/components/text-box/TextBox'
import { Button } from '@/components/ui/button'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'

export interface SaveBeforeDuplicateModalProps {
  isOpen: boolean
  isSaving: boolean
  onCancel: () => void
  onConfirm: () => void
}

export const SaveBeforeDuplicateModal = (props: SaveBeforeDuplicateModalProps) => {
  const { isOpen, isSaving, onCancel, onConfirm } = props
  const t = useTranslations('datastructureEditor.duplicate.saveFirst')
  const tActions = useTranslations('common.actions')

  const handleOpenChange = (isNowOpen: boolean) => {
    if (!isNowOpen && !isSaving) onCancel()
  }

  return (
    <Dialog open={isOpen} onOpenChange={handleOpenChange}>
      <DialogContent data-testid="saveBeforeDuplicateModal" className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>{t('title')}</DialogTitle>
          <DialogDescription>{t('description')}</DialogDescription>
        </DialogHeader>
        <InfoBox
          text={t('invalidHint')}
          className="my-2 items-start py-3 font-normal text-muted-foreground [&>svg]:mt-0.5"
        />
        <DialogFooter className="flex gap-2 sm:justify-end">
          <Button type="button" variant="outline" disabled={isSaving} onClick={onCancel}>
            {tActions('cancel')}
          </Button>
          <Button type="button" disabled={isSaving} onClick={onConfirm}>
            {t('confirm')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
