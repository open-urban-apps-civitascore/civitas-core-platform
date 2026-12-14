/**
 * The ports a FROST sink offers.
 *
 * The set of ports is not declared here. It is read from the sink-node schema (`SinkNodeSchema`),
 * which the generator emits from the CORE Pipeline schema — the single source of truth the backend
 * validates against too. A port added there appears in the editor without a change in this file;
 * what this file adds is the grouping by logic class, which decides the order of the list.
 *
 * The prose for each port — what it writes, what it costs, which references it expects — lives in
 * the message catalogue like every other label in the editor.
 */

import { SinkNodeSchema } from '@/generated/core/pipeline'

/** The port values the schema publishes. */
export const FROST_SINK_PORTS = SinkNodeSchema.shape.port.unwrap().options

export type FrostSinkPort = (typeof FROST_SINK_PORTS)[number]

/** The logic classes the list groups by, in the order the groups appear. */
export const FROST_PORT_LOGIC = ['ownKey', 'parentReference', 'composite'] as const

export type FrostPortLogic = (typeof FROST_PORT_LOGIC)[number]

/**
 * Which logic class a port belongs to. A port the schema publishes but this map does not know falls
 * into the last group rather than disappearing from the list: an unselectable port would look like
 * a platform that cannot write it.
 */
const LOGIC_BY_PORT: Partial<Record<FrostSinkPort, FrostPortLogic>> = {
  Things: 'ownKey',
  Datastream: 'composite',
  Observations: 'parentReference',
  ThingTree: 'composite',
}

export const logicOf = (port: FrostSinkPort): FrostPortLogic => LOGIC_BY_PORT[port] ?? 'composite'

/** The ports of one logic class, in the order the schema declares them. */
export const portsOfLogic = (logic: FrostPortLogic): FrostSinkPort[] =>
  FROST_SINK_PORTS.filter(port => logicOf(port) === logic)

/** Whether a stored value names a port the schema publishes. */
export const isFrostSinkPort = (value: unknown): value is FrostSinkPort =>
  typeof value === 'string' && (FROST_SINK_PORTS as readonly string[]).includes(value)

/**
 * The Datastream fields that start a create. These are the Datastream create fields of the
 * config-adapter's STA target catalog, without Sensor and ObservedProperty: the compiler treats a
 * Mapping as a create only when one of these fields is mapped. A Mapping with only the references
 * and Observations appends to an existing Datastream.
 */
const DATASTREAM_CREATE_INTENT_FIELDS = [
  'name',
  'description',
  'observationType',
  'unitOfMeasurement.name',
  'unitOfMeasurement.symbol',
  'unitOfMeasurement.definition',
] as const

/** Fields needed when a Mapping can create a Datastream, beyond its lookup references. */
export interface FrostCreateRequirements {
  /** Mapped paths at or below one of these paths mean that the Mapping can create a Datastream. */
  createIntentPaths: readonly string[]
  /** Optional classes whose required fields apply only to a create. */
  requiredContainerPaths: readonly string[]
  /** Required fields of an always-present class that apply only to a create. */
  createOnlyRequiredPaths: readonly string[]
}

const createIntentPathsBelow = (rootPath: string): string[] =>
  DATASTREAM_CREATE_INTENT_FIELDS.map(field => `${rootPath}.${field}`)

export const FROST_CREATE_REQUIREMENTS: Partial<Record<FrostSinkPort, FrostCreateRequirements>> = {
  Datastream: {
    createIntentPaths: createIntentPathsBelow('$'),
    requiredContainerPaths: ['$.Sensor', '$.ObservedProperty'],
    // The Datastream is the record class, so its create fields are not under an optional class.
    createOnlyRequiredPaths: createIntentPathsBelow('$'),
  },
  ThingTree: {
    createIntentPaths: createIntentPathsBelow('$.Datastreams[]'),
    requiredContainerPaths: ['$.Datastreams[].Sensor', '$.Datastreams[].ObservedProperty'],
    // The Datastream is an optional class here, and the editor activates it when it is mapped.
    createOnlyRequiredPaths: [],
  },
}

/** Which conditional required fields apply to the current Mapping. */
export interface CreateRequirementState {
  /** Optional classes whose required fields apply. */
  activeContainers: readonly string[]
  /** Required fields that do not apply, because the Mapping cannot create a Datastream. */
  inactiveRequiredPaths: readonly string[]
}

const NO_CREATE_REQUIREMENTS: CreateRequirementState = { activeContainers: [], inactiveRequiredPaths: [] }

/** A path is at or below a parent object field, or is the parent of a field. */
const touchesPath = (connected: string, path: string): boolean =>
  connected === path || connected.startsWith(`${path}.`) || path.startsWith(`${connected}.`)

/** Activate the creation fields when a Mapping maps one of the fields that start a create. */
export const createRequirementState = (
  requirements: FrostCreateRequirements | undefined,
  connectedPaths: readonly string[] | undefined,
): CreateRequirementState => {
  if (!requirements) return NO_CREATE_REQUIREMENTS
  const isCreateIntent = (connectedPaths ?? []).some(connected =>
    requirements.createIntentPaths.some(path => touchesPath(connected, path)),
  )
  return isCreateIntent
    ? { activeContainers: requirements.requiredContainerPaths, inactiveRequiredPaths: [] }
    : { activeContainers: [], inactiveRequiredPaths: requirements.createOnlyRequiredPaths }
}
