import { Datasource } from '@/types/datasources'
import { Datastructure, DatastructureStatusType, DatastructureVersionSummary } from '@/types/datastructures'
import { HttpApiCallForm } from '@/types/httpApiCalls'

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
  savedDefaultVersion?: DatastructureVersionSummary | null
  savedApiCallVersions: NonNullable<Datasource['apiCallDataStructureVersions']>
}

// Key: tab versionKey. Includes unsaved API-call versions.
export const buildDatastructureVersionMeta = (input: BuildDatastructureVersionMetaInput) => {
  const { datastructures, defaultVersion, savedDefaultVersion, savedApiCallVersions } = input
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
  const savedVersions = savedApiCallVersions.map(({ dataStructureVersion }) => dataStructureVersion)
  if (savedDefaultVersion) savedVersions.unshift(savedDefaultVersion)
  for (const savedVersion of savedVersions) {
    meta.set(`${savedVersion.dataStructureId}/${savedVersion.id}`, {
      name: names.get(savedVersion.dataStructureId),
      version: savedVersion.version,
      status: savedVersion.dataStructureVersionStatus,
    })
  }
  if (defaultVersion) {
    const known = meta.get(defaultVersion.versionKey)
    meta.set(defaultVersion.versionKey, {
      name: defaultVersion.name ?? known?.name,
      version: defaultVersion.version ?? known?.version,
      status: defaultVersion.status ?? known?.status,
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

interface BuildDatastructureTabsInput {
  defaultDatastructureId: string | null
  defaultVersionId: string | null
  apiCalls: Pick<HttpApiCallForm, 'dataStructureVersionId'>[]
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

// One tab per distinct version, default first.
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
