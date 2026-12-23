async function request(method, url) {
  let response
  try {
    response = await fetch(url, { method })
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

export const incoming = {
  list: () => request('GET', '/api/incoming'),
  remove: (id) => request('DELETE', `/api/incoming/${id}`),
  archiveUrl: (id) => `/api/incoming/${id}/archive`,
}
