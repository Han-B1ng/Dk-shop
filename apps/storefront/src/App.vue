<script setup lang="ts">
import { ref } from "vue";
import { useShop } from "./shop";
import { message } from "@shop/api-client";
const shop = useShop();
const dark = ref(document.documentElement.dataset.theme === "dark");
function toggle() {
  dark.value = !dark.value;
  const theme = dark.value ? "dark" : "light";
  document.documentElement.dataset.theme = theme;
  try {
    localStorage.hanb1ng_shop_theme = theme;
  } catch {}
}
async function logout() {
  try {
    await shop.logout();
  } catch (e) {
    shop.error = message(e);
  }
}
</script>
<template>
  <header class="sticky top-0 z-10 border-b border-line bg-base/90 backdrop-blur-md">
    <nav class="wrap flex min-h-20 flex-wrap items-center gap-x-5 gap-y-2 py-3 text-sm">
      <RouterLink class="mr-auto text-lg font-bold" to="/">{{
        shop.site?.name || "Han_B1ng Shop"
      }}</RouterLink>
      <RouterLink to="/products">商品</RouterLink><RouterLink to="/services">服务</RouterLink>
      <RouterLink to="/favorites">收藏</RouterLink>
      <button @click="toggle">{{ dark ? "亮色" : "暗色" }}</button>
      <button v-if="shop.user.username" @click="logout">{{ shop.user.username }} · 退出</button>
      <RouterLink v-else to="/login">登录</RouterLink>
      <a v-if="shop.site" :href="shop.site.homepage">个人主页 ↗</a>
    </nav>
  </header>
  <main class="wrap space-y-7 py-8">
    <p v-if="shop.error" role="alert">{{ shop.error }} <button @click="$router.go(0)">重试</button></p>
    <p v-if="shop.site?.announcement" class="text-sm text-muted">{{ shop.site.announcement }}</p>
    <RouterView :key="$route.path" />
  </main>
  <footer class="wrap border-t border-line py-8 text-sm text-muted">
    交付范围与售后约定请在合作前确认。 <a :href="shop.site?.homepage">hanb1ng.com ↗</a>
  </footer>
</template>
