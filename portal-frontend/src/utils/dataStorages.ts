import { DataSink, DATASINK_STATUS, DataSinkTable, DataSinkType } from '@/types/datasinks'

/** A Data storage is active while it is not scheduled for deletion. */
export const isActiveDataSink = (dataSink: DataSink): boolean =>
  dataSink.status !== DATASINK_STATUS.SCHEDULED_FOR_DELETION

/**
 * The Data storage of a type, including one that is scheduled for deletion. A Dataset has at most
 * one storage per type, so there is never more than one match.
 */
export const dataSinkOfType = (dataSinks: DataSink[], type: DataSinkType): DataSink | undefined =>
  dataSinks.find(dataSink => dataSink.dataSinkType === type)

/** The active Data storage of a type, or undefined when none is active. */
export const activeDataSinkOfType = (dataSinks: DataSink[], type: DataSinkType): DataSink | undefined =>
  dataSinks.find(dataSink => dataSink.dataSinkType === type && isActiveDataSink(dataSink))

/** The tables of a Data storage that are not scheduled for deletion. */
export const activeTablesOf = (dataSink: DataSink | undefined): DataSinkTable[] =>
  (dataSink?.configuration.tables ?? []).filter(table => table.status !== DATASINK_STATUS.SCHEDULED_FOR_DELETION)

/** The table of a Data storage with the given id, or undefined. */
export const tableOfId = (dataSink: DataSink | undefined, tableId: string): DataSinkTable | undefined =>
  dataSink?.configuration.tables.find(table => table.id === tableId)
