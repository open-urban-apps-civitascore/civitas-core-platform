import { fireEvent, render, screen } from '@testing-library/react'
import { NextIntlClientProvider } from 'next-intl'
import { describe, expect, it, vi } from 'vitest'

import messages from '@/messages/de.json'
import { Dataset } from '@/types/datasets'

import { ApiConfigWrapper } from './ApiConfigWrapper'

vi.mock('@/hooks/use-permissions', () => ({
  usePermissions: () => ({
    hasPermission: () => true,
    hasScopedPermission: () => true,
    hasPermissionInScope: () => true,
    hasAnyPermission: () => true,
  }),
}))

const makeDataset = (openDataAccess: boolean): Dataset => ({
  id: 'test-id',
  name: 'Test Dataset',
  description: 'A test dataset',
  dataSetStatus: 'DRAFT',
  pipelines: [],
  datapool: null,
  createdAt: '2024-01-01',
  modifiedAt: '2024-01-01',
  openDataAccess,
  createdBy: { id: 'user-1', name: 'Test User 1' },
})

const renderWrapper = (openDataAccess: boolean) =>
  render(
    <NextIntlClientProvider locale="de" messages={messages}>
      <ApiConfigWrapper
        dataset={makeDataset(openDataAccess)}
        isReadOnly
        hasUnsavedChanges={false}
        isFormValid
        isLoading={false}
        tabs={[{ value: 'basicInfo', label: 'datasets.overview.completion.apis.config.tabs.basicInfo' }]}
        selectedTab="basicInfo"
        onTabChange={vi.fn()}
        completedTabs={[]}
        typeLabel="SensorThings API"
        isExitModalOpen={false}
        onExitModalOpenChange={vi.fn()}
        onEdit={vi.fn()}
        onExit={vi.fn()}
        onDiscard={vi.fn()}
        onSaveAndExit={vi.fn()}
        onSubmit={vi.fn()}
      >
        <div />
      </ApiConfigWrapper>
    </NextIntlClientProvider>,
  )

const focusBadge = async () => {
  vi.useFakeTimers()
  fireEvent.focus(screen.getByTestId('pageHeaderBadge'))
  await vi.advanceTimersByTimeAsync(500)
  vi.useRealTimers()
}

describe('ApiConfigWrapper access badge', () => {
  it('shows "Open Data" without a tooltip for an Open Data dataset', async () => {
    renderWrapper(true)

    expect(screen.getByTestId('pageHeaderBadge')).toHaveTextContent('Open Data')
    await focusBadge()
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
  })

  it('shows "Geschützt" with the protected tooltip for a protected dataset', async () => {
    renderWrapper(false)

    expect(screen.getByTestId('pageHeaderBadge')).toHaveTextContent('Geschützt')
    await focusBadge()
    expect(screen.getByRole('tooltip')).toHaveTextContent(
      'Der Zugriff auf diese API ist eingeschränkt und erfordert entsprechende Berechtigungen.',
    )
  })
})
