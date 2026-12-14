import type { NgsiLdNodeData } from '../_types/nodes'

/** An NGSI-LD storage node is configured once it has an entity type of the storage. */
export const isNgsiLdNodeConfigured = (data: Pick<NgsiLdNodeData, 'entityTypeId'>): boolean => !!data.entityTypeId
