<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { outgoing } from '../api.js'
import { filePath, isServiceFile } from '../files.js'
import { usePlayback } from '../usePlayback.js'
import GameOfLife from './GameOfLife.vue'

const STORAGE_KEY = 'realme.outgoing'

// Игровые подписи. За ними прячутся настройки передачи.
const settings = ref({ fps: 6, noise: 20, chunkSize: 600, density: 28, skipService: true })
const field = ref(null)
const game = ref(null)

const panelOpen = ref(false) // спрятанное меню с настройками и загрузкой
const qr = ref(null) // canvas углового QR
const qrVisible = ref(false)
const transfer = ref(null)
const status = ref('')
const error = ref('')
const hint = ref('')

let playback = null

function makePlayback() {
  playback = usePlayback(
    transfer.value,
    (indexes) => outgoing.frames(transfer.value.id, indexes),
    () => ({ fps: settings.value.fps, noise: settings.value.noise, scale: 4 }),
  )
}

onMounted(async () => {
  document.title = 'Жизнь — клеточный автомат'
  addEventListener('keydown', onKey)
  // После обновления страницы продолжаем ту же передачу.
  const id = localStorage.getItem(STORAGE_KEY)
  if (!id) return
  try {
    transfer.value = await outgoing.info(id)
    makePlayback()
  } catch (e) {
    if (e.status === 404) localStorage.removeItem(STORAGE_KEY)
    else error.value = e.message
  }
})
onBeforeUnmount(() => {
  removeEventListener('keydown', onKey)
  playback?.stop()
})

// Специальные вызовы: «G» — спрятанное меню, «Q» — QR в углу.
function onKey(event) {
  if (event.target.tagName === 'INPUT') return
  const key = event.key.toLowerCase()
  if (key === 'g' || event.key === '`') togglePanel()
  else if (key === 'q') toggleQr()
}

function togglePanel() {
  panelOpen.value = !panelOpen.value
}

function toggleQr() {
  if (!transfer.value) {
    flash('Сначала загрузите колонию (клавиша G)')
    return
  }
  qrVisible.value = !qrVisible.value
}

function flash(text) {
  hint.value = text
  setTimeout(() => (hint.value === text) && (hint.value = ''), 2500)
}

// Показ QR запускается только когда уголок открыт.
watch([qrVisible, transfer], async ([visible]) => {
  if (visible && transfer.value) {
    if (!playback) makePlayback()
    await Promise.resolve()
    if (qr.value) playback.start(qr.value)
  } else {
    playback?.stop()
  }
})

const frame = computed(() => playback?.frame.value)

function picked(event) {
  const files = [...event.target.files]
  event.target.value = ''
  return files
}

function pickFolder(event) {
  const all = picked(event)
  if (!all.length) return
  const files = settings.value.skipService ? all.filter((f) => !isServiceFile(f)) : all
  if (!files.length) {
    error.value = 'В папке только служебные файлы. Снимите галочку в настройках.'
    return
  }
  prepare(filePath(all[0]).split('/')[0], async (id) => {
    for (const [i, file] of files.entries()) {
      status.value = `Сжимаю: ${i + 1} из ${files.length}`
      await outgoing.addFile(id, filePath(file), file)
    }
  })
}

function pickArchive(event) {
  const [file] = picked(event)
  if (!file) return
  prepare(file.name, (id) => {
    status.value = 'Загружаю архив'
    return outgoing.uploadArchive(id, file)
  })
}

async function prepare(name, upload) {
  reset(false)
  error.value = ''
  status.value = 'Готовлю'
  let id
  try {
    id = (await outgoing.create(name)).id
    await upload(id)
    status.value = 'Делю на чанки'
    transfer.value = await outgoing.finish(id, settings.value.chunkSize)
    localStorage.setItem(STORAGE_KEY, id)
    makePlayback()
    qrVisible.value = true
    flash('Колония загружена. QR в углу — клавиша Q')
  } catch (e) {
    error.value = e.message
    if (id) outgoing.remove(id).catch(() => {})
  } finally {
    status.value = ''
  }
}

function reset(removeRemote = true) {
  if (removeRemote && transfer.value) outgoing.remove(transfer.value.id).catch(() => {})
  playback?.stop()
  playback = null
  qrVisible.value = false
  transfer.value = null
  localStorage.removeItem(STORAGE_KEY)
}
</script>

