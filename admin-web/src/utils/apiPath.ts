export function resolveApiBase(configuredBase = import.meta.env.VITE_API_BASE, appBase = import.meta.env.BASE_URL) {
  const configured = String(configuredBase || '').trim()
  if (configured) return configured.replace(/\/+$/, '')
  return String(appBase || '/').startsWith('/test/') ? '/test-api/api' : '/api'
}

export function resolveApiPath(path: string, base = resolveApiBase()) {
  const value = String(path || '').trim()
  if (/^https?:\/\//i.test(value)) return value
  const normalizedBase = String(base || '/api').replace(/\/+$/, '')
  const suffix = value.replace(/^\/?api(?=\/|$)/, '').replace(/^\/+/, '')
  return suffix ? `${normalizedBase}/${suffix}` : normalizedBase
}
