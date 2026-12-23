import { ref } from 'vue'
import QRCode from 'qrcode'
import { createFrameQueue } from './frameQueue.js'

/**
 * Показ QR для одной передачи. settings() даёт { fps, noise, bg, cell } и читается на каждом кадре.
 * QR рисуется в цветах поля «Жизни»: модули — живые клетки, фон — мёртвое поле, без рамок и подложки,
 * поэтому в углу он выглядит как обычный сгусток клеток. Для сканера это инвертированный код,
 * который телефоны и jsQR читают так же, как обычный.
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

  function paint(canvas, text) {
    const { modules } = QRCode.create(text, { errorCorrectionLevel: 'M' })
    const n = modules.size
    const quiet = 3 // мёртвая зона вокруг кода (нужна сканеру, выглядит как пустое поле)
    const total = n + quiet * 2
    // Клетка кода подстроена под размер, чтобы код оставался небольшим в углу.
    const px = Math.max(3, Math.min(8, Math.floor(320 / total)))
    const ratio = devicePixelRatio || 1
    canvas.width = total * px * ratio
    canvas.height = total * px * ratio
    canvas.style.width = `${total * px}px`
    canvas.style.height = `${total * px}px`
    const ctx = canvas.getContext('2d')
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0)
    const { bg, cell } = settings()
    ctx.fillStyle = bg
    ctx.fillRect(0, 0, total * px, total * px)
    ctx.fillStyle = cell
    const gap = px >= 6 ? 1 : 0 // как у клеток поля, но сканер читает по центру модуля
    for (let r = 0; r < n; r++)
      for (let c = 0; c < n; c++)
        if (modules.data[r * n + c]) ctx.fillRect((c + quiet) * px, (r + quiet) * px, px - gap, px - gap)
  }

  async function start(canvas) {
    const current = ++run
    running.value = true
    navigator.wakeLock?.request('screen').then(
      (lock) => (current === run ? (wakeLock = lock) : lock.release()),
      () => {},
    )
    while (current === run) {
      const shownAt = performance.now()
      try {
        const next = await queue.next()
        if (current !== run) return
        paint(canvas, next.text)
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