<template>
  <div class="stage">
    <GameOfLife ref="game" :speed="settings.fps" :density="settings.density / 100" />

    <!-- Витрина игры: ничто не выдаёт передачу -->
    <div class="hud">
      <span class="logo">LIFE</span>
      <span class="gen">поколение Конвея</span>
    </div>
    <p v-if="hint" class="flash">{{ hint }}</p>

    <!-- QR по специальному вызову: маленький, с краю -->
    <div v-show="qrVisible" class="corner">
      <canvas ref="qr" aria-label="QR-код"></canvas>
      <span v-if="frame" class="tag">{{ frame.cycle }}·{{ frame.position }}</span>
    </div>

    <!-- Спрятанное меню «настроек игры» = настройки передачи -->
    <div v-if="panelOpen" class="panel">
      <h2>Настройки</h2>
      <p v-if="error" class="error" role="alert">{{ error }}</p>

      <template v-if="status">
        <p role="status">{{ status }}…</p>
      </template>
      <template v-else-if="transfer">
        <p><strong>{{ transfer.name }}</strong></p>
        <p class="dim">клеток: {{ transfer.totalChunks }} · {{ qrVisible ? 'показ идёт' : 'показ выключен (Q)' }}</p>
        <button @click="toggleQr">{{ qrVisible ? 'Скрыть поле' : 'Показать поле' }}</button>
        <button class="ghost" @click="reset()">Очистить колонию</button>
      </template>
      <template v-else>
        <label class="btn">Загрузить колонию<input type="file" webkitdirectory @change="pickFolder" /></label>
        <label class="btn">Открыть сохранение<input type="file" @change="pickArchive" /></label>
        <label class="check"><input v-model="settings.skipService" type="checkbox" /> Пропускать служебные файлы</label>
      </template>

      <hr />
      <label class="row">Скорость: {{ settings.fps }}<input v-model.number="settings.fps" type="range" min="1" max="12" /></label>
      <label class="row">Помехи: {{ settings.noise }}%<input v-model.number="settings.noise" type="range" min="0" max="50" step="5" /></label>
      <label class="row" :class="{ locked: transfer }">
        Детализация: {{ settings.chunkSize }}
        <input v-model.number="settings.chunkSize" type="range" min="200" max="1500" step="100" :disabled="!!transfer" />
      </label>

      <p class="keys">G — это меню · Q — поле Жизни в углу</p>
    </div>

    <!-- Незаметные вызовы на случай, если клавиши недоступны -->
    <button class="hot tl" aria-label="меню" @click="togglePanel"></button>
    <button class="hot br" aria-label="поле" @click="toggleQr"></button>
  </div>
</template>

<style scoped>
.stage { position: fixed; inset: 0; color: #e6ece9; font: 15px/1.5 system-ui, sans-serif; }
.hud { position: fixed; top: 16px; left: 20px; display: flex; align-items: baseline; gap: 12px; pointer-events: none; }
.logo { font-weight: 800; letter-spacing: 3px; color: #5eead4; font-size: 1.5rem; }
.gen { color: #94a3b8; font-size: 0.85rem; }
.flash { position: fixed; top: 16px; left: 50%; transform: translateX(-50%); background: #0b1020cc; padding: 8px 16px; border-radius: 8px; }

.corner { position: fixed; bottom: 16px; right: 16px; background: #fff; padding: 6px; border-radius: 8px; box-shadow: 0 6px 24px #0008; }
.corner canvas { display: block; width: 200px; height: 200px; image-rendering: pixelated; }
.corner .tag { position: absolute; top: 2px; right: 6px; font-size: 10px; color: #0b1020aa; font-variant-numeric: tabular-nums; }

.panel { position: fixed; top: 0; right: 0; width: 320px; max-height: 100vh; overflow: auto; display: grid; gap: 12px; align-content: start; padding: 24px; background: #111a2eF2; border-left: 1px solid #ffffff22; }
.panel h2 { margin: 0; font-size: 1.1rem; }
.panel hr { border: 0; border-top: 1px solid #ffffff22; width: 100%; margin: 4px 0; }
.dim { color: #94a3b8; font-size: 0.85rem; }
.keys { color: #64748b; font-size: 0.8rem; }
.error { color: #fca5a5; }
button, .btn { padding: 9px 14px; border: 0; border-radius: 8px; background: #14b8a6; color: #04201c; font: inherit; font-weight: 600; text-align: center; cursor: pointer; }
.ghost, .btn + .btn { background: #ffffff18; color: #e6ece9; }
.btn input { position: absolute; width: 1px; height: 1px; opacity: 0; }
.row { display: grid; gap: 4px; }
.row.locked { opacity: 0.5; }
.row input, .check { accent-color: #14b8a6; }
.check { display: flex; gap: 8px; align-items: center; }
input[type='range'] { width: 100%; }
.hot { position: fixed; width: 40px; height: 40px; padding: 0; background: transparent; opacity: 0; }
.hot.tl { top: 0; left: 0; }
.hot.br { bottom: 0; right: 0; }
:focus-visible { outline: 2px solid #5eead4; }
</style>
