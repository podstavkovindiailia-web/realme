<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { THEMES } from '../life.js'

const props = defineProps({
  speed: { type: Number, default: 6 }, // поколений в секунду
  running: { type: Boolean, default: true },
  theme: { type: String, default: 'Бирюза' },
  wrap: { type: Boolean, default: true }, // тороидальное поле
  cellSize: { type: Number, default: 14 },
  stamp: { type: Array, default: null }, // узор, который ставит клик мышью
})
const emit = defineEmits(['stats'])

const canvas = ref(null)
let cols = 0
let rows = 0
let grid = []
let ctx = null
let frame = 0
let lastStep = 0
let generation = 0

function alloc(fill = false) {
  grid = Array.from({ length: rows }, () => Array.from({ length: cols }, () => (fill ? Math.random() < 0.28 : false)))
}

function resize() {
  const c = canvas.value
  const ratio = devicePixelRatio || 1
  c.width = c.clientWidth * ratio
  c.height = c.clientHeight * ratio
  ctx = c.getContext('2d')
  ctx.setTransform(ratio, 0, 0, ratio, 0, 0)
  const newCols = Math.ceil(c.clientWidth / props.cellSize)
  const newRows = Math.ceil(c.clientHeight / props.cellSize)
  // Сохраняем живые клетки при изменении размера поля.
  const old = grid
  cols = newCols
  rows = newRows
  const fresh = Array.from({ length: rows }, () => Array(cols).fill(false))
  old.forEach((row, y) => row.forEach((v, x) => { if (v && fresh[y]?.[x] !== undefined) fresh[y][x] = v }))
  grid = old.length ? fresh : (alloc(true), grid)
  draw()
}

function neighbours(y, x) {
  let n = 0
  for (let dy = -1; dy <= 1; dy++)
    for (let dx = -1; dx <= 1; dx++) {
      if (dx === 0 && dy === 0) continue
      let ny = y + dy
      let nx = x + dx
      if (props.wrap) {
        ny = (ny + rows) % rows
        nx = (nx + cols) % cols
      } else if (ny < 0 || nx < 0 || ny >= rows || nx >= cols) continue
      if (grid[ny][nx]) n++
    }
  return n
}

function step() {
  grid = grid.map((row, y) => row.map((alive, x) => {
    const n = neighbours(y, x)
    return n === 3 || (alive && n === 2)
  }))
  generation++
  stats()
}

function stats() {
  let pop = 0
  for (const row of grid) for (const v of row) if (v) pop++
  emit('stats', { generation, population: pop })
}

function draw() {
  const t = THEMES[props.theme] ?? THEMES['Бирюза']
  const { clientWidth: w, clientHeight: h } = canvas.value
  ctx.fillStyle = t.bg
  ctx.fillRect(0, 0, w, h)
  ctx.fillStyle = t.cell
  const s = props.cellSize
  for (let y = 0; y < rows; y++)
    for (let x = 0; x < cols; x++)
      if (grid[y][x]) ctx.fillRect(x * s + 1, y * s + 1, s - 2, s - 2)
}

function loop(now) {
  frame = requestAnimationFrame(loop)
  if (!props.running) {
    lastStep = now
    return
  }
  if (now - lastStep >= 1000 / props.speed) {
    lastStep = now
    step()
    draw()
  }
}

function insert(cells, centered = true) {
  if (!cells.length) return
  const maxR = Math.max(...cells.map((c) => c[0]))
  const maxC = Math.max(...cells.map((c) => c[1]))
  const oy = centered ? Math.floor((rows - maxR) / 2) : 0
  const ox = centered ? Math.floor((cols - maxC) / 2) : 0
  for (const [r, c] of cells) if (grid[oy + r]?.[ox + c] !== undefined) grid[oy + r][ox + c] = true
  draw()
  stats()
}

function paint(event) {
  const rect = canvas.value.getBoundingClientRect()
  const x = Math.floor((event.clientX - rect.left) / props.cellSize)
  const y = Math.floor((event.clientY - rect.top) / props.cellSize)
  if (grid[y]?.[x] === undefined) return
  if (props.stamp) {
    for (const [r, c] of props.stamp) if (grid[y + r]?.[x + c] !== undefined) grid[y + r][x + c] = true
  } else {
    grid[y][x] = !grid[y][x]
  }
  draw()
  stats()
}

defineExpose({
  randomize() {
    alloc(true)
    generation = 0
    draw()
    stats()
  },
  clear() {
    alloc(false)
    generation = 0
    draw()
    stats()
  },
  stepOnce() {
    step()
    draw()
  },
  insert,
  resetGeneration() {
    generation = 0
    stats()
  },
})

onMounted(() => {
  resize()
  addEventListener('resize', resize)
  frame = requestAnimationFrame(loop)
  stats()
})
onBeforeUnmount(() => {
  cancelAnimationFrame(frame)
  removeEventListener('resize', resize)
})
watch([() => props.theme, () => props.running], draw)
watch(() => props.cellSize, resize)
</script>

<template>
  <canvas ref="canvas" class="field" @click="paint"></canvas>
</template>

<style scoped>
.field { position: fixed; inset: 0; width: 100vw; height: 100vh; display: block; cursor: crosshair; }
</style>
