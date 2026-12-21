<script setup lang="ts">
import { computed, watch } from "vue";
import { useRoute } from "vue-router";
import { useShop } from "../shop";
import { useTheme } from "../composables/useTheme";
import { useScrollHeader } from "../composables/useScrollHeader";
import { useHeaderLight } from "../composables/useHeaderLight";
import Icon from "./Icon.vue";

const route = useRoute();
const shop = useShop();
const { dark, toggleTheme } = useTheme();
const { scrolled, inSections, progress, schedule } = useScrollHeader();
const { track, beam, startupBeam, starting, active, handingOff, finishSweep } =
  useHeaderLight();
const links = computed(() => [
  { path: "/", label: "首页" },
  { path: "/products", label: "商品" },
  { path: "/services", label: "服务" },
  { path: "/support", label: "客服" },
  { path: "/favorites", label: "收藏" },
  ...(shop.simulatedOrders ? [{ path: "/orders", label: "订单" }] : []),
]);

const identity = computed(() => {
  switch (route.name) {
    case "products":
      return "DIGITAL & AI CATALOG";
    case "detail":
      return "PRODUCT DETAILS";
    case "services":
      return "CUSTOM SERVICES";
    case "support":
      return "AI SUPPORT & TICKETS";
    case "favorites":
      return "SAVED ITEMS";
    case "checkout":
      return "CHECKOUT";
    case "pay":
    case "pay-result":
      return "SIMULATED PAYMENT";
    case "orders":
    case "order-detail":
      return "SHOP ORDERS";
    case "login":
    case "register":
    case "reset-password":
    case "account":
      return "SHOP ACCOUNT";
    default:
      return inSections.value ? "FEATURED & CATALOG" : "PERSONAL COMMERCE";
  }
});

watch(() => route.fullPath, schedule, { flush: "post" });
</script>

<template>
  <div class="topbar-space" aria-hidden="true"></div>
  <header class="topbar" :class="{ 'is-scrolled': scrolled }">
    <RouterLink class="brand" to="/">
      <span class="brand-mark" aria-hidden="true">h<span>.</span></span>
      <span class="brand-identity">
        <span class="brand-name">{{ shop.site?.name || "Han_B1ng Shop" }}</span>
        <span class="brand-sub">
          <Transition name="header-identity" mode="out-in">
            <span :key="identity">{{ identity }}</span>
          </Transition>
        </span>
      </span>
    </RouterLink>

    <nav class="toolbar main-nav" aria-label="主导航">
      <RouterLink
        v-for="{ path, label } in links"
        :key="path"
        :to="path"
        :class="{
          'is-current':
            route.path === path ||
            (path === '/products' && route.name === 'detail') ||
            (path === '/orders' && route.name === 'order-detail'),
        }"
        >{{ label }}</RouterLink
      >
    </nav>

    <div class="toolbar header-actions">
      <span class="toolbar-divider" aria-hidden="true"></span>
      <button
        type="button"
        class="icon-button theme-button"
        :aria-label="dark ? '切换到亮色' : '切换到暗色'"
        @click="toggleTheme"
      >
        <Transition name="spin" mode="out-in">
          <Icon :key="String(dark)" :name="dark ? 'sun' : 'moon'" />
        </Transition>
      </button>
      <RouterLink
        v-if="shop.user.username"
        class="header-account"
        :to="{ name: 'account' }"
        aria-label="个人中心"
        title="个人中心"
      >
        <span>{{ shop.user.username }}</span><Icon name="user" />
      </RouterLink>
      <RouterLink v-else class="header-account" to="/login">登录</RouterLink>
      <a
        class="nav-share"
        :href="shop.site?.homepage || 'https://hanb1ng.com'"
        target="_blank"
        rel="noopener"
        aria-label="个人主页"
        ><span>个人主页</span><Icon name="arrow-up-right"
      /></a>
    </div>

    <div
      ref="track"
      class="header-track"
      :class="{
        'is-active': active,
        'is-starting': starting,
        'is-handoff': handingOff,
      }"
      :style="{ '--scroll-progress': progress }"
      aria-hidden="true"
    >
      <div ref="beam" class="header-glow"></div>
      <div
        v-if="starting"
        ref="startupBeam"
        class="startup-glow"
        @animationend="finishSweep"
      ></div>
    </div>
  </header>
</template>
