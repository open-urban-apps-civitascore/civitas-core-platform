import { RowSelectionState } from '@tanstack/react-table'
import { useTranslations } from 'next-intl'
import { useEffect, useState } from 'react'

import { useGetDatastructureVersion } from '@/app/services/api/datastructures/versions/clientRequests'
import type { VersionInfoSectionProps } from '@/components/datastructure-editor/components/info-panel/VersionInfoSection'
import { DatastructureEditor } from '@/components/datastructure-editor/DatastructureEditor'
import { useMultiSessionManager } from '@/components/datastructure-editor/hooks/use-multi-session-manager'
import { GuardedLink } from '@/components/guarded-link/GuardedLink'
import { InfoBox } from '@/components/text-box/TextBox'
import { usePermissions } from '@/hooks/use-permissions'
import { ASSIGNMENT_SCOPE_TYPES } from '@/types/assignments'
import { PERMISSION_NAMES } from '@/types/currentUser'
import { DatastructureVersion } from '@/types/datastructures'
import {
  buildSessionFromVersion,
  datastructureVersionOriginLabel,
  getDatastructureVersionOrigin,
} from '@/utils/datastructures'

import { DataModelImportModal } from './DataModelImportModal'

interface DatastructureTabProps {
  datasourceTitle: string
  selectedVersionId: string | null
  isReadOnly: boolean
  isDatasourceInUseByReleased: boolean
  isDatasourceReleased: boolean
  onSelectDatastructureVersion: (selection: RowSelectionState) => void
}
export const DatastructureTab = (props: DatastructureTabProps) => {
  const {
    datasourceTitle,
    selectedVersionId,
    isReadOnly,
    isDatasourceInUseByReleased,
    isDatasourceReleased,
    onSelectDatastructureVersion,
  } = props
  const t = useTranslations('datasources.dataModel.placeholder')
  const tRestricted = useTranslations('datasources.dataModel.restricted')
  const tDataModel = useTranslations('datasources.dataModel')
  const tVersions = useTranslations('datastructureVersions')
  const canImport = !isDatasourceInUseByReleased && !isDatasourceReleased && !isReadOnly
  const [isImportDatastructureModalOpen, setIsImportDatastructureModalOpen] = useState(false)

  // Parse the composite "datastructureId/versionId" prop
  const [selectedDatastructureId, selectedDatastructureVersionId] = selectedVersionId?.split('/') ?? [null, null]

  const { hasScopedPermission } = usePermissions()
  const canReadSelectedDatastructure =
    !!selectedDatastructureId &&
    hasScopedPermission(
      PERMISSION_NAMES.DATASTRUCTURE_READ,
      ASSIGNMENT_SCOPE_TYPES.DATASTRUCTURE,
      selectedDatastructureId,
    )
  const isSelectedDatastructureRestricted = !!selectedDatastructureVersionId && !canReadSelectedDatastructure

  // Fetch the full version data (needed for model/styles)
  const { data: datastructureVersionData } = useGetDatastructureVersion({
    datastructureId: selectedDatastructureId || '',
    versionId: selectedDatastructureVersionId || '',
    isEnabled: !!selectedDatastructureVersionId && canReadSelectedDatastructure,
  })

  const [datastructureVersion, setDatastructureVersion] = useState<DatastructureVersion | null>(null)

  useEffect(() => {
    if (!selectedDatastructureVersionId || !canReadSelectedDatastructure) {
      setDatastructureVersion(null)
    } else {
      setDatastructureVersion(datastructureVersionData?.data || null)
    }
  }, [selectedDatastructureVersionId, canReadSelectedDatastructure, datastructureVersionData?.data])

  const [initialSession] = useState(() => buildSessionFromVersion(null))
  const modelSessionManager = useMultiSessionManager({ initialSession })
  const { activeSessionId, activeSession, setSession } = modelSessionManager

  useEffect(() => {
    if (!activeSessionId) return
    setSession(activeSessionId, buildSessionFromVersion(datastructureVersion, activeSessionId, activeSession?.created))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [datastructureVersion])

  const handleImportFromDatastructure = () => {
    setIsImportDatastructureModalOpen(true)
  }

  const handleSelectVersion = (selection: RowSelectionState) => {
    onSelectDatastructureVersion(selection)
    setIsImportDatastructureModalOpen(false)
  }

  const versionInfoSectionProps: VersionInfoSectionProps | undefined = datastructureVersion
    ? {
        datastructureName: datastructureVersion.dataStructure.name,
        version: datastructureVersion.version,
        description: datastructureVersion.description ?? '',
        status: datastructureVersion.dataStructureVersionStatus,
        origin: datastructureVersionOriginLabel(getDatastructureVersionOrigin(datastructureVersion), tVersions),
        isInUse: datastructureVersion.inUse ?? false,
        isInUseByReleased: datastructureVersion.inUseByReleased ?? false,
      }
    : undefined

  const DatastructureCanvasPlaceholder = (
    <div className="text-center">
      <p className="text-xl text-foreground font-semibold mb-2">{t('title')}</p>
      <p className="text-muted-foreground text-sm mb-6">{t('description1')}</p>
      <p className="text-muted-foreground text-sm font-bold mb-2">{t('noDatastructures')}</p>
      <ol className="list-decimal list-inside text-center">
        <li className="text-muted-foreground text-sm">{t('creationSteps.step1')}</li>
        <li className="text-muted-foreground text-sm">
          {t.rich('creationSteps.step2', {
            link: chunks => (
              <GuardedLink className="underline" href="/datastructures">
                {chunks}
              </GuardedLink>
            ),
          })}
        </li>
        <li className="text-muted-foreground text-sm">{t('creationSteps.step3')}</li>
      </ol>
    </div>
  )

  const RestrictedPlaceholder = (
    <div className="text-center">
      <p className="text-xl text-foreground font-semibold mb-2">{tRestricted('title')}</p>
      <p className="text-muted-foreground text-sm">{tRestricted('description')}</p>
    </div>
  )

  return (
    <div className="flex h-full flex-col gap-4">
      {isDatasourceReleased && !isReadOnly && <InfoBox text={tDataModel('availableInfo')} />}
      <DatastructureEditor
        className="min-h-0"
        isReadOnly={true}
        modelSessionManager={modelSessionManager}
        isMultiSessionMode={false}
        placeHolder={isSelectedDatastructureRestricted ? RestrictedPlaceholder : DatastructureCanvasPlaceholder}
        versionInfoSectionProps={versionInfoSectionProps}
        savedStatus={datastructureVersion?.dataStructureVersionStatus}
        hasBottomBar={false}
        onImportFromDatastructure={canImport ? handleImportFromDatastructure : undefined}
      />
      <DataModelImportModal
        datasourceTitle={datasourceTitle}
        open={isImportDatastructureModalOpen}
        selectedVersion={selectedVersionId}
        onSelectVersion={handleSelectVersion}
        onOpenChange={() => setIsImportDatastructureModalOpen(false)}
      />
    </div>
  )
}
