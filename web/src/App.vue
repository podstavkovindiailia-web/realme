<script setup>
import { ref, watch } from 'vue'
import SendView from './components/SendView.vue'
import ReceiveView from './components/ReceiveView.vue'

const tabs = { send: 'Отправить', receive: 'Принять' }
const fromHash = () => (location.hash.slice(1) in tabs ? location.hash.slice(1) : 'send')
const tab = ref(fromHash())
watch(tab, (value) => (location.hash = value))
addEventListener('hashchange', () => (tab.value = fromHash()))
</script>

<template>
  <header>
    <h1>Realme</h1>
    <nav>
      <button v-for="(title, key) in tabs" :key="key" :aria-current="tab === key ? 'page' : null" @click="tab = key">
        {{ title }}
      </button>
    </nav>
  </header>
  <main>
    <!-- KeepAlive не нужен: показ останавливается при уходе с вкладки, а передачу помнит сервер -->
    <SendView v-if="tab === 'send'" />
    <ReceiveView v-else />
  </main>
</template>
