<script setup lang="ts">
import { computed, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { message } from "@shop/api-client";
import { useShop } from "./shop";
import { useMotionBudget } from "./composables/useMotionBudget";
import SiteFooter from "./components/SiteFooter.vue";
import TopBar from "./components/TopBar.vue";
import ToastMessage from "./components/ToastMessage.vue";

const route = useRoute();
const router = useRouter();
const shop = useShop();
const session = ref(0);
const shell = ref<HTMLElement>();
const viewKey = computed(() => route.path + session.value);
const idle = useMotionBudget(shell);

async function logout() {
  try {
    await shop.logout();
    if (route.meta.auth || route.name === "favorites")
      await router.replace("/");
    else session.value++;
  } catch (e) {
    shop.error = message(e);
  }
}
</script>

<template>
  <div
    ref="shell"
    class="page-shell"
    :class="{
      'is-motion-idle': idle,
      'has-mobile-dock': route.name === 'detail',
    }"
  >
    <div class="atmosphere" aria-hidden="true"></div>
    <TopBar @logout="logout" />
    <main class="layout storefront-main">
      <p v-if="shop.error" class="alert" role="alert">
        {{ shop.error }}
        <button class="underline" @click="router.go(0)">重试</button>
      </p>
      <p
        v-if="route.name && route.name !== 'home' && shop.site?.announcement"
        class="notice-bar"
      >
        {{ shop.site.announcement }}
      </p>
      <RouterView :key="viewKey" />
    </main>
    <SiteFooter />
    <ToastMessage app />
  </div>
</template>
