import type { DatastructureVersion } from '@/types/datastructures'

import type { SchemaTree } from '../_types'
import { ModelResolutionError, modelToSchemaTree } from './modelAdapter'

export interface VersionSchemaTree {
  readonly tree: SchemaTree
  /** The persisted model exists but is structurally unresolvable, so the tree is empty. */
  readonly isModelBroken: boolean
}

/**
 * Reads the persisted JSON-Schema model, the artifact the engine adapters interpret. A version
 * without a model, or with an unresolvable one, gives an empty tree. Only
 * {@link ModelResolutionError} is caught; walker bugs propagate.
 */
export const versionToSchemaTree = (
  version: (Pick<DatastructureVersion, 'model'> & Partial<Pick<DatastructureVersion, 'version'>>) | undefined,
  fallbackName: string,
): VersionSchemaTree => {
  const treeVersion = version?.version ?? null
  let isModelBroken = false
  if (version?.model) {
    try {
      return {
        tree: { ...modelToSchemaTree(version.model, fallbackName), version: treeVersion },
        isModelBroken: false,
      }
    } catch (error) {
      if (!(error instanceof ModelResolutionError)) throw error
      isModelBroken = true
      console.warn(`mapping editor: model of '${fallbackName}' unresolvable`, error)
    }
  }
  return { tree: { name: fallbackName, fields: [], version: treeVersion }, isModelBroken }
}
