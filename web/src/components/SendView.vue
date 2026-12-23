<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { outgoing } from '../api.js'
import { filePath, isServiceFile } from '../files.js'
import { usePlayback } from '../usePlayback.js'
import { PATTERNS, THEMES } from '../life.js'
import GameOfLife from './GameOfLife.vue'

const STORAGE_KEY = 'realme.outgoing'
const SETTINGS_KEY = 'realme.game'

const MODES = {
  sandbox: { title: 'Песочница', about: 'Рисуйте мышью, ставьте узоры, шагайте вручную.' },
  evolution: { title: 'Эволюция', about: 'Случайный «первичный бульон» развивается сам.' },
  patterns: { title: 'Узоры', about: 'Запускайте классические фигуры «Жизни».' },
  challenge: { title: 'Испытание', about: 'Удержите колонию живой 150 поколений.' },
}

// Настройки игры — настоящие, видимые.
const game = reactive({ speed: 6, theme: 'Бирюза', wrap: true, cellSize: 14, ...load(SETTINGS_KEY) })
watch(game, () => localStorage.setItem(SETTINGS_KEY, JSON.stringify(game)), { deep: true })

const screen = ref('menu') // menu | modes | settings | about | play
const mode = ref('evolution')
const running = ref(true)
const stamp = ref(null)
const stats = reactive({ generation: 0, population: 0 })
const challenge = ref('идёт') // идёт | победа | поражение
const engine = ref(null)

function load(key) {
  try {
    return JSON.parse(localStorage.getItem(key)) ?? {}
  } catch {
    return {}
  }
}

function onStats(value) {
  Object.assign(stats, value)
  if (screen.value === 'play' && mode.value === 'challenge' && challenge.value === 'идёт') {
    if (value.population === 0) challenge.value = 'поражение'
    else if (value.generation >= 150) challenge.value = 'победа'
  }
}

function play(selected) {
  mode.value = selected
  screen.value = 'play'
  stamp.value = null
  challenge.value = 'идёт'
  setupMode() // движок смонтирован всегда
}

function setupMode() {
  const e = engine.value
  if (!e) return
  e.resetGeneration()
  if (mode.value === 'sandbox') {
    e.clear()
    running.value = false
  } else if (mode.value === 'patterns') {
    e.clear()
    e.insert(PATTERNS['Пульсар'].cells)
    running.value = true
  } else {
    e.randomize()
    running.value = true
  }
}

function spawn(name) {
  engine.value.clear()
  engine.value.insert(PATTERNS[name].cells)
  running.value = true
}

function restart() {
  challenge.value = 'идёт'
  setupMode()
}

function toMenu() {
  screen.value = 'menu'
}

// ───────────── Спрятанная передача ─────────────
const transferOpen = ref(false)
const qr = ref(null)
const qrVisible = ref(false)
const transfer = ref(null)
const status = ref('')
const error = ref('')
const hint = ref('')
const send = reactive({ fps: 6, noise: 20, chunkSize: 600, skipService: true })
let playback = null

function makePlayback() {
  playback = usePlayback(
    transfer.value,
    (indexes) => outgoing.frames(transfer.value.id, indexes),
    () => ({ fps: send.fps, noise: send.noise, scale: 4 }),
  )
}

function onKey(event) {
  if (event.target.tagName === 'INPUT' || event.target.tagName === 'SELECT') return
  if (event.key === '`') transferOpen.value = !transferOpen.value
  else if (event.key.toLowerCase() === 'q') toggleQr()
}

function toggleQr() {
  if (!transfer.value) {
    flash('Сначала откройте консоль (`) и загрузите данные')
    return
  }
  qrVisible.value = !qrVisible.value
}

