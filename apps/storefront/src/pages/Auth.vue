<script setup lang="ts">
import { reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, login, message } from "@shop/api-client";
import { useShop } from "../shop";
const route = useRoute(),
  router = useRouter(),
  shop = useShop();
const register = route.name === "register",
  error = ref(""),
  busy = ref(false);
const body = reactive({ username: "", password: "" });
async function submit() {
  busy.value = true;
  error.value = "";
  try {
    if (register) await api.POST("/api/v1/auth/register", { body });
    shop.user = await login(body);
    const target = String(route.query.redirect || "");
    await router.replace(
      /^\/(products(\/[a-z0-9-]+)?|favorites|services)(\?.*)?$/.test(target) ? target : "/",
    );
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <form class="panel mx-auto grid max-w-sm gap-4" @submit.prevent="submit">
    <h1>{{ register ? "注册" : "登录" }}</h1>
    <input
      v-model.trim="body.username"
      autocomplete="username"
      required
      pattern="[A-Za-z0-9_\-]{3,48}"
      aria-label="用户名"
      placeholder="用户名"
    />
    <input
      v-model="body.password"
      type="password"
      required
      minlength="8"
      maxlength="72"
      :autocomplete="register ? 'new-password' : 'current-password'"
      aria-label="密码"
      placeholder="密码"
    />
    <p class="text-sm text-muted">
      用户名限 3–48 位字母、数字、下划线或短横线。密码至少 8 字符，最多 72 字节。
    </p>
    <p v-if="error" role="alert">{{ error }}</p>
    <button class="primary" :disabled="busy">{{ register ? "注册并登录" : "登录" }}</button>
    <RouterLink :to="{ name: register ? 'login' : 'register', query: route.query }">{{
      register ? "已有账号，去登录" : "创建账号"
    }}</RouterLink>
  </form>
</template>
