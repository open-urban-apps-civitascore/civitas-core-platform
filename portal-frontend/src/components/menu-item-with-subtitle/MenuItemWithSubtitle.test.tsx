import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { Trash2 } from 'lucide-react'
import { describe, expect, it, vi } from 'vitest'

import { DropdownMenu, DropdownMenuContent } from '@/components/ui/dropdown-menu'

import { MenuItemWithSubtitle } from './MenuItemWithSubtitle'

const renderItem = (props: { isDisabled?: boolean; isDestructive?: boolean } = {}) => {
  const onSelect = vi.fn()
  render(
    <DropdownMenu open>
      <DropdownMenuContent>
        <MenuItemWithSubtitle
          icon={Trash2}
          title="Delete"
          subtitle="Delete version permanently"
          onSelect={onSelect}
          {...props}
        />
      </DropdownMenuContent>
    </DropdownMenu>,
  )
  return { onSelect, item: screen.getByRole('menuitem') }
}

describe('MenuItemWithSubtitle', () => {
  it('shows icon, bold title and subtitle and calls onSelect', async () => {
    const { onSelect, item } = renderItem()

    expect(item.querySelector('.lucide-trash-2')).toBeInTheDocument()
    expect(screen.getByText('Delete')).toHaveClass('font-semibold')
    expect(screen.getByText('Delete version permanently')).toBeInTheDocument()
    await userEvent.click(item)
    expect(onSelect).toHaveBeenCalledTimes(1)
  })

  it('uses the destructive variant when asked to', () => {
    const { item } = renderItem({ isDestructive: true })

    expect(item).toHaveAttribute('data-variant', 'destructive')
    expect(screen.getByText('Delete')).not.toHaveClass('font-semibold')
  })

  it('is disabled when asked to', () => {
    const { item } = renderItem({ isDisabled: true })

    expect(item).toHaveAttribute('aria-disabled', 'true')
  })
})
