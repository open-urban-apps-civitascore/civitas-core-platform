import { Datastructure, DatastructureStatusType, DatastructureVersionSummary } from '@/types/datastructures'

// Key of the default tab when the Data source has no Data structure assigned yet.
export const DEFAULT_TAB_KEY = '__default__'

export interface DatastructureVersionMeta {
  name?: string
  version?: string | null
  status?: DatastructureStatusType
}

interface BuildDatastructureVersionMetaInput {
  // The Data structures in use, with all their versions.
  datastructures: Datastructure[]
  defaultVersion?: DatastructureVersionMeta & { versionKey: string }
  savedApiCallVersions: { dataStructureVersion: DatastructureVersionSummary }[]
}

// Key: tab `versionKey`. Also covers versions that an API call names but the Data source has not saved yet.
export const buildDatastructureVersionMeta = (input: BuildDatastructureVersionMetaInput) => {
  const { datastructures, defaultVersion, savedApiCallVersions } = input
  const meta = new Map<string, DatastructureVersionMeta>()
  const names = new Map(datastructures.map(datastructure => [datastructure.id, datastructure.name]))
  for (const datastructure of datastructures) {
    for (const version of datastructure.dataStructureVersions) {
      meta.set(`${datastructure.id}/${version.id}`, {
        name: datastructure.name,
        version: version.version,
        status: version.dataStructureVersionStatus,
      })
    }
  }
  if (defaultVersion) {
    const listed = meta.get(defaultVersion.versionKey)
    meta.set(defaultVersion.versionKey, {
      name: defaultVersion.name ?? listed?.name,
      version: defaultVersion.version ?? listed?.version,
      status: defaultVersion.status ?? listed?.status,
    })
  }
  for (const { dataStructureVersion } of savedApiCallVersions) {
    meta.set(`${dataStructureVersion.dataStructureId}/${dataStructureVersion.id}`, {
      name: names.get(dataStructureVersion.dataStructureId),
      version: dataStructureVersion.version,
      status: dataStructureVersion.dataStructureVersionStatus,
    })
  }
  return meta
}

export interface DatastructureTabInfo {
  // `${datastructureId}/${versionId}`, or DEFAULT_TAB_KEY for an empty default tab.
  versionKey: string
  datastructureId: string | null
  versionId: string | null
  isDefault: boolean
  // Indexes of the API calls that use this tab's Data structure.
  apiCallIndexes: number[]
}

interface ApiCallVersion {
  dataStructureVersionId?: string | null
}

interface BuildDatastructureTabsInput {
  defaultDatastructureId: string | null
  defaultVersionId: string | null
  apiCalls: ApiCallVersion[]
  // Key: id of an API call's Data structure version. Value: id of its Data structure.
  apiCallDataStructureIds: ReadonlyMap<string, string>
}

export interface AssignTabVersionActions {
  setDefaultVersion: (versionId: string | null, datastructureId: string | null) => void
  setApiCallVersion: (apiCallIndex: number, versionId: string | null) => void
  rememberDatastructure: (versionId: string, datastructureId: string) => void
}

// A null versionId removes the assignment; the API calls of the tab then use the default again.
export const assignTabVersion = (
  tab: DatastructureTabInfo,
  versionId: string | null,
  datastructureId: string | null,
  actions: AssignTabVersionActions,
) => {
  if (tab.isDefault) {
    actions.setDefaultVersion(versionId, datastructureId)
    return
  }
  for (const apiCallIndex of tab.apiCallIndexes) {
    actions.setApiCallVersion(apiCallIndex, versionId)
  }
  if (versionId && datastructureId) actions.rememberDatastructure(versionId, datastructureId)
}

// One tab per distinct Data structure version: the Data source default first, then one for each
// other version an API call uses. Deduplicated by version id.
export const buildDatastructureTabs = (input: BuildDatastructureTabsInput): DatastructureTabInfo[] => {
  const { defaultDatastructureId, defaultVersionId, apiCalls, apiCallDataStructureIds } = input

  const defaultVersionKey =
    defaultDatastructureId && defaultVersionId ? `${defaultDatastructureId}/${defaultVersionId}` : DEFAULT_TAB_KEY
  const defaultTab: DatastructureTabInfo = {
    versionKey: defaultVersionKey,
    datastructureId: defaultDatastructureId,
    versionId: defaultVersionId,
    isDefault: true,
    apiCallIndexes: [],
  }
  const tabs: DatastructureTabInfo[] = [defaultTab]

  apiCalls.forEach((apiCall, index) => {
    const versionId = apiCall.dataStructureVersionId
    if (!versionId || versionId === defaultVersionId) {
      defaultTab.apiCallIndexes.push(index)
      return
    }
    const datastructureId = apiCallDataStructureIds.get(versionId)
    if (!datastructureId) return

    const existingTab = tabs.find(tab => tab.versionId === versionId)
    if (existingTab) {
      existingTab.apiCallIndexes.push(index)
      return
    }
    tabs.push({
      versionKey: `${datastructureId}/${versionId}`,
      datastructureId,
      versionId,
      isDefault: false,
      apiCallIndexes: [index],
    })
  })

  return tabs
}
