import { DatastructureEditor } from '@/components/datastructure-editor/DatastructureEditor'
import { UseMultiSessionReturn } from '@/components/datastructure-editor/types/session'

interface StructureDefinitionTabProps {
  isReadOnly: boolean
  isAvailable: boolean
  modelSessionManager: UseMultiSessionReturn
  dataStructureName?: string
  versionName?: string | null
  datastructureId?: string
}
export const StructureDefinitionTab = (props: StructureDefinitionTabProps) => {
  const { isReadOnly, isAvailable, modelSessionManager, dataStructureName, versionName, datastructureId } = props

  return (
    <DatastructureEditor
      isReadOnly={isReadOnly || isAvailable}
      modelSessionManager={modelSessionManager}
      isMultiSessionMode={false}
      dataStructureName={dataStructureName}
      versionName={versionName}
      datastructureId={datastructureId}
    />
  )
}
