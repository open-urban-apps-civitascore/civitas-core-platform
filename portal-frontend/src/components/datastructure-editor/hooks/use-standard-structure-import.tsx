'use client'

// Loads a published structure into the version it was selected in, also after a tab switch.

import { useReactFlow } from '@xyflow/react'
import { useTranslations } from 'next-intl'
import { createContext, type ReactNode, useCallback, useContext, useEffect, useRef, useState } from 'react'
import { toast } from 'sonner'

import {
  type PublishedStructureSummary,
  type PublishingSink,
  useGetPublishedStructure,
  useGetPublishedStructures,
} from '@/app/services/api/published-structures/clientRequests'

import { SchemaImportError } from '../services/jsonSchemaImportService'
import { mergeStructureIntoDiagram } from '../services/structureMergeService'
import { useActiveDiagram } from './use-active-diagram'
import { useCanvasActions } from './use-canvas-actions'
import { useReadOnly } from './use-read-only'

interface StandardStructureImport {
  groups: PublishingSink[]
  isLoading: boolean
  select: (candidate: PublishedStructureSummary) => void
}

const StandardStructureImportContext = createContext<StandardStructureImport>({
  groups: [],
  isLoading: false,
  select: () => {},
})

const useStandardStructureLoader = (): StandardStructureImport => {
  const { getSessionDiagram, mergeStructureIntoSession } = useCanvasActions()
  const t = useTranslations('datastructureEditor.loadStandard')
  const { isReadOnly } = useReadOnly()
  const { activeSessionId } = useActiveDiagram()
  const { fitView } = useReactFlow()

  const [selected, setSelected] = useState<PublishedStructureSummary | null>(null)
  const selectedKey = selected?.key ?? null
  // The key of the structure being merged.
  const merging = useRef<string | null>(null)
  const targetSessionId = useRef<string | null>(null)

  const sinks = useGetPublishedStructures({ isEnabled: !isReadOnly })
  const structure = useGetPublishedStructure({
    structureKey: selectedKey ?? undefined,
    isEnabled: Boolean(selectedKey),
  })

  const merge = useCallback(
    (document: Record<string, unknown>, source: PublishedStructureSummary, sessionId: string | null) => {
      // The pin is the URN of the published version.
      if (!source.urn) throw new Error(`the structure '${source.key}' has no published version`)
      const diagram = sessionId ? getSessionDiagram(sessionId) : null
      if (!sessionId || !diagram) {
        toast.warning(t('targetGone'))
        return
      }
      const result = mergeStructureIntoDiagram(diagram, document, { urn: source.urn, name: source.name })
      if (result.nodes.length === 0) {
        toast.warning(t('emptyStructure'))
        return
      }
      const isMerged = mergeStructureIntoSession(sessionId, {
        nodes: result.nodes,
        edges: result.edges,
        importedStructures: result.importedStructures,
      })
      if (!isMerged) {
        if (!isReadOnly) toast.warning(t('targetGone'))
        return
      }
      // The view moves to the loaded classes in the next frame.
      if (sessionId === activeSessionId) {
        const loaded = result.nodes.map(node => ({ id: node.id }))
        requestAnimationFrame(() => {
          void fitView({ nodes: loaded, padding: 0.2, duration: 400 })
        })
      }

      for (const renamed of result.renamed) {
        toast.warning(t('renamed', { from: renamed.from, to: renamed.to }))
      }
      toast.success(t('loaded'))
    },
    [activeSessionId, getSessionDiagram, isReadOnly, mergeStructureIntoSession, fitView, t],
  )

  useEffect(() => {
    // A failed request ends the selection.
    if (selected && structure.isError) {
      setSelected(null)
      return
    }
    const document = structure.data?.data
    // Placeholder data belongs to the previous selection.
    if (structure.isPlaceholderData) return
    if (!selected || !document || merging.current === selected.key) return
    merging.current = selected.key
    try {
      merge(document, selected, targetSessionId.current)
    } catch (error) {
      if (error instanceof SchemaImportError) {
        toast.error(t('unreadable', { construct: error.construct }))
      } else {
        console.error('loading a published structure failed', error)
        toast.error(t('error'))
      }
    } finally {
      setSelected(null)
      merging.current = null
    }
  }, [selected, structure.data, structure.isPlaceholderData, structure.isError, merge, t])

  const groups = sinks.data?.data ?? []
  const isLoading = sinks.isLoading || Boolean(selectedKey)

  const select = useCallback(
    (candidate: PublishedStructureSummary) => {
      targetSessionId.current = activeSessionId
      setSelected(candidate)
    },
    [activeSessionId],
  )

  return { groups, isLoading, select }
}

interface StandardStructureImportProviderProps {
  children: ReactNode
}

export const StandardStructureImportProvider = (props: StandardStructureImportProviderProps) => {
  const { children } = props
  const value = useStandardStructureLoader()
  return <StandardStructureImportContext.Provider value={value}>{children}</StandardStructureImportContext.Provider>
}

export const useStandardStructureImport = () => useContext(StandardStructureImportContext)
