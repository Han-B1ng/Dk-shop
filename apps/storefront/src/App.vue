<script setup lang="ts">
import { computed, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useShop } from "./shop";
import { useMotionBudget } from "./composables/useMotionBudget";
import SiteFooter from "./components/SiteFooter.vue";
import TopBar from "./components/TopBar.vue";
import ToastMessage from "./components/ToastMessage.vue";
import SupportDrawer from "./components/SupportDrawer.vue";

const route = useRoute();
const router = useRouter();
const shop = useShop();
const shell = ref<HTMLElement>();
const idle = useMotionBudget(shell);
const viewKey = computed(() =>
  route.name === "detail" ? "detail" : route.path,
);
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
    <TopBar />
    <main class="layout storefront-main">
      <p v-if="shop.error" class="alert" role="alert">
        {{ shop.error }}
        <button class="underline" @click="router.go(0)">重试</button>
      </p>
      <p
        v-if="
          shop.announcement &&
          (route.name === 'products' ||
            (shop.simulatedOrders && route.name !== 'home'))
        "
        class="notice-bar"
      >
        {{ shop.announcement }}
      </p>
      <RouterView :key="viewKey" />
    </main>
    <SiteFooter />
    <SupportDrawer />
    <ToastMessage app />
  </div>
</template>
