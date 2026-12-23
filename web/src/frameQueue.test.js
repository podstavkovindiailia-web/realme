import { describe, expect, it } from 'vitest'
import { createFrameQueue, shuffledCycle } from './frameQueue.js'

const range = (n) => Array.from({ length: n }, (_, i) => i)
const sorted = (a) => [...a].sort((x, y) => x - y)

describe('shuffledCycle', () => {
  it('содержит каждый чанк ровно один раз и не по порядку', () => {
    const order = shuffledCycle(100)
    expect(sorted(order)).toEqual(range(100))
    expect(order).not.toEqual(range(100))
  })

  it('не повторяет подряд последний чанк прошлого круга', () => {
    for (let i = 0; i < 200; i++) expect(shuffledCycle(3, 1)[0]).not.toBe(1)
  })

  it('работает с одним чанком', () => expect(shuffledCycle(1, 0)).toEqual([0]))
})

describe('createFrameQueue', () => {
  const take = async (queue, n) => {
    const frames = []
    for (let i = 0; i < n; i++) frames.push(await queue.next())
    return frames
  }

  it('идёт по кругу: в каждом круге все чанки, порядок разный', async () => {
    const queue = createFrameQueue({ total: 120, batchSize: 50, fetchFrames: async (ix) => ix.map((i) => `f${i}`) })
    const frames = await take(queue, 360)
    const cycles = [1, 2, 3].map((c) => frames.filter((f) => f.cycle === c))
    for (const cycle of cycles) {
      expect(sorted(cycle.map((f) => f.index))).toEqual(range(120))
      expect(cycle.map((f) => f.position)).toEqual(range(120).map((i) => i + 1))
    }
    expect(cycles[0].map((f) => f.index)).not.toEqual(cycles[1].map((f) => f.index))
    expect(frames.every((f) => f.text === `f${f.index}`)).toBe(true)
  })

  it('каждый показ запрашивает новый текст, даже если чанк один', async () => {
    let n = 0
    const queue = createFrameQueue({ total: 1, fetchFrames: async (ix) => ix.map(() => `salt${n++}`) })
    expect(new Set((await take(queue, 5)).map((f) => f.text)).size).toBe(5)
  })

  it('после сбоя сети не теряет чанки', async () => {
    let calls = 0
    const queue = createFrameQueue({
      total: 20,
      batchSize: 5,
      fetchFrames: async (ix) => {
        if (calls++ % 2 === 0) throw new Error('сеть')
        return ix.map(String)
      },
    })
    const seen = []
    while (seen.length < 20) {
      try {
        seen.push((await queue.next()).index)
      } catch {
        // повторяем
      }
    }
    expect(sorted(seen)).toEqual(range(20))
  })
})
