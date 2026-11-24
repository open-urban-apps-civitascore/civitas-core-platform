'use client'

/**
 * Loads a structure the platform publishes and merges it into the version it was selected in.
 *
 * It lives above the tabs, so a selection outlives a tab switch while its document loads. The menu
 * that offers the structures is ImportMenu.
 */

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
  // The document arrives after the click. The guard keeps a re-render from merging it twice.
  const merging = useRef<string | null>(null)
  const targetSessionId = useRef<string | null>(null)

  const sinks = useGetPublishedStructures({ isEnabled: !isReadOnly })
  const structure = useGetPublishedStructure({
    structureKey: selectedKey ?? undefined,
    isEnabled: Boolean(selectedKey),
  })

  const merge = useCallback(
    (document: Record<string, unknown>, source: PublishedStructureSummary, sessionId: string | null) => {
      // The version is pinned, not the identity: a later version of the structure must leave a
      // Data structure that took an earlier one untouched.
      // The menu offers only published structures. A pin without a version would name nothing.
      if (!source.urn) throw new Error(`the structure '${source.key}' has no published version`)
      const diagram = sessionId ? getSessionDiagram(sessionId) : null
      if (!sessionId || !diagram) {
        toast.warning(t('targetGone'))
        return
      }
      const result = mergeStructureIntoDiagram(diagram, document, { urn: source.urn, name: source.name })
      if (result.nodes.length === 0) {
        // Nothing was loaded. Saying otherwise would send the modeller looking for classes that
        // are not there, and a pin for it would record a structure the diagram does not hold.
        toast.warning(t('emptyStructure'))
        return
      }
      // The root flag needs no call of its own: it is on the element the merge answers.
      const isMerged = mergeStructureIntoSession(sessionId, {
        nodes: result.nodes,
        edges: result.edges,
        importedStructures: result.importedStructures,
      })
      if (!isMerged) {
        if (!isReadOnly) toast.warning(t('targetGone'))
        return
      }
      // The loaded classes are placed clear of what is already drawn, which puts them outside the
      // view the modeller is looking at. Showing them is the point of the click, so the canvas
      // moves to them — after the frame in which React Flow learns about them.
      if (sessionId === activeSessionId) {
        const loaded = result.nodes.map(node => ({ id: node.id }))
        requestAnimationFrame(() => {
          void fitView({ nodes: loaded, padding: 0.2, duration: 400 })
        })
      }

      // A renamed class is not a failure, but the modeller has to learn that the name moved.
      for (const renamed of result.renamed) {
        toast.warning(t('renamed', { from: renamed.from, to: renamed.to }))
      }
      toast.success(t('loaded'))
    },
    [activeSessionId, getSessionDiagram, isReadOnly, mergeStructureIntoSession, fitView, t],
  )

  useEffect(() => {
    // A failed request ends the selection; otherwise the menu would wait for it forever.
    if (selected && structure.isError) {
      setSelected(null)
      return
    }
    const document = structure.data?.data
    // Placeholder data is the answer to the previous selection, kept while this one loads. Merging
    // it would put the wrong structure into the diagram.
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

export const StandardStructureImportProvider = ({ children }: { children: ReactNode }) => {
  const value = useStandardStructureLoader()
  return <StandardStructureImportContext.Provider value={value}>{children}</StandardStructureImportContext.Provider>
}

export const useStandardStructureImport = () => useContext(StandardStructureImportContext)
