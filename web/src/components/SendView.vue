<script setup>
import { onMounted, ref } from 'vue'
import { outgoing } from '../api.js'
import { filePath, isServiceFile } from '../files.js'
import QrPlayer from './QrPlayer.vue'

const STORAGE_KEY = 'realme.outgoing'

const skipService = ref(true)
const chunkSize = ref(600)
const progress = ref('')
const error = ref('')
const transfer = ref(null)
const autostart = ref(false)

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

function picked(event) {
  const files = [...event.target.files]
  event.target.value = '' // чтобы ту же папку можно было выбрать ещё раз
  return files
}

function pickFolder(event) {
  const all = picked(event)
  if (!all.length) return
  const files = skipService.value ? all.filter((file) => !isServiceFile(file)) : all
  if (!files.length) {
    error.value = 'В папке только служебные файлы. Снимите галочку, чтобы передать их.'
    return
  }
  prepare(filePath(all[0]).split('/')[0], async (id) => {
    for (const [i, file] of files.entries()) {
      progress.value = `Сжимаю файлы: ${i + 1} из ${files.length}`
      await outgoing.addFile(id, filePath(file), file)
    }
  })
}

function pickArchive(event) {
  const [file] = picked(event)
  if (!file) return
  prepare(file.name, (id) => {
    progress.value = 'Загружаю архив'
    return outgoing.uploadArchive(id, file)
  })
}

async function prepare(name, upload) {
  error.value = ''
  progress.value = 'Готовлю передачу'
  let id
  try {
    id = (await outgoing.create(name)).id
    await upload(id)
    progress.value = 'Делю на чанки'
    const info = await outgoing.finish(id, chunkSize.value)
    localStorage.setItem(STORAGE_KEY, id)
    autostart.value = true
    transfer.value = info
  } catch (e) {
    error.value = e.message
    if (id) outgoing.remove(id).catch(() => {})
  } finally {
    progress.value = ''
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

  <QrPlayer v-if="transfer" :key="transfer.id" :transfer="transfer" :autostart="autostart" @reset="reset" />

  <section v-else-if="progress" class="card">
    <h2 role="status">{{ progress }}</h2>
  </section>

  <section v-else class="card">
    <h2>Что передать</h2>
    <p>После выбора QR начнут показываться сразу и будут идти, пока вы их не остановите.</p>
    <div class="row">
      <label class="button">Выбрать папку<input type="file" webkitdirectory @change="pickFolder" /></label>
      <label class="button"
        >Выбрать архив<input
          type="file"
          accept=".zip,.7z,.rar,.tar,.gz,.tgz,.bz2,.xz,.zst,.jar,.war"
          @change="pickArchive"
      /></label>
    </div>
    <label class="check">
      <input v-model="skipService" type="checkbox" />
      Не брать из папки .git, node_modules, target, build и другие служебные каталоги
    </label>
    <label class="field">
      Данных в одном QR: {{ chunkSize }} байт
      <input v-model.number="chunkSize" type="range" min="200" max="1500" step="100" />
      <small>Меньше данных: код проще прочитать. Больше: передача быстрее.</small>
    </label>
  </section>
</template>
