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

const renderGrid = (permissions: PermissionItem[], checkedItems: PermissionItem[] = []) =>
  render(
    <DataPermissionsGrid
      permissions={permissions}
      checkedItems={checkedItems}
      setCheckedItems={vi.fn()}
      isReadOnly={false}
    />,
  )

describe('DataPermissionsGrid', () => {
  describe('NGSI-LD', () => {
    const permissions = [permission('DATASET_READ'), permission('DATASET_SUBSCRIPTION_MANAGE')]

    it('shows the MANAGE column and the subscription row when NGSI-LD is on', () => {
      vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: true })
      renderGrid(permissions)

      expect(screen.getByText('dataPermissions.manage')).toBeInTheDocument()
      expect(screen.getByText('dataPermissions.datasetSubscription')).toBeInTheDocument()
    })

    it('hides the MANAGE column and the subscription row when NGSI-LD is off', () => {
      vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: false })
      renderGrid(permissions)

      expect(screen.queryByText('dataPermissions.manage')).not.toBeInTheDocument()
      expect(screen.queryByText('dataPermissions.datasetSubscription')).not.toBeInTheDocument()
      expect(screen.getByText('dataPermissions.read')).toBeInTheDocument()
      expect(screen.getByText('dataPermissions.dataset')).toBeInTheDocument()
    })
  })

  describe('dashboard payload hint', () => {
    const dashboardRead = permission('DATASET_DASHBOARD_READ')
    const dashboardUpdate = permission('DATASET_DASHBOARD_UPDATE')
    const payloadRead = permission('DATASET_PAYLOAD_READ')
    const permissions = [dashboardRead, dashboardUpdate, payloadRead]

    beforeEach(() => {
      vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: false })
    })

    it('hints that dashboard rights need payload read to show chart data', () => {
      renderGrid(permissions, [dashboardRead])

      expect(screen.getByTestId('dashboardWithoutPayloadHint')).toHaveTextContent('dashboardWithoutPayloadHint')
    })

    it('shows the hint for dashboard editors as well', () => {
      renderGrid(permissions, [dashboardUpdate])

      expect(screen.getByTestId('dashboardWithoutPayloadHint')).toBeInTheDocument()
    })

    it('hides the hint when payload read is granted', () => {
      renderGrid(permissions, [dashboardRead, payloadRead])

      expect(screen.queryByTestId('dashboardWithoutPayloadHint')).not.toBeInTheDocument()
    })

    it('hides the hint without dashboard rights', () => {
      renderGrid(permissions)

      expect(screen.queryByTestId('dashboardWithoutPayloadHint')).not.toBeInTheDocument()
    })
  })
})
