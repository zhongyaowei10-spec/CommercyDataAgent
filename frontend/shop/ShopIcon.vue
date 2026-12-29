<script setup lang="ts">
const paths = {
  history:'M3 4v5h5 M3 9a9.3 9.3 0 1 1 .7 8 M12 7v5l4 2',
  home:'M4 10V6q0-2 2-2h12q2 0 2 2v4 M6 14v-2a2 2 0 0 0-4 0v5q0 2 2 2h16q2 0 2-2v-5a2 2 0 0 0-4 0v2H6 M5 19v2m14-2v2',
  headphones:'M3 15v-4a9 9 0 0 1 18 0v4 M3 13h5v8H6q-3 0-3-3z M21 13h-5v8h2q3 0 3-3z',
  cup:'M3 8h14v6a6 6 0 0 1-6 6H9a6 6 0 0 1-6-6z M17 9h2a3 3 0 0 1 0 6h-2 M6 2v3m4-3v3m4-3v3',
  lamp:'M7 3h10l4 10H3z M12 13v8M6 21h12 M17 13v4',
  bath:'M3 15h16q2 0 2 3t-2 3H5q-3 0-3-3t3-3 M19 15H5q-3 0-3-3t3-3h14q3 0 3 3t-3 3 M6 9a3 3 0 0 1 0-6h11a3 3 0 0 1 0 6 M6 6h3v6l2-1.5 2 1.5V6h4',
  down:'M12 4v16m-6-6 6 6 6-6', up:'M12 20V4m-6 6 6-6 6 6',
  sort:'M8 4v16m-4-12 4-4 4 4m4-4v16m-4-4 4 4 4-4',
  shield:'M12 2 4 5v6q0 7 8 11 8-4 8-11V5z M8.5 11l2.4 2.5L16 8.5',
  cart:'M2 3h3l2.6 12a2 2 0 0 0 2 1.6h8a2 2 0 0 0 2-1.6L22 7H6 M11 20a1 1 0 1 1-2 0 1 1 0 1 1 2 0 M19 20a1 1 0 1 1-2 0 1 1 0 1 1 2 0',
  search:'M17.5 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 0 1 15 0 M16 16l5 5',
  menu:'M3 5h18 M3 12h18 M3 19h18',
  bag:'M4 7h16l1 14H3z M8 10V6a4 4 0 1 1 8 0v4',
  wallet:'M3 8q0-2 2-2h14q2 0 2 2v11H5q-2 0-2-2V6q0-2 2-2l11-2v4 M21 11h-5v4h5',
  box:'M3 7l9-5 9 5v10l-9 5-9-5z M3 7l9 5 9-5 M12 12v10 M8 4.5l9 5v4',
  truck:'M2 17V5h13v12H8 M15 9h4l3 4v4h-2 M8 18a2 2 0 1 1-4 0 2 2 0 1 1 4 0 M20 18a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  smile:'M7.5 7v3m9-3v3 M5 14q7 9 14 0',
  next:'M9 5l7 7-7 7',arrow:'M3 12h17m-6-6 6 6-6 6',
};
defineProps<{ name: keyof typeof paths }>();
</script>

<template>
  <svg width="1em" height="1em" viewBox="0 0 24 24" fill="none" stroke="currentColor"
    stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path :d="paths[name]" />
  </svg>
</template>
