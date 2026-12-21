<script setup lang="ts">
import { computed } from "vue";
import { useRoute } from "vue-router";
import { policies } from "../policies";

const route = useRoute();
const document = computed(
  () => policies[route.params.document as keyof typeof policies],
);
const otherLinks = computed(() =>
  Object.entries(policies).filter(([key]) => key !== route.params.document),
);
</script>

<template>
  <article class="panel mx-auto my-6 max-w-[720px] space-y-6 sm:p-9">
    <header class="space-y-2 border-b border-line pb-5">
      <p class="micro">POLICY · 更新于 {{ document.updatedAt }}</p>
      <h1 class="text-3xl">{{ document.title }}</h1>
      <p class="leading-7 text-muted">{{ document.subtitle }}</p>
    </header>

    <section
      v-for="section in document.sections"
      :key="section.heading"
      class="space-y-3"
    >
      <h2 class="text-base font-semibold">{{ section.heading }}</h2>
      <ul class="list-disc space-y-2 pl-5 leading-7 text-muted">
        <li v-for="item in section.items" :key="item">{{ item }}</li>
      </ul>
    </section>

    <footer
      class="flex flex-wrap items-center justify-between gap-3 border-t border-line pt-5"
    >
      <div class="flex flex-wrap gap-2">
        <RouterLink
          v-for="[key, item] in otherLinks"
          :key="key"
          class="btn-ghost text-xs"
          :to="{ name: 'policy', params: { document: key } }"
          >{{ item.title }}</RouterLink
        >
      </div>
      <RouterLink class="btn-secondary" to="/services">查看服务与联系方式</RouterLink>
    </footer>
  </article>
</template>
