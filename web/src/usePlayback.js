import { ref } from 'vue'
import QRCode from 'qrcode'
import { createFrameQueue } from './frameQueue.js'

/**
 * Управляет показом QR для одной передачи.
 * settings() возвращает { fps, noise, scale } и читается на каждом кадре, поэтому меняется на лету.
 */
export function usePlayback(transfer, fetchFrames, settings) {
  const frame = ref(null)
  const running = ref(false)
  const error = ref('')
  const queue = createFrameQueue({
    total: transfer.totalChunks,
    noiseShare: () => settings().noise / 100,
    fetchFrames,
  })
  let run = 0
  let wakeLock = null
  const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

  async function start(canvas) {
    const current = ++run
    running.value = true
    // Экран не должен погаснуть посреди показа. Работает на localhost и по HTTPS.
    navigator.wakeLock?.request('screen').then(
      (lock) => (current === run ? (wakeLock = lock) : lock.release()),
      () => {},
    )
    while (current === run) {
      const shownAt = performance.now()
      try {
        const next = await queue.next()
        if (current !== run) return
        await QRCode.toCanvas(canvas, [{ data: next.text, mode: 'alphanumeric' }], {
          errorCorrectionLevel: 'M',
          margin: 2,
          scale: settings().scale ?? 6,
        })
        frame.value = next
        error.value = ''
      } catch (e) {
        if (current !== run) return
        error.value = e.message
        if (e.status) return stop() // сервер ответил отказом, повтор не поможет
        await sleep(1000)
      }
      await sleep(Math.max(0, 1000 / settings().fps - (performance.now() - shownAt)))
    }
  }

  function stop() {
    run++
    running.value = false
    wakeLock?.release()
    wakeLock = null
  }

  return { frame, running, error, start, stop }
}
