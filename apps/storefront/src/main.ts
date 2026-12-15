import { createApp } from "vue";
import { createPinia } from "pinia";
import { createRouter, createWebHistory } from "vue-router";
import App from "./App.vue";
import Catalog from "./pages/Catalog.vue";
import Detail from "./pages/Detail.vue";
import Auth from "./pages/Auth.vue";
import Checkout from "./pages/Checkout.vue";
import Pay from "./pages/Pay.vue";
import Orders from "./pages/Orders.vue";
import OrderDetail from "./pages/OrderDetail.vue";
import { useShop } from "./shop";
import "./styles/main.css";

const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(to, from, saved) {
    if (saved) return saved;
    if (to.path === from.path && to.query.page === from.query.page)
      return false;
    return { top: 0 };
  },
  routes: [
    { path: "/", name: "home", component: Catalog },
    { path: "/products", name: "products", component: Catalog },
    { path: "/products/:slug", name: "detail", component: Detail },
    { path: "/services", name: "services", component: Catalog },
    { path: "/favorites", name: "favorites", component: Catalog },
    {
      path: "/checkout",
      name: "checkout",
      component: Checkout,
      meta: { auth: true },
    },
    {
      path: "/pay/:orderNo",
      name: "pay",
      component: Pay,
      meta: { auth: true },
    },
    {
      path: "/pay/:orderNo/result",
      name: "pay-result",
      component: Pay,
      meta: { auth: true },
    },
    {
      path: "/orders",
      name: "orders",
      component: Orders,
      meta: { auth: true },
    },
    {
      path: "/orders/:orderNo",
      name: "order-detail",
      component: OrderDetail,
      meta: { auth: true },
    },
    { path: "/login", name: "login", component: Auth },
    { path: "/register", name: "register", component: Auth },
    { path: "/:pathMatch(.*)*", redirect: "/products" },
  ],
});
const app = createApp(App).use(createPinia());
const shop = useShop();
router.beforeEach(async (to) => {
  await shop.init();
  if (to.meta.auth && !shop.simulatedOrders) {
    shop.notify("当前环境未启用模拟交易");
    return { name: "products" };
  }
  if ((to.meta.auth || to.name === "favorites") && !shop.user.username)
    return { name: "login", query: { redirect: to.fullPath } };
});
app.use(router).mount("#app");
