import { useTranslations } from 'next-intl'
import { FieldValues, Path, UseFormReturn } from 'react-hook-form'
import { toast } from 'sonner'

import type { MessageKey } from '@/i18n/messageKeys'

export const useError = () => {
  const tCommon = useTranslations('common')

  const handleFormValidationError = (_errors?: unknown) => {
    toast.error(tCommon('errors.formInvalid'))
  }

  const handleNameError = <TFormData extends FieldValues & { name: string }>(
    form: UseFormReturn<TFormData>,
    name?: string,
  ) => {
    form.setError('name' as Path<TFormData>, {
      type: 'manual',
      message: 'common.errors.nameExists' satisfies MessageKey,
    })
    toast.error(tCommon('errors.nameExistsToast', { name: name || '' }))
  }

  const handleUserEmailError = <TFormData extends FieldValues & { email: string }>(
    form: UseFormReturn<TFormData>,
    email?: string,
  ) => {
    form.setError('email' as Path<TFormData>, {
      type: 'manual',
      message: 'common.errors.emailExists' satisfies MessageKey,
    })
    toast.error(tCommon('errors.emailExistsToast', { email: email || '' }))
  }

  const handlePermissionsError = () => {
    toast.error(tCommon('errors.insufficientPermissions'))
  }

  return { handleFormValidationError, handleNameError, handleUserEmailError, handlePermissionsError }
}
