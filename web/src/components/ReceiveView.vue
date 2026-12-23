<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { incoming } from '../api.js'
import { formatSize } from '../format.js'

const transfers = ref(null)
const error = ref('')
const serverUrl = location.origin
let timer

async function refresh() {
  clearTimeout(timer)
  try {
    transfers.value = await incoming.list()
    error.value = ''
  } catch (e) {
    error.value = e.message
  }
  if (timer !== null) timer = setTimeout(refresh, 1000)
}

async function remove(transfer) {
  const what = transfer.status === 'READY' ? `архив ${transfer.name}` : 'незавершённую передачу'
  if (!confirm(`Удалить ${what} с сервера?`)) return
  try {
    await incoming.remove(transfer.id)
  } catch (e) {
    error.value = e.message
    return
  }
  refresh()
}

const percent = (t) => Math.floor((t.receivedChunks / t.totalChunks) * 100)

onMounted(refresh)
onBeforeUnmount(() => {
  clearTimeout(timer)
  timer = null
})
</script>

<template>
  <p v-if="error" class="error" role="alert">{{ error }}</p>

  <section v-if="transfers && !transfers.length" class="card">
    <h2>Жду первый чанк</h2>
    <p>
      Укажите в приложении на телефоне адрес этого сервера и наведите камеру на экран с QR. Эта страница открыта по
      адресу <strong>{{ serverUrl }}</strong
      >. Если это localhost, телефону нужен адрес компьютера в сети.
    </p>
  </section>

  <article v-for="t in transfers" :key="t.id" class="card transfer" :class="t.status.toLowerCase()">
    <div class="status" role="status">
      <template v-if="t.status === 'READY'"><span class="mark">✓</span> Готово</template>
      <template v-else-if="t.status === 'FAILED'">Архив повреждён</template>
      <template v-else>Принимаю: {{ percent(t) }}%</template>
    </div>

    <progress :value="t.receivedChunks" :max="t.totalChunks" aria-label="Получено чанков"></progress>
    <p>
      Получено чанков: {{ t.receivedChunks }} из {{ t.totalChunks }}{{ t.status === 'RECEIVING' ? `, осталось ${t.totalChunks - t.receivedChunks}` : '' }}
    </p>

    <template v-if="t.status === 'READY'">
      <p>
        <strong>{{ t.name }}</strong
        >, {{ formatSize(t.size) }}. Показ QR можно остановить.
      </p>
      <p class="hint hash">SHA-256: {{ t.sha256 }}</p>
    </template>
    <p v-if="t.status === 'FAILED'">Контрольная сумма не сошлась. Удалите передачу и отсканируйте её заново.</p>

    <div class="row">
      <a v-if="t.status === 'READY'" class="button" :href="incoming.archiveUrl(t.id)">Скачать архив</a>
      <button class="secondary" @click="remove(t)">Удалить</button>
    </div>
    <p class="hint">Начато {{ new Date(t.startedAt).toLocaleString('ru') }}</p>
  </article>
</template>
