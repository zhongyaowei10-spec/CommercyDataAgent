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
  border-radius: 10px;
  font-family: var(--font-display);
  font-size: 19px;
  font-weight: 400;
  color: #fff;
  background: #000;
}

.brand.shop .mark {
  background: #000;
}

.brand.admin .mark {
  color: #000;
  background: #fff;
}

.text {
  display: grid;
  line-height: 1.2;
}

b {
  font-family: var(--font-display);
  font-size: 18px;
  font-weight: 400;
  letter-spacing: .02em;
}

.brand.admin b {
  font-size: 16px;
  color: #fff;
  font-weight: 400;
}

small {
  margin-top: 2px;
  font-size: 11.5px;
  font-weight: 400;
  letter-spacing: .04em;
  color: var(--muted);
}

.brand.admin small {
  color: #a1a1aa;
}
</style>
