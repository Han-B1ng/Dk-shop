import { createApp } from "vue";
import { createPinia } from "pinia";
import { createRouter, createWebHistory } from "vue-router";
import App from "./App.vue";
import Catalog from "./pages/Catalog.vue";
import { useShop } from "./shop";
import { trackEvent } from "./analytics";
import "./styles/main.css";
import "./styles/support.css";

const Detail = () => import("./pages/Detail.vue");
const Support = () => import("./pages/Support.vue");
const Auth = () => import("./pages/Auth.vue");
const Account = () => import("./pages/Account.vue");
const Policy = () => import("./pages/Policy.vue");
const Checkout = () => import("./pages/Checkout.vue");
const Pay = () => import("./pages/Pay.vue");
const Orders = () => import("./pages/Orders.vue");
const OrderDetail = () => import("./pages/OrderDetail.vue");

const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(to, from, saved) {
    if (saved) return saved;
    if (to.name === "detail" && from.name === "detail") return false;
    if (to.path === from.path && to.query.page === from.query.page)
      return false;
    return { top: 0 };
  },
  routes: [
    { path: "/", name: "home", component: Catalog },
    { path: "/products", name: "products", component: Catalog },
    { path: "/products/:slug", name: "detail", component: Detail },
    { path: "/services", name: "services", component: Catalog },
    { path: "/support", name: "support", component: Support },
    { path: "/favorites", name: "favorites", component: Catalog },
    {
      path: "/checkout",
      name: "checkout",
      component: Checkout,
      meta: { auth: true, simulatedOrder: true },
    },
    {
      path: "/pay/:orderNo",
      name: "pay",
      component: Pay,
      meta: { auth: true, simulatedOrder: true },
    },
    {
      path: "/pay/:orderNo/result",
      name: "pay-result",
      component: Pay,
      meta: { auth: true, simulatedOrder: true },
    },
    {
      path: "/orders",
      name: "orders",
      component: Orders,
      meta: { auth: true, simulatedOrder: true },
    },
    {
      path: "/orders/:orderNo",
      name: "order-detail",
      component: OrderDetail,
      meta: { auth: true, simulatedOrder: true },
    },
    { path: "/login", name: "login", component: Auth },
    { path: "/register", name: "register", component: Auth },
    { path: "/reset-password", name: "reset-password", component: Auth },
    {
      path: "/account",
      name: "account",
      component: Account,
      meta: { auth: true },
    },
    {
      path: "/policies/:document(terms|privacy|after-sales)",
      name: "policy",
      component: Policy,
    },
    { path: "/:pathMatch(.*)*", redirect: "/products" },
  ],
});
const app = createApp(App).use(createPinia());
const shop = useShop();
router.beforeEach(async (to) => {
  const needsAuth = Boolean(to.meta.auth || to.name === "favorites");
  const needsOrders = Boolean(to.meta.simulatedOrder);
  if (needsAuth || needsOrders) {
    await shop.init();
  } else {
    void shop.init();
  }
  if (needsOrders && !shop.simulatedOrders) {
    shop.notify("商城当前仅开放浏览与咨询");
    return { name: "products" };
  }
  if (needsAuth && !shop.user.username)
    return { name: "login", query: { redirect: to.fullPath } };
});
const routeTitles: Record<string, string> = {
  home: "Han_B1ng Shop · 定制开发与 AI 工具商城",
  products: "全部商品 · Han_B1ng Shop",
  services: "自营技术服务 · Han_B1ng Shop",
  support: "智能客服与工单中心 · Han_B1ng Shop",
  favorites: "我的收藏 · Han_B1ng Shop",
  login: "登录 · Han_B1ng Shop",
  register: "注册 · Han_B1ng Shop",
  "reset-password": "重置密码 · Han_B1ng Shop",
  account: "账号中心 · Han_B1ng Shop",
  policy: "服务协议与说明 · Han_B1ng Shop",
};
router.afterEach((to) => {
  const key = String(to.name || "");
  if (key !== "detail") {
    document.title = routeTitles[key] || "Han_B1ng Shop";
  }
  trackEvent({ eventType: "PAGE_VIEW", route: key || to.path });
});
app.use(router).mount("#app");
