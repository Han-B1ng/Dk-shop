<script setup lang="ts">
import { useShop } from "../shop";
import { policies } from "../policies";
const shop = useShop();
const links = [
  ["/", "首页"],
  ["/products", "商品"],
  ["/services", "服务"],
  ["/support", "客服中心"],
  ...Object.entries(policies).map(([document, { title }]) => [
    "/policies/" + document,
    title,
  ]),
];
</script>

<template>
  <footer class="site-footer">
    <div class="layout footer-inner">
      <RouterLink class="footer-wordmark" to="/" aria-label="返回首页"
        >h<span>.</span></RouterLink
      >
      <span>© 2026 Han_B1ng / shop.hanb1ng.com</span>
      <nav class="footer-nav" aria-label="页脚导航">
        <template v-for="[path, label] in links" :key="path">
          <span class="footer-divider" aria-hidden="true">/</span>
          <RouterLink :to="path">{{ label }}</RouterLink>
        </template>
      </nav>
      <a
        class="footer-credit"
        :href="shop.site?.homepage || 'https://hanb1ng.com'"
        target="_blank"
        rel="noopener"
        >HANB1NG.COM · DK CONNECT SYSTEM ↗</a
      >
    </div>
  </footer>
</template>
