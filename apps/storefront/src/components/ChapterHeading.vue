<script setup lang="ts">
defineProps<{
  index: string;
  label: string;
  title: string;
  level?: "h1" | "h2";
}>();
</script>

<template>
  <div class="section-bar">
    <div class="layout section-bar-inner">
      <span class="section-index">{{ index }} /</span>
      <span class="section-bar-title">{{ label }}</span>
    </div>
  </div>
  <div class="section-header">
    <component :is="level || 'h2'">{{ title }}</component>
    <slot />
  </div>
</template>
