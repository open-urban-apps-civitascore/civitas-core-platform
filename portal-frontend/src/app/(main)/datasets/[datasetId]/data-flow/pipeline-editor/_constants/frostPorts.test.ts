import { FrostDataSinkSchema } from '@/generated/core/datasink'

import {
  createRequirementState,
  FROST_CREATE_REQUIREMENTS,
  FROST_PORT_LOGIC,
  FROST_SINK_PORTS,
  isFrostSinkPort,
  logicOf,
  portsOfLogic,
} from './frostPorts'

describe('frostPorts', () => {
  it('takes the set of ports from the generated schema', () => {
    // The editor keeps no list of its own: the CORE DataSink schema publishes the ports, and the
    // backend validates against the same document.
    expect(FROST_SINK_PORTS).toEqual(FrostDataSinkSchema.shape.port.unwrap().options)
  })

  it('sorts every port into a logic class', () => {
    for (const port of FROST_SINK_PORTS) {
      expect(FROST_PORT_LOGIC).toContain(logicOf(port))
    }
  })

  it('lists every port in exactly one group', () => {
    const grouped = FROST_PORT_LOGIC.flatMap(logic => portsOfLogic(logic))

    // A port the schema publishes but no group claims would vanish from the list, and the modeller
    // would read that as a platform that cannot write it.
    expect([...grouped].sort()).toEqual([...FROST_SINK_PORTS].sort())
  })

  it('recognises a stored value that names a port', () => {
    expect(isFrostSinkPort('ThingTree')).toBe(true)
    expect(isFrostSinkPort('Everything')).toBe(false)
    expect(isFrostSinkPort(undefined)).toBe(false)
  })

  it('groups the Datastream port with the ports that write more than one entity', () => {
    expect(logicOf('Datastream')).toBe('composite')
  })

  const DATASTREAM_ROOT_CREATE_FIELDS = [
    '$.name',
    '$.description',
    '$.observationType',
    '$.unitOfMeasurement.name',
    '$.unitOfMeasurement.symbol',
    '$.unitOfMeasurement.definition',
  ]

  it('keeps creation fields inactive for a Datastream reference mapping', () => {
    expect(
      createRequirementState(FROST_CREATE_REQUIREMENTS.Datastream, [
        '$.properties.reference',
        '$.properties.thingReference',
      ]),
    ).toEqual({ activeContainers: [], inactiveRequiredPaths: DATASTREAM_ROOT_CREATE_FIELDS })
  })

  it('keeps creation fields inactive when a Datastream Mapping only appends Observations', () => {
    // The compiler deploys this Mapping without a create set, so the editor must not ask for one.
    expect(
      createRequirementState(FROST_CREATE_REQUIREMENTS.Datastream, [
        '$.properties.reference',
        '$.properties.thingReference',
        '$.Observations[].result',
        '$.Observations[].phenomenonTime',
      ]),
    ).toEqual({ activeContainers: [], inactiveRequiredPaths: DATASTREAM_ROOT_CREATE_FIELDS })
  })

  it('keeps creation fields inactive when a Datastream Mapping only updates the Sensor', () => {
    expect(
      createRequirementState(FROST_CREATE_REQUIREMENTS.Datastream, ['$.properties.reference', '$.Sensor.name']),
    ).toEqual({ activeContainers: [], inactiveRequiredPaths: DATASTREAM_ROOT_CREATE_FIELDS })
  })

  it.each(DATASTREAM_ROOT_CREATE_FIELDS)('activates all creation fields when %s is mapped', path => {
    expect(createRequirementState(FROST_CREATE_REQUIREMENTS.Datastream, ['$.properties.reference', path])).toEqual({
      activeContainers: ['$.Sensor', '$.ObservedProperty'],
      inactiveRequiredPaths: [],
    })
  })

  it('activates the ThingTree Datastream fields when a Datastream create field is mapped', () => {
    expect(
      createRequirementState(FROST_CREATE_REQUIREMENTS.ThingTree, [
        '$.properties.reference',
        '$.Datastreams[].properties.reference',
        '$.Datastreams[].name',
      ]),
    ).toEqual({
      activeContainers: ['$.Datastreams[].Sensor', '$.Datastreams[].ObservedProperty'],
      inactiveRequiredPaths: [],
    })
  })

  it('does not activate ThingTree Datastream fields for a Thing-only Mapping', () => {
    expect(createRequirementState(FROST_CREATE_REQUIREMENTS.ThingTree, ['$.name', '$.properties.reference'])).toEqual({
      activeContainers: [],
      inactiveRequiredPaths: [],
    })
  })

  it('does not activate ThingTree Datastream fields for a Mapping that only appends Observations', () => {
    expect(
      createRequirementState(FROST_CREATE_REQUIREMENTS.ThingTree, [
        '$.properties.reference',
        '$.Datastreams[].properties.reference',
        '$.Datastreams[].Observations[].result',
      ]),
    ).toEqual({ activeContainers: [], inactiveRequiredPaths: [] })
  })
})
