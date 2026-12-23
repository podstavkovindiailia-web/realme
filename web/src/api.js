async function request(method, url, { json, body } = {}) {
  let response
  try {
    response = await fetch(url, {
      method,
      headers: json ? { 'Content-Type': 'application/json' } : body ? { 'Content-Type': 'application/octet-stream' } : {},
      body: json ? JSON.stringify(json) : body,
    })
  } catch {
    throw new Error('Сервер недоступен')
  }
  const text = await response.text()
  const data = text && response.headers.get('Content-Type')?.includes('json') ? JSON.parse(text) : null
  if (!response.ok) {
    throw Object.assign(new Error(data?.message ?? `Ошибка сервера ${response.status}`), { status: response.status })
  }
  return data
}

export const outgoing = {
  create: (name) => request('POST', '/api/outgoing', { json: { name } }),
  addFile: (id, path, file) =>
    request('POST', `/api/outgoing/${id}/files?path=${encodeURIComponent(path)}`, { body: file }),
  uploadArchive: (id, file) => request('POST', `/api/outgoing/${id}/archive`, { body: file }),
  finish: (id, chunkSize) => request('POST', `/api/outgoing/${id}/finish`, { json: { chunkSize } }),
  info: (id) => request('GET', `/api/outgoing/${id}`),
  frames: async (id, indexes) => (await request('POST', `/api/outgoing/${id}/frames`, { json: { indexes } })).frames,
  remove: (id) => request('DELETE', `/api/outgoing/${id}`),
}

export const incoming = {
  list: () => request('GET', '/api/incoming'),
  remove: (id) => request('DELETE', `/api/incoming/${id}`),
  archiveUrl: (id) => `/api/incoming/${id}/archive`,
}
