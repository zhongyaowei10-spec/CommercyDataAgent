<script setup lang="ts">
defineProps<{ name: string; sub?: string; tone: 'shop' | 'admin' }>();
</script>

<template>
  <a class="brand" :class="tone" :aria-label="name">
    <span class="mark" aria-hidden="true">橙</span>
    <span class="text">
      <b>{{ name }}</b>
      <small v-if="sub">{{ sub }}</small>
    </span>
  </a>
</template>

<style scoped>
.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  text-decoration: none;
  color: inherit;
  flex: none;
}

.mark {
  width: 40px;
  height: 40px;
  display: grid;
  place-items: center;
  border-radius: 12px;
  font-size: 19px;
  font-weight: 700;
  color: #fff;
}

.brand.shop .mark {
  background: var(--accent);
}

.brand.admin .mark {
  background: var(--accent);
  border-radius: 10px;
}

.text {
  display: grid;
  line-height: 1.2;
}

b {
  font-size: 17px;
  letter-spacing: .01em;
}

.brand.admin b {
  font-size: 16px;
  color: #fff;
}

small {
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--muted);
}

.brand.admin small {
  color: #9fb0c4;
}
</style>
