<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps({
  // 1..12 «поколений» в секунду; density — доля живых клеток при засеве.
  speed: { type: Number, default: 6 },
  density: { type: Number, default: 0.28 },
  running: { type: Boolean, default: true },
})

const canvas = ref(null)
const CELL = 14
let cols = 0
let rows = 0
let grid = []
let ctx = null
let timer = 0
let lastStep = 0

function resize() {
  const c = canvas.value
  const ratio = devicePixelRatio || 1
  c.width = c.clientWidth * ratio
  c.height = c.clientHeight * ratio
  ctx = c.getContext('2d')
  ctx.scale(ratio, ratio)
  cols = Math.ceil(c.clientWidth / CELL)
  rows = Math.ceil(c.clientHeight / CELL)
  if (!grid.length) seed()
  draw()
}

function seed() {
  grid = Array.from({ length: rows }, () => Array.from({ length: cols }, () => Math.random() < props.density))
}

defineExpose({ seed, clear: () => { grid = Array.from({ length: rows }, () => Array(cols).fill(false)); draw() } })

function step() {
  const next = grid.map((row, y) =>
    row.map((alive, x) => {
      let n = 0
      for (let dy = -1; dy <= 1; dy++)
        for (let dx = -1; dx <= 1; dx++) {
          if (dx === 0 && dy === 0) continue
          if (grid[(y + dy + rows) % rows]?.[(x + dx + cols) % cols]) n++
        }
      return n === 3 || (alive && n === 2)
    }),
  )
  grid = next
}

function draw() {
  const { clientWidth: w, clientHeight: h } = canvas.value
  ctx.fillStyle = '#0b1020'
  ctx.fillRect(0, 0, w, h)
  ctx.fillStyle = '#5eead4'
  for (let y = 0; y < rows; y++)
    for (let x = 0; x < cols; x++)
      if (grid[y][x]) {
        ctx.globalAlpha = 0.85
        ctx.fillRect(x * CELL + 1, y * CELL + 1, CELL - 2, CELL - 2)
      }
  ctx.globalAlpha = 1
}

function loop(now) {
  timer = requestAnimationFrame(loop)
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

// Клик по полю оживляет клетки — обычная игрушка, заодно маскировка.
function paint(event) {
  const rect = canvas.value.getBoundingClientRect()
  const x = Math.floor((event.clientX - rect.left) / CELL)
  const y = Math.floor((event.clientY - rect.top) / CELL)
  if (grid[y]?.[x] !== undefined) {
    grid[y][x] = true
    draw()
  }
}

onMounted(() => {
  resize()
  addEventListener('resize', resize)
  timer = requestAnimationFrame(loop)
})
onBeforeUnmount(() => {
  cancelAnimationFrame(timer)
  removeEventListener('resize', resize)
})
watch(() => props.running, () => draw())
</script>

<template>
  <canvas ref="canvas" class="field" @click="paint"></canvas>
</template>

<style scoped>
.field {
  position: fixed;
  inset: 0;
  width: 100vw;
  height: 100vh;
  display: block;
  cursor: crosshair;
}
</style>
