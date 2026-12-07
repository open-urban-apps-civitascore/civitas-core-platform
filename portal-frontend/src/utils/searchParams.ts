// Changes one parameter of the URL without a navigation, only if its value differs.
export const replaceSearchParam = (name: string, value: string) => {
  const params = new URLSearchParams(window.location.search)
  if (params.get(name) === value) return
  params.set(name, value)
  window.history.replaceState(null, '', `${window.location.pathname}?${params.toString()}`)
}
