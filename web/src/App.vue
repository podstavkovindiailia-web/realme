<script setup>
import { ref, watch } from 'vue'
import SendView from './components/SendView.vue'
import ReceiveView from './components/ReceiveView.vue'

const fromHash = () => (location.hash.slice(1) === 'receive' ? 'receive' : 'send')
const tab = ref(fromHash())
watch(tab, (value) => (location.hash = value))
addEventListener('hashchange', () => (tab.value = fromHash()))
</script>

<template>
  <!-- Сторона отправки замаскирована под игру «Жизнь», поэтому без шапки приложения -->
  <SendView v-if="tab === 'send'" />
  <template v-else>
    <header>
      <h1>Realme</h1>
      <nav><button aria-current="page">Принять</button></nav>
    </header>
    <main><ReceiveView /></main>
  </template>
</template>
