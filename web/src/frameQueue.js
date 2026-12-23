/** Все номера от 0 до total-1 в случайном порядке. Круг не начинается с чанка, которым закончился прошлый. */
export function shuffledCycle(total, previous = -1, random = Math.random) {
  const order = Array.from({ length: total }, (_, i) => i)
  for (let i = total - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1))
    ;[order[i], order[j]] = [order[j], order[i]]
  }
  if (total > 1 && order[0] === previous) [order[0], order[total - 1]] = [order[total - 1], order[0]]
  return order
}

/**
 * Бесконечная очередь кадров: круг за кругом, в каждом круге каждый чанк ровно один раз и в новом порядке.
 * Тексты запрашиваются у сервера пачками заранее, чтобы показ не ждал сети.
 */
export function createFrameQueue({ total, fetchFrames, batchSize = 50, random = Math.random }) {
  const ready = []
  let order = []
  let cycle = 0
  let last = -1
  let loading = null

  function takeBatch() {
    if (!order.length) {
      order = shuffledCycle(total, last, random)
      last = order[total - 1]
      cycle++
    }
    const start = total - order.length
    return order.splice(0, batchSize).map((index, i) => ({ index, cycle, position: start + i + 1 }))
  }

  let failed = null // пачка, которую не удалось загрузить: её чанки не должны выпасть из круга

  function load() {
    loading ??= (async () => {
      const batch = failed ?? takeBatch()
      failed = batch
      const texts = await fetchFrames(batch.map((frame) => frame.index))
      failed = null
      batch.forEach((frame, i) => ready.push({ ...frame, text: texts[i] }))
    })().finally(() => (loading = null))
    return loading
  }

  return {
    /** Следующий кадр: { index, cycle, position, text }. */
    async next() {
      while (!ready.length) await load()
      const frame = ready.shift()
      if (ready.length < batchSize / 2) load().catch(() => {}) // ошибка повторится и всплывёт, когда кадры кончатся
      return frame
    },
  }
}
