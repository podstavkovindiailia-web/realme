<script setup>
import { computed, onMounted, ref } from 'vue'
import { outgoing } from '../api.js'
import { filePath, isServiceFile } from '../files.js'
import { formatSize } from '../format.js'
import QrPlayer from './QrPlayer.vue'

const STORAGE_KEY = 'realme.outgoing'

const picked = ref([])
const skipService = ref(true)
const chunkSize = ref(600)
const progress = ref(null)
const error = ref('')
const transfer = ref(null)

const serviceCount = computed(() => picked.value.filter(isServiceFile).length)
const files = computed(() => (skipService.value ? picked.value.filter((f) => !isServiceFile(f)) : picked.value))
const totalSize = computed(() => files.value.reduce((sum, file) => sum + file.size, 0))
const name = computed(() => {
  const first = picked.value[0]
  if (!first) return ''
  return first.webkitRelativePath ? first.webkitRelativePath.split('/')[0] : first.name.replace(/(.)\.[^.]*$/, '$1')
})

onMounted(async () => {
  // После обновления страницы продолжаем ту же передачу: телефон уже получил часть её чанков.
  const id = localStorage.getItem(STORAGE_KEY)
  if (!id) return
  try {
    transfer.value = await outgoing.info(id)
  } catch (e) {
    if (e.status === 404) localStorage.removeItem(STORAGE_KEY)
    else error.value = e.message
  }
})

function pick(event) {
  picked.value = [...event.target.files]
  event.target.value = ''
  error.value = ''
}

async function prepare() {
  error.value = ''
  progress.value = 0
  let id
  try {
    id = (await outgoing.create(name.value)).id
    for (const file of files.value) {
      await outgoing.addFile(id, filePath(file), file)
      progress.value++
    }
    transfer.value = await outgoing.finish(id, chunkSize.value)
    localStorage.setItem(STORAGE_KEY, id)
    picked.value = []
  } catch (e) {
    error.value = e.message
    if (id) outgoing.remove(id).catch(() => {})
  } finally {
    progress.value = null
  }
}

function reset() {
  outgoing.remove(transfer.value.id).catch(() => {})
  localStorage.removeItem(STORAGE_KEY)
  transfer.value = null
}
</script>

<template>
  <p v-if="error" class="error" role="alert">{{ error }}</p>

  <QrPlayer v-if="transfer" :key="transfer.id" :transfer="transfer" @reset="reset" />

  <section v-else class="card">
    <h2>Что передать</h2>
    <div class="row">
      <label class="button">Выбрать папку<input type="file" webkitdirectory @change="pick" /></label>
      <label class="button secondary">Выбрать файлы<input type="file" multiple @change="pick" /></label>
    </div>

    <template v-if="picked.length">
      <p>
        <strong>{{ name }}</strong
        >: файлов {{ files.length }}, до сжатия {{ formatSize(totalSize) }}
      </p>
      <label v-if="serviceCount" class="check">
        <input v-model="skipService" type="checkbox" />
        Не брать служебные папки (.git, node_modules, target, build и подобные), файлов в них: {{ serviceCount }}
      </label>
      <label class="field">
        Данных в одном QR: {{ chunkSize }} байт
        <input v-model.number="chunkSize" type="range" min="200" max="1500" step="100" />
        <small>Меньше данных: код проще прочитать. Больше: передача быстрее.</small>
      </label>
      <button :disabled="progress !== null || !files.length" @click="prepare">
        {{ progress === null ? 'Сжать и подготовить QR' : `Сжимаю: ${progress} из ${files.length}` }}
      </button>
    </template>
  </section>
</template>
