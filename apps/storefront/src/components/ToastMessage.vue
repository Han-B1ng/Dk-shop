<script setup lang="ts">
import { useShop } from "../shop";
import Icon from "./Icon.vue";
defineProps<{ app?: boolean }>();
const shop = useShop();
</script>

<template>
  <Transition name="toast">
    <div
      v-if="shop.toast"
      class="toast-message"
      :class="{ 'app-toast': app }"
      role="status"
    >
      <Icon name="check" />{{ shop.toast }}
    </div>
  </Transition>
</template>
