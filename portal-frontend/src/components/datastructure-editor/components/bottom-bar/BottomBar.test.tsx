import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ReactFlowProvider } from '@xyflow/react'
import { describe, expect, it, vi } from 'vitest'

import { CanvasActionsProvider } from '../../hooks/use-canvas-actions'
import { ReadOnlyProvider } from '../../hooks/use-read-only'
import { BottomBar } from './BottomBar'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

const renderBar = (isReadOnly = false) => {
  const onAddElement = vi.fn()
  const onImportFileClick = vi.fn()
  render(
    <ReactFlowProvider>
      <ReadOnlyProvider isReadOnly={isReadOnly}>
        <CanvasActionsProvider onImportFileClick={onImportFileClick}>
          <BottomBar onAddElement={onAddElement} />
        </CanvasActionsProvider>
      </ReadOnlyProvider>
    </ReactFlowProvider>,
  )
  return { onAddElement, onImportFileClick }
}

describe('BottomBar', () => {
  it('adds a class and an enumeration', async () => {
    const { onAddElement } = renderBar()

    await userEvent.click(screen.getByRole('button', { name: 'addClass' }))
    await userEvent.click(screen.getByRole('button', { name: 'addEnumeration' }))

    expect(onAddElement.mock.calls).toEqual([['class'], ['enumeration']])
  })

  it('opens the file dialog from the import button', async () => {
    const { onImportFileClick } = renderBar()

    await userEvent.click(screen.getByRole('button', { name: 'importFile' }))

    expect(onImportFileClick).toHaveBeenCalledTimes(1)
  })

  it('disables every entry in read-only mode without hiding it', () => {
    renderBar(true)

    expect(screen.getByRole('button', { name: 'addClass' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'addEnumeration' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'importFile' })).toBeDisabled()
  })
})
