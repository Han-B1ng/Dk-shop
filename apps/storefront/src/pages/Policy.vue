<script setup lang="ts">
import { computed } from "vue";
import { useRoute } from "vue-router";
import { policies } from "../policies";

const route = useRoute();
const document = computed(
  () => policies[route.params.document as keyof typeof policies],
);
</script>

<template>
  <article class="panel mx-auto my-6 max-w-[680px] space-y-5 sm:p-9">
    <h1 class="text-3xl">{{ document.title }}</h1>
    <p class="notice-bar">待经营者审核 · 草案</p>
    <p
      v-for="paragraph in document.paragraphs"
      :key="paragraph"
      class="leading-7 text-muted"
    >
      {{ paragraph }}
    </p>
    <RouterLink class="btn-secondary" to="/services">查看联系方式</RouterLink>
  </article>
</template>
