import { useMemo } from 'react'

import {
  type DatastructureVersion,
  type DatastructureVersionSummary,
  VERSION_INCREMENTS,
  type VersionIncrement,
} from '@/types/datastructures'
import { expectedVersionNumbers, nextVersionNumber } from '@/utils/datastructures'

export interface NewVersionIncrement {
  id: string
  versionIncrement: VersionIncrement
}

interface UseExpectedVersionNumbersInput {
  sortedVersions: DatastructureVersionSummary[]
  loadedVersions: Record<string, DatastructureVersion>
  pendingServerIds: Set<string>
  newVersionIncrements: NewVersionIncrement[]
}

export const useExpectedVersionNumbers = (input: UseExpectedVersionNumbersInput) => {
  const { sortedVersions, loadedVersions, pendingServerIds, newVersionIncrements } = input

  // A version created by the last save counts before the version list contains it.
  const savedVersionNumbers = useMemo(() => {
    const listedNumbers = sortedVersions.flatMap(version => (version.version ? [version.version] : []))
    const createdNumbers = [...pendingServerIds].flatMap(id => {
      const createdNumber = loadedVersions[id]?.version
      return createdNumber ? [createdNumber] : []
    })
    return [...listedNumbers, ...createdNumbers]
  }, [loadedVersions, pendingServerIds, sortedVersions])

  const expectedNumberById = useMemo(() => {
    const versionIncrements = newVersionIncrements.map(entry => entry.versionIncrement)
    const expectedNumbers = expectedVersionNumbers(savedVersionNumbers, versionIncrements)
    return new Map(newVersionIncrements.map((entry, index) => [entry.id, expectedNumbers[index]]))
  }, [newVersionIncrements, savedVersionNumbers])

  const nextVersionNumbers = useMemo(() => {
    const versionNumbers = [...savedVersionNumbers, ...expectedNumberById.values()]
    return {
      major: nextVersionNumber(versionNumbers, VERSION_INCREMENTS.MAJOR),
      minor: nextVersionNumber(versionNumbers, VERSION_INCREMENTS.MINOR),
    }
  }, [expectedNumberById, savedVersionNumbers])

  const isFirstVersion = savedVersionNumbers.length === 0 && newVersionIncrements.length === 0

  return { expectedNumberById, nextVersionNumbers, isFirstVersion }
}
