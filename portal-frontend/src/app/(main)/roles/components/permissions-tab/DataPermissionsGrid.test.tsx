import '@testing-library/jest-dom'

import { render, screen } from '@testing-library/react'
import { vi } from 'vitest'

import { usePlatformFeatures } from '@/hooks/use-platform-features'
import { PermissionItem } from '@/types/permissions'

import { DataPermissionsGrid } from './DataPermissionsGrid'

vi.mock('next-intl', () => ({ useTranslations: () => (key: string) => key }))
vi.mock('@/hooks/use-platform-features', () => ({ usePlatformFeatures: vi.fn() }))

const permission = (name: string): PermissionItem => ({
  name: name as PermissionItem['name'],
  rawName: name as PermissionItem['rawName'],
  value: `id-${name}`,
  category: { id: 'DATA', title: 'Data' },
})

const renderGrid = () =>
  render(
    <DataPermissionsGrid
      permissions={[permission('DATASET_READ'), permission('DATASET_SUBSCRIPTION_MANAGE')]}
      checkedItems={[]}
      setCheckedItems={vi.fn()}
      isReadOnly={false}
    />,
  )

describe('DataPermissionsGrid', () => {
  it('shows the MANAGE column and the subscription row when NGSI-LD is on', () => {
    vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: true })
    renderGrid()

    expect(screen.getByText('dataPermissions.manage')).toBeInTheDocument()
    expect(screen.getByText('dataPermissions.datasetSubscription')).toBeInTheDocument()
  })

  it('hides the MANAGE column and the subscription row when NGSI-LD is off', () => {
    vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: false })
    renderGrid()

    expect(screen.queryByText('dataPermissions.manage')).not.toBeInTheDocument()
    expect(screen.queryByText('dataPermissions.datasetSubscription')).not.toBeInTheDocument()
    expect(screen.getByText('dataPermissions.read')).toBeInTheDocument()
    expect(screen.getByText('dataPermissions.dataset')).toBeInTheDocument()
  })
})
