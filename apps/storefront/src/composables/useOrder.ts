import { onMounted, onUnmounted, ref } from "vue";
import { useRoute } from "vue-router";
import { message, orders, type Order } from "@shop/api-client";

export function useOrder() {
  const route = useRoute();
  const orderNo = String(route.params.orderNo);
  const order = ref<Order>();
  const loading = ref(true);
  const error = ref("");

  async function load() {
    loading.value = true;
    error.value = "";
    try {
      order.value = await orders.get(orderNo);
    } catch (e) {
      error.value = message(e);
    } finally {
      loading.value = false;
    }
  }

  onMounted(load);
  return { order, orderNo, loading, error, load };
}

export function useOrderClock() {
  const now = ref(Date.now());
  let timer: number;
  onMounted(() => {
    now.value = Date.now();
    timer = window.setInterval(() => (now.value = Date.now()), 1000);
  });
  onUnmounted(() => window.clearInterval(timer));
  return now;
}
