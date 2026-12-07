import { render, screen } from '@testing-library/react'

import { ActivePipelineContext } from '../../../_hooks/use-active-pipeline'
import type { ActivePipelineContextValue } from '../../../_types/context'
import type { NgsiLdNodeData } from '../../../_types/nodes'
import type { PipelineNode } from '../../../_types/pipeline'
import { NgsiLdPanel } from './NgsiLdPanel'

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'dataset-1' }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => ({ canReadDatastructures: false }),
}))

vi.mock('../../../_hooks/use-datastructure-version-info', () => ({
  parseCompositeKey: () => null,
  useDatastructureVersionInfo: () => ({ name: 'Weather', versionNumber: '1.0.0', status: undefined }),
}))

vi.mock('@/app/(main)/datasources/[datasourceId]/components/datastructure-tab/DataModelImportModal', () => ({
  DataModelImportModal: () => null,
}))

const URN = 'urn:core:platform:civitas:datastructure:common:40d62719-abbf-8678-b20d-76f1ab99a2eb:1.0.0'

const nodeData: NgsiLdNodeData = {
  label: 'NGSI-LD',
  configured: true,
  entityType: 'ngsiLd',
  dataStructureVersionId: 'ds-1/v-1',
  dataStructureUrn: URN,
  ngsiLdEntityType: 'WeatherObserved',
}

const selectedNode = { id: 'ngsi-1', type: 'ngsiLd', position: { x: 0, y: 0 }, data: nodeData } as PipelineNode

const renderPanel = (
  pipelineWithOtherNgsiLdVersion: ActivePipelineContextValue['pipelineWithOtherNgsiLdVersion'] = () => null,
  overrides: Partial<NgsiLdNodeData> = {},
  onUpdate: (data: Partial<NgsiLdNodeData>) => void = vi.fn(),
  isLocked = false,
) => {
  const contextValue = {
    selectedNode,
    pipelineWithOtherNgsiLdVersion,
    ngsiLdStorageToShare: () => null,
    pipelinesSharingNgsiLdStorage: () => [],
  } as unknown as ActivePipelineContextValue

  render(
    <ActivePipelineContext.Provider value={contextValue}>
      <NgsiLdPanel data={{ ...nodeData, ...overrides }} onUpdate={onUpdate} isLocked={isLocked} />
    </ActivePipelineContext.Provider>,
  )
}

const entityTypeInput = () => screen.getByLabelText('ngsiLdPanel.entityType')

describe('NgsiLdPanel', () => {
  describe('entity type (D5, D6)', () => {
    it('shows no error for an entity type that other Data storages use with the same version', () => {
      const pipelineWithOtherNgsiLdVersion = vi.fn().mockReturnValue(null)
      renderPanel(pipelineWithOtherNgsiLdVersion)

      expect(pipelineWithOtherNgsiLdVersion).toHaveBeenCalledWith(
        'ngsi-1',
        'WeatherObserved',
        expect.objectContaining({ dataStructureVersionId: 'ds-1/v-1', dataStructureUrn: URN }),
      )
      expect(screen.queryByText('validation.messages.ngsiLdEntityTypeVersionConflict')).not.toBeInTheDocument()
      expect(entityTypeInput()).toHaveAttribute('aria-invalid', 'false')
      expect(entityTypeInput()).not.toHaveAttribute('aria-describedby')
    })

    it('shows the version conflict and links it to the field', () => {
      renderPanel(() => 'Weather')

      const message = screen.getByText('validation.messages.ngsiLdEntityTypeVersionConflict')
      expect(entityTypeInput()).toHaveAttribute('aria-invalid', 'true')
      expect(entityTypeInput()).toHaveAccessibleDescription('validation.messages.ngsiLdEntityTypeVersionConflict')
      expect(entityTypeInput().getAttribute('aria-describedby')).toContain(message.id)
    })

    it('links the pattern error to the field', () => {
      renderPanel(() => null, { ngsiLdEntityType: '1Weather' })

      expect(entityTypeInput()).toHaveAttribute('aria-invalid', 'true')
      expect(entityTypeInput()).toHaveAccessibleDescription('ngsiLdPanel.entityTypeInvalid')
    })

    it('links the core term error to the field', () => {
      renderPanel(() => null, { ngsiLdEntityType: 'Feature' })

      expect(entityTypeInput()).toHaveAttribute('aria-invalid', 'true')
      expect(entityTypeInput()).toHaveAccessibleDescription('ngsiLdPanel.entityTypeCoreTerm')
    })
  })

  it('disables every control in a locked Pipeline', () => {
    renderPanel(() => null, {}, vi.fn(), true)

    expect(entityTypeInput()).toBeDisabled()
    expect(screen.getByRole('button', { name: 'geoPersistencePanel.changeDataStructure' })).toBeDisabled()
  })

  it('has no notification allowlist: the allowlist is a setting of the named API (R-49)', () => {
    renderPanel()

    expect(screen.queryByText('ngsiLdPanel.allowlist')).not.toBeInTheDocument()
    expect(screen.queryByPlaceholderText('https://*.example.org/')).not.toBeInTheDocument()
  })
})
