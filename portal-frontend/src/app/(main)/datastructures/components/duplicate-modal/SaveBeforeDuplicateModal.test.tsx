import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import messages from '@/messages/de.json'

import { SaveBeforeDuplicateModal } from './SaveBeforeDuplicateModal'

const onCancel = vi.fn()
const onConfirm = vi.fn()

const renderModal = (isSaving = false) =>
  render(
    <NextIntlClientProvider locale="de" messages={messages}>
      <SaveBeforeDuplicateModal isOpen isSaving={isSaving} onCancel={onCancel} onConfirm={onConfirm} />
    </NextIntlClientProvider>,
  )

const cancelButton = () => screen.getByRole('button', { name: 'Abbrechen' })
const confirmButton = () => screen.getByRole('button', { name: 'Speichern und duplizieren' })
const closeButton = () => screen.getByRole('button', { name: 'Close' })

describe('SaveBeforeDuplicateModal', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('shows the title, the description and the hint on invalid entries', () => {
    renderModal()

    expect(screen.getByRole('heading', { name: 'Vor dem Duplizieren speichern' })).toBeInTheDocument()
    expect(
      screen.getByText('Es gibt ungespeicherte Änderungen. Nach dem Speichern öffnet sich direkt „Duplizieren“.'),
    ).toBeInTheDocument()
    expect(
      screen.getByText(
        'Enthält eine der Strukturen ungültige Einträge, wird nicht gespeichert. Diese müssen zuerst korrigiert werden, danach kann dupliziert werden.',
      ),
    ).toBeInTheDocument()
  })

  it('confirms with "Save and duplicate"', async () => {
    renderModal()

    await userEvent.click(confirmButton())

    expect(onConfirm).toHaveBeenCalledTimes(1)
    expect(onCancel).not.toHaveBeenCalled()
  })

  it.each([
    ['cancel', cancelButton],
    ['the close button', closeButton],
  ])('cancels on %s', async (_case, button) => {
    renderModal()

    await userEvent.click(button())

    expect(onCancel).toHaveBeenCalledTimes(1)
    expect(onConfirm).not.toHaveBeenCalled()
  })

  it('locks its buttons and does not close while it saves', async () => {
    renderModal(true)

    await userEvent.click(closeButton())
    await userEvent.keyboard('{Escape}')

    expect(onCancel).not.toHaveBeenCalled()
    expect(cancelButton()).toBeDisabled()
    expect(confirmButton()).toBeDisabled()
  })
})
