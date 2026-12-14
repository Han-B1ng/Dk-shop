<script setup lang="ts">
const heart = "M12 21 3.7 12.6a5.7 5.7 0 0 1 8.3-7.8 5.7 5.7 0 0 1 8.3 7.8Z";
const paths = {
  sun: "M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.5 1.5m11 11L19 19M5 19l1.5-1.5m11-11L19 5M16 12a4 4 0 1 1-8 0 4 4 0 0 1 8 0",
  moon: "M20.8 13A9 9 0 0 1 11 3.2 9 9 0 1 0 20.8 13Z",
  "arrow-up-right": "M5 19 19 5M6 5h13v13",
  "arrow-left": "M20 12H4m6-6-6 6 6 6",
  "arrow-right": "M4 12h16m-6-6 6 6-6 6",
  down: "m6 9 6 6 6-6",
  search: "M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0Zm-2 5 6 6",
  heart, "heart-filled": heart,
  check: "m5 12 4 4L19 6",
  copy: "M8 8h12v12H8zM16 8V4H4v12h4",
  telegram: "m21 3-4 18-6-5-4 3v-6L21 3 2 10l5 3m0 0 10-6-6 9",
  wechat: "M9 18q-3 0-4-1l-3 1 1-3C-1 9 4 4 9 4q6 0 7 5M21 18l1 3-3-1c-4 2-9 0-9-4 0-3 3-5 6-5s8 3 5 7M6 9h.01M11 9h.01M14 15h.01M18 15h.01",
  mail: "M3 5h18v14H3zM3 6l9 7 9-7",
  globe: "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0M3 12h18M12 3c5 5 5 13 0 18-5-5-5-13 0-18",
  sparkles: "m10 4 2.2 6.8L19 13l-6.8 2.2L10 22l-2.2-6.8L1 13l6.8-2.2ZM19 2v6m-3-3h6",
  shield: "m12 2 8 3v6q0 7-8 11-8-4-8-11V5Zm-4 10 3 3 5-6",
  clock: "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM12 7v5l3 2",
  user: "M16 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM4 21a8 7 0 0 1 16 0",
  logout: "M11 3H4v18h7m-1-9h11m-5-5 5 5-5 5",
  close: "m6 6 12 12M6 18 18 6",
  sliders: "M3 7h4m4 0h10M3 17h10m4 0h4M11 7a2 2 0 1 1-4 0 2 2 0 0 1 4 0ZM17 17a2 2 0 1 1-4 0 2 2 0 0 1 4 0Z",
  layers: "m12 3 10 5-10 5L2 8Zm-10 9 10 5 10-5M2 16l10 5 10-5",
  reset: "M3 4v6h6M3 10a9 9 0 1 1 1 7",
  qr: "M3 3h6v6H3zM15 3h6v6h-6zM3 15h6v6H3zM15 15h3v3h3m-6 3h3m3-6v1m0 4v1M12 3v3m0 6h3m-9 0H3m9 3v3",
  info: "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM12 11v5m0-9v.5",
};
defineProps<{ name: keyof typeof paths }>();
</script>

<template>
  <svg class="icon" viewBox="0 0 24 24" :fill="name === 'heart-filled' ? 'currentColor' : 'none'"
    stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path :d="paths[name]" />
  </svg>
</template>
