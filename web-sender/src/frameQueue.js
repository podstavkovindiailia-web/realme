/** Все номера от 0 до total-1 в случайном порядке. */
export function shuffle(total, random = Math.random) {
  const order = Array.from({ length: total }, (_, i) => i)
  for (let i = total - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1))
    ;[order[i], order[j]] = [order[j], order[i]]
  }
  return order
}

/** Доля повторов среди показанных QR. */
export const REPEAT_SHARE = 0.1

/**
 * Один круг показа. Каждый чанк встречается хотя бы раз, иначе передача могла бы не закончиться,
 * а между ними в случайных местах стоят повторы и шум.
 *
 * kind: 'chunk' | 'repeat' | 'noise'; у шума index = null; position — сколько разных чанков уже показано в круге.
 */
export function chaoticCycle(total, noiseShare, random = Math.random) {
  const frames = []
  shuffle(total, random).forEach((index, shown) => {
    for (;;) {
      const dice = random()
      if (dice < noiseShare) frames.push({ kind: 'noise', index: null, position: shown })
      else if (dice < noiseShare + REPEAT_SHARE)
        frames.push({ kind: 'repeat', index: Math.floor(random() * total), position: shown })
      else break
    }
    frames.push({ kind: 'chunk', index, position: shown + 1 })
  })
  return frames
}

/**
 * Бесконечная очередь кадров, круг за кругом. Тексты запрашиваются у сервера пачками заранее,
 * чтобы показ не ждал сети. noiseShare — функция: новое значение действует со следующего круга.
 */
export function createFrameQueue({ total, noiseShare, fetchFrames, batchSize = 50, random = Math.random }) {
  const ready = []
  let planned = []
  let cycle = 0
  let failed = null // пачка, которую не удалось загрузить: её чанки не должны выпасть из круга
  let loading = null

  function takeBatch() {
    if (!planned.length) {
      cycle++
      planned = chaoticCycle(total, noiseShare(), random).map((frame) => ({ ...frame, cycle }))
    }
    return planned.splice(0, batchSize)
  }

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
    /** Следующий кадр: { kind, index, cycle, position, text }. */
    async next() {
      while (!ready.length) await load()
      const frame = ready.shift()
      if (ready.length < batchSize / 2) load().catch(() => {}) // ошибка повторится и всплывёт, когда кадры кончатся
      return frame
    },
  }
}
