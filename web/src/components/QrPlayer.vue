<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import QRCode from 'qrcode'
import { outgoing } from '../api.js'
import { createFrameQueue, REPEAT_SHARE } from '../frameQueue.js'
import { formatDuration, formatSize } from '../format.js'

const props = defineProps({ transfer: { type: Object, required: true }, autostart: Boolean })
defineEmits(['reset'])

const canvas = ref(null)
const running = ref(false)
const fps = ref(5)
const noise = ref(20)
const frame = ref(null)
const error = ref('')
const cycleTime = computed(() => {
  const useful = 1 - noise.value / 100 - REPEAT_SHARE
  return formatDuration((props.transfer.totalChunks / useful / fps.value) * 1000)
})
const onScreen = computed(() => {
  const { kind, index } = frame.value
  return kind === 'noise' ? 'шум' : `${kind === 'repeat' ? 'повтор' : 'чанк'} № ${index + 1}`
})

const queue = createFrameQueue({
  total: props.transfer.totalChunks,
  noiseShare: () => noise.value / 100,
  fetchFrames: (indexes) => outgoing.frames(props.transfer.id, indexes),
})
let run = 0
let wakeLock = null
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

async function start() {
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
      await draw(next.text)
      frame.value = next
      error.value = ''
    } catch (e) {
      if (current !== run) return
      error.value = e.message
      if (e.status) return stop() // сервер ответил отказом, повтор не поможет
      await sleep(1000)
    }
    await sleep(Math.max(0, 1000 / fps.value - (performance.now() - shownAt)))
  }
}

function stop() {
  run++
  running.value = false
  wakeLock?.release()
  wakeLock = null
}

const draw = (text) =>
  QRCode.toCanvas(canvas.value, [{ data: text, mode: 'alphanumeric' }], {
    errorCorrectionLevel: 'M',
    margin: 4,
    scale: 8,
  })

onMounted(() => props.autostart && start())
onBeforeUnmount(stop)
</script>

<template>
  <section class="player">
    <div class="screen">
      <canvas v-show="frame" ref="canvas" role="img" aria-label="QR-код"></canvas>
      <p v-if="!frame">Здесь появятся QR</p>
    </div>

    <div class="card">
      <h2>{{ transfer.name }}</h2>
      <p>{{ formatSize(transfer.size) }}, чанков: {{ transfer.totalChunks }}</p>
      <button v-if="!running" @click="start">{{ frame ? 'Продолжить показ' : 'Начать показ' }}</button>
      <button v-else class="stop" @click="stop">Остановить</button>
      <p v-if="error" class="error" role="alert">{{ error }}</p>

      <dl v-if="frame">
        <dt>Круг</dt>
        <dd>{{ frame.cycle }}</dd>
        <dt>Чанков в круге</dt>
        <dd>{{ frame.position }} из {{ transfer.totalChunks }}</dd>
        <dt>На экране</dt>
        <dd>{{ onScreen }}</dd>
      </dl>

      <label class="field">
        Скорость: {{ fps }} QR в секунду, круг около {{ cycleTime }}
        <input v-model.number="fps" type="range" min="1" max="12" />
      </label>
      <label class="field">
        Лишние QR с шумом: {{ noise }}%
        <input v-model.number="noise" type="range" min="0" max="50" step="5" />
        <small>Приёмник их пропускает. Новое значение действует со следующего круга.</small>
      </label>
      <p class="hint hash">SHA-256: {{ transfer.sha256 }}</p>
      <button class="secondary" @click="$emit('reset')">Новая передача</button>
    </div>
  </section>
</template>
