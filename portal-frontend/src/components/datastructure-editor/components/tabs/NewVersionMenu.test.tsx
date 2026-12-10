import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'

import { NewVersionMenu } from './NewVersionMenu'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

describe('NewVersionMenu', () => {
  it('opens the menu with "Start empty" and its subtitle from the label', async () => {
    render(<NewVersionMenu isDisabled={false} onStartEmptyVersion={vi.fn()} />)

    await userEvent.click(screen.getByText('title'))

    expect(await screen.findByText('startEmpty')).toBeInTheDocument()
    expect(screen.getByText('startEmptySubtitle')).toBeInTheDocument()
  })

  it('opens the same menu from the chevron', async () => {
    render(<NewVersionMenu isDisabled={false} onStartEmptyVersion={vi.fn()} />)

    await userEvent.click(screen.getByTestId('newVersionChevron'))

    expect(await screen.findByText('startEmpty')).toBeInTheDocument()
  })

  it('starts an empty version from the menu', async () => {
    const onStartEmptyVersion = vi.fn()
    render(<NewVersionMenu isDisabled={false} onStartEmptyVersion={onStartEmptyVersion} />)

    await userEvent.click(screen.getByText('title'))
    await userEvent.click(await screen.findByText('startEmpty'))

    expect(onStartEmptyVersion).toHaveBeenCalledTimes(1)
  })

  it('is disabled when asked to', () => {
    render(<NewVersionMenu isDisabled onStartEmptyVersion={vi.fn()} />)

    expect(screen.getByTestId('newVersionButton')).toBeDisabled()
  })

  it('shows "Duplicate" above "Start empty" and duplicates from the menu', async () => {
    const onDuplicate = vi.fn()
    render(<NewVersionMenu isDisabled={false} onDuplicate={onDuplicate} onStartEmptyVersion={vi.fn()} />)

    await userEvent.click(screen.getByText('title'))
    const items = await screen.findAllByRole('menuitem')
    expect(items.map(item => item.textContent)).toEqual(['duplicateduplicateSubtitle', 'startEmptystartEmptySubtitle'])

    await userEvent.click(screen.getByText('duplicate'))

    expect(onDuplicate).toHaveBeenCalledTimes(1)
  })

  it('shows only "Duplicate" without a callback to start empty', async () => {
    render(<NewVersionMenu isDisabled={false} onDuplicate={vi.fn()} />)

    await userEvent.click(screen.getByText('title'))

    expect(await screen.findByText('duplicate')).toBeInTheDocument()
    expect(screen.queryByText('startEmpty')).not.toBeInTheDocument()
  })

  it('shows only "Start empty" without a callback to duplicate', async () => {
    render(<NewVersionMenu isDisabled={false} onStartEmptyVersion={vi.fn()} />)

    await userEvent.click(screen.getByText('title'))

    expect(await screen.findByText('startEmpty')).toBeInTheDocument()
    expect(screen.queryByText('duplicate')).not.toBeInTheDocument()
  })
})
