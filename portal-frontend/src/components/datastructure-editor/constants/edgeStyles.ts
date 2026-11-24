// The preview of a new relation and a selected edge have the same blue.
export const SELECTED_EDGE_COLOR = '#0066cc'

// The dashed line that follows the pointer while a relation is drawn.
export const CONNECTION_LINE_STYLE = { stroke: SELECTED_EDGE_COLOR, strokeWidth: 2, strokeDasharray: '6 4' }

// Edge/Relationship styling
export const RELATIONSHIP_STYLES = {
  association: {
    stroke: '#333333',
    strokeWidth: 1,
  },
  aggregation: {
    stroke: '#333333',
    strokeWidth: 1,
  },
  composition: {
    stroke: '#333333',
    strokeWidth: 1,
  },
  inheritance: {
    stroke: '#333333',
    strokeWidth: 1,
  },
  realization: {
    stroke: '#333333',
    strokeWidth: 1,
    strokeDasharray: '5,5',
  },
  dependency: {
    stroke: '#666666',
    strokeWidth: 1,
    strokeDasharray: '3,3',
  },
}
