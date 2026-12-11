<script setup lang="ts">
defineProps<{ tone: 'ok' | 'warn' | 'err' | 'info' }>();
</script>

<template>
  <span class="pill" :class="tone"><slot /></span>
</template>
