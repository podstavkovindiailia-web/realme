import { describe, expect, it } from 'vitest'
import { chaoticCycle, createFrameQueue } from './frameQueue.js'

const range = (n) => Array.from({ length: n }, (_, i) => i)
const sorted = (a) => [...a].sort((x, y) => x - y)
const ofKind = (frames, kind) => frames.filter((f) => f.kind === kind)

describe('chaoticCycle', () => {
  it('показывает каждый чанк и не по порядку', () => {
    const chunks = ofKind(chaoticCycle(200, 0.2), 'chunk')
    expect(sorted(chunks.map((f) => f.index))).toEqual(range(200))
    expect(chunks.map((f) => f.index)).not.toEqual(range(200))
    expect(chunks.map((f) => f.position)).toEqual(range(200).map((i) => i + 1))
  })

  it('добавляет повторы и заданную долю шума', () => {
    const frames = chaoticCycle(20000, 0.2)
    expect(ofKind(frames, 'noise').length / frames.length).toBeCloseTo(0.2, 1)
    expect(ofKind(frames, 'repeat').length / frames.length).toBeCloseTo(0.1, 1)
    expect(ofKind(frames, 'noise').every((f) => f.index === null)).toBe(true)
    expect(ofKind(frames, 'repeat').every((f) => f.index >= 0 && f.index < 20000)).toBe(true)
  })

  it('без шума лишних QR нет', () => expect(ofKind(chaoticCycle(500, 0), 'noise')).toEqual([]))
})

describe('createFrameQueue', () => {
  it('идёт круг за кругом, порядок каждый раз новый', async () => {
    const queue = createFrameQueue({ total: 60, noiseShare: () => 0.2, fetchFrames: async (ix) => ix.map(String) })
    const cycles = { 1: [], 2: [], 3: [] }
    for (;;) {
      const frame = await queue.next()
      expect(frame.text).toBe(String(frame.index))
      if (frame.cycle > 3) break
      if (frame.kind === 'chunk') cycles[frame.cycle].push(frame.index)
    }
    for (const order of Object.values(cycles)) expect(sorted(order)).toEqual(range(60))
    expect(cycles[1]).not.toEqual(cycles[2])
  })

  it('после сбоя сети не теряет чанки', async () => {
    let calls = 0
    const queue = createFrameQueue({
      total: 20,
      noiseShare: () => 0.2,
      batchSize: 5,
      fetchFrames: async (ix) => {
        if (calls++ % 2 === 0) throw new Error('сеть')
        return ix.map(String)
      },
    })
    const seen = []
    while (seen.length < 20) {
      const frame = await queue.next().catch(() => null)
      if (frame?.kind === 'chunk') seen.push(frame.index)
    }
    expect(sorted(seen)).toEqual(range(20))
  })
})