function flash(text) {
  hint.value = text
  setTimeout(() => hint.value === text && (hint.value = ''), 2500)
}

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
  const files = send.skipService ? all.filter((f) => !isServiceFile(f)) : all
  if (!files.length) return (error.value = 'В папке только служебные файлы.')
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
  prepare(file.name, (id) => ((status.value = 'Загружаю архив'), outgoing.uploadArchive(id, file)))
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
    transfer.value = await outgoing.finish(id, send.chunkSize)
    localStorage.setItem(STORAGE_KEY, id)
    makePlayback()
    qrVisible.value = true
    flash('Данные загружены. QR в углу — клавиша Q')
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

onMounted(async () => {
  document.title = 'Жизнь — игра Конвея'
  addEventListener('keydown', onKey)
  const id = localStorage.getItem(STORAGE_KEY)
  if (!id) return
  try {
    transfer.value = await outgoing.info(id)
    makePlayback()
  } catch (e) {
    if (e.status === 404) localStorage.removeItem(STORAGE_KEY)
  }
})
onBeforeUnmount(() => {
  removeEventListener('keydown', onKey)
  playback?.stop()
})
</script>

<template>
  <div class="stage">
    <GameOfLife
      ref="engine"
      :speed="game.speed"
      :running="running && screen === 'play'"
      :theme="game.theme"
      :wrap="game.wrap"
      :cell-size="game.cellSize"
      :stamp="screen === 'play' && mode === 'sandbox' ? stamp : null"
      @stats="onStats"
    />

    <!-- ГЛАВНОЕ МЕНЮ -->
    <div v-if="screen === 'menu'" class="overlay center">
      <div class="menu">
        <h1 class="title">ЖИЗНЬ</h1>
        <p class="subtitle">клеточный автомат Конвея</p>
        <button class="big" @click="screen = 'modes'">Играть</button>
        <button class="big ghost" @click="screen = 'settings'">Настройки</button>
        <button class="big ghost" @click="screen = 'about'">Об игре</button>
        <p class="ver">v1.0</p>
      </div>
    </div>

    <!-- ВЫБОР РЕЖИМА -->
    <div v-else-if="screen === 'modes'" class="overlay center">
      <div class="menu wide">
        <h2>Режимы</h2>
        <button v-for="(m, key) in MODES" :key="key" class="mode" @click="play(key)">
          <strong>{{ m.title }}</strong>
          <span>{{ m.about }}</span>
        </button>
        <button class="ghost" @click="screen = 'menu'">Назад</button>
      </div>
    </div>

    <!-- НАСТРОЙКИ ИГРЫ -->
    <div v-else-if="screen === 'settings'" class="overlay center">
      <div class="menu wide">
        <h2>Настройки</h2>
        <label class="row">Скорость: {{ game.speed }} пок./с<input v-model.number="game.speed" type="range" min="1" max="20" /></label>
        <label class="row">Размер клетки: {{ game.cellSize }} px<input v-model.number="game.cellSize" type="range" min="6" max="28" step="2" /></label>
        <label class="row">Тема
          <select v-model="game.theme"><option v-for="(_, name) in THEMES" :key="name">{{ name }}</option></select>
        </label>
        <label class="check"><input v-model="game.wrap" type="checkbox" /> Замкнутое поле (тор)</label>
        <button class="ghost" @click="screen = 'menu'">Назад</button>
      </div>
    </div>

    <!-- ОБ ИГРЕ -->
    <div v-else-if="screen === 'about'" class="overlay center">
      <div class="menu wide text">
        <h2>Об игре</h2>
        <p>«Жизнь» — клеточный автомат Джона Конвея (1970). Поле из клеток живёт по правилам:</p>
        <ul>
          <li>живая клетка с 2 или 3 соседями остаётся живой;</li>
          <li>мёртвая клетка с ровно 3 соседями оживает;</li>
          <li>в остальных случаях клетка умирает.</li>
        </ul>
        <p>Из этих правил рождаются планеры, осцилляторы и даже «ружья». Выберите режим в меню.</p>
        <button class="ghost" @click="screen = 'menu'">Назад</button>
      </div>
    </div>

    <!-- ИГРА -->
    <template v-else>
      <div class="hud">
        <button class="chip" @click="toMenu">☰ Меню</button>
        <span class="chip dim">{{ MODES[mode].title }}</span>
        <span class="chip dim">поколение {{ stats.generation }}</span>
        <span class="chip dim">клеток {{ stats.population }}</span>
      </div>

      <div class="controls">
        <template v-if="mode === 'sandbox'">
          <button @click="running = !running">{{ running ? 'Пауза' : 'Пуск' }}</button>
          <button class="ghost" @click="engine.stepOnce()">Шаг</button>
          <button class="ghost" @click="engine.randomize()">Случайно</button>
          <button class="ghost" @click="engine.clear()">Очистить</button>
          <button class="ghost" :class="{ on: !stamp }" @click="stamp = null">Кисть</button>
          <button
            v-for="(p, name) in PATTERNS"
            :key="name"
            class="ghost"
            :class="{ on: stamp === p.cells }"
            @click="stamp = p.cells"
          >
            {{ name }}
          </button>
        </template>

        <template v-else-if="mode === 'patterns'">
          <button v-for="(p, name) in PATTERNS" :key="name" class="ghost" @click="spawn(name)">{{ name }}</button>
          <button @click="running = !running">{{ running ? 'Пауза' : 'Пуск' }}</button>
        </template>

        <template v-else-if="mode === 'challenge'">
          <span class="chip" :class="challenge">
            {{ challenge === 'идёт' ? `Держитесь: ${150 - stats.generation} поколений` : challenge === 'победа' ? 'Победа!' : 'Колония вымерла' }}
          </span>
          <button class="ghost" @click="restart">Заново</button>
        </template>

        <template v-else>
          <button @click="running = !running">{{ running ? 'Пауза' : 'Пуск' }}</button>
          <button class="ghost" @click="engine.randomize()">Пересев</button>
        </template>
      </div>
    </template>

    <p v-if="hint" class="flash">{{ hint }}</p>

    <!-- QR по вызову: маленький, с краю -->
    <div v-show="qrVisible" class="corner">
      <canvas ref="qr" aria-label="QR-код"></canvas>
      <span v-if="frame" class="tag">{{ frame.cycle }}·{{ frame.position }}</span>
    </div>

    <!-- Спрятанная консоль передачи -->
    <div v-if="transferOpen" class="console">
      <h2>Консоль</h2>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <template v-if="status"><p role="status">{{ status }}…</p></template>
      <template v-else-if="transfer">
        <p><strong>{{ transfer.name }}</strong></p>
        <p class="dim">чанков: {{ transfer.totalChunks }} · {{ qrVisible ? 'QR показывается' : 'QR скрыт (Q)' }}</p>
        <button @click="toggleQr">{{ qrVisible ? 'Скрыть QR' : 'Показать QR' }}</button>
        <button class="ghost" @click="reset()">Сбросить</button>
      </template>
      <template v-else>
        <label class="file">Загрузить папку<input type="file" webkitdirectory @change="pickFolder" /></label>
        <label class="file">Открыть архив<input type="file" @change="pickArchive" /></label>
        <label class="check"><input v-model="send.skipService" type="checkbox" /> Пропускать служебные файлы</label>
      </template>
      <hr />
      <label class="row">Частота QR: {{ send.fps }}<input v-model.number="send.fps" type="range" min="1" max="12" /></label>
      <label class="row">Шум: {{ send.noise }}%<input v-model.number="send.noise" type="range" min="0" max="50" step="5" /></label>
      <label class="row" :class="{ locked: transfer }">Чанк: {{ send.chunkSize }}<input v-model.number="send.chunkSize" type="range" min="200" max="1500" step="100" :disabled="!!transfer" /></label>
      <p class="keys">` — консоль · Q — QR в углу</p>
    </div>

    <!-- Незаметные вызовы на случай, если клавиши недоступны -->
    <button class="hot tl" aria-label="консоль" @click="transferOpen = !transferOpen"></button>
    <button class="hot br" aria-label="QR" @click="toggleQr"></button>
  </div>
</template>

<style scoped>
.stage { position: fixed; inset: 0; color: #e6ece9; font: 15px/1.5 system-ui, sans-serif; }
.overlay { position: fixed; inset: 0; background: #060912cc; backdrop-filter: blur(2px); }
.center { display: grid; place-items: center; }
.menu { display: grid; gap: 12px; justify-items: stretch; width: 320px; padding: 32px; background: #111a2eF2; border: 1px solid #ffffff22; border-radius: 14px; text-align: center; }
.menu.wide { width: 420px; max-height: 90vh; overflow: auto; text-align: left; }
.menu.text { line-height: 1.6; }
.menu.text ul { margin: 0; padding-left: 20px; }
.title { margin: 0; font-size: 3rem; letter-spacing: 10px; color: #5eead4; }
.subtitle { margin: -8px 0 12px; color: #94a3b8; }
.ver { margin: 4px 0 0; color: #475569; font-size: 0.8rem; }
h2 { margin: 0 0 4px; }

button, .file { padding: 11px 16px; border: 0; border-radius: 9px; background: #14b8a6; color: #04201c; font: inherit; font-weight: 600; cursor: pointer; text-align: center; }
.big { font-size: 1.05rem; }
.ghost { background: #ffffff16; color: #e6ece9; }
.ghost.on { background: #5eead4; color: #04201c; }
.mode { display: grid; gap: 2px; text-align: left; background: #ffffff10; color: #e6ece9; }
.mode strong { color: #5eead4; }
.mode span { font-weight: 400; color: #94a3b8; font-size: 0.85rem; }

.hud { position: fixed; top: 14px; left: 14px; display: flex; flex-wrap: wrap; gap: 8px; }
.chip { padding: 6px 12px; border-radius: 20px; background: #0b1020cc; font-size: 0.85rem; }
.chip.dim { color: #94a3b8; }
.chip.победа { background: #14713d; color: #fff; }
.chip.поражение { background: #7f1d1d; color: #fff; }
.controls { position: fixed; bottom: 14px; left: 50%; transform: translateX(-50%); display: flex; flex-wrap: wrap; justify-content: center; gap: 8px; max-width: 94vw; padding: 10px; background: #0b1020cc; border-radius: 12px; }
.controls button { padding: 8px 12px; font-size: 0.85rem; }

.flash { position: fixed; top: 14px; left: 50%; transform: translateX(-50%); background: #0b1020e6; padding: 8px 16px; border-radius: 8px; }
.corner { position: fixed; bottom: 16px; right: 16px; background: #fff; padding: 6px; border-radius: 8px; box-shadow: 0 6px 24px #0008; }
.corner canvas { display: block; width: 200px; height: 200px; image-rendering: pixelated; }
.corner .tag { position: absolute; top: 2px; right: 6px; font-size: 10px; color: #0b1020aa; font-variant-numeric: tabular-nums; }

.console { position: fixed; top: 0; right: 0; width: 320px; max-height: 100vh; overflow: auto; display: grid; gap: 10px; align-content: start; padding: 22px; background: #0d1324F7; border-left: 1px solid #ffffff22; }
.console hr { border: 0; border-top: 1px solid #ffffff22; margin: 2px 0; }
.dim { color: #94a3b8; font-size: 0.85rem; }
.keys { color: #64748b; font-size: 0.8rem; }
.error { color: #fca5a5; }
.file { position: relative; }
.file input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
.row { display: grid; gap: 4px; }
.row.locked { opacity: 0.5; }
.check { display: flex; gap: 8px; align-items: center; }
select { padding: 6px; border-radius: 7px; }
input[type='range'] { width: 100%; accent-color: #14b8a6; }
.hot { position: fixed; width: 42px; height: 42px; padding: 0; background: transparent; opacity: 0; }
.hot.tl { top: 0; left: 0; }
.hot.br { bottom: 0; right: 0; }
:focus-visible { outline: 2px solid #5eead4; }
</style>
