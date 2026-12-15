<script setup lang="ts">
import { reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, login, message } from "@shop/api-client";
import { useShop } from "../shop";
import Icon from "../components/Icon.vue";
const route = useRoute(),
  router = useRouter(),
  shop = useShop();
const register = route.name === "register",
  error = ref(""),
  busy = ref(false);
const body = reactive({ username: "", password: "" });
async function submit() {
  if (busy.value) return;
  if (new TextEncoder().encode(body.password).length > 72) {
    error.value = "密码不能超过 72 字节";
    return;
  }
  busy.value = true;
  error.value = "";
  try {
    if (register) await api.POST("/api/v1/auth/register", { body });
    shop.user = await login(body);
    const target =
      typeof route.query.redirect === "string" ? route.query.redirect : "";
    await router.replace(
      /^\/(products(\/[a-z0-9-]+)?|favorites|services|checkout|orders(\/[a-zA-Z0-9_-]+)?|pay\/[a-zA-Z0-9_-]+(\/result)?)(\?.*)?$/.test(
        target,
      )
        ? target
        : "/",
    );
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <form
    class="panel mx-auto my-6 grid max-w-[420px] gap-5 sm:p-9"
    @submit.prevent="submit"
  >
    <div class="wordmark text-center">h<span>.</span></div>
    <h1 class="sr-only">{{ register ? "创建账号" : "登录" }}</h1>
    <nav class="grid grid-cols-2 rounded-[10px] border border-line bg-base p-1">
      <RouterLink
        v-for="name in ['login', 'register']"
        :key="name"
        :to="{ name, query: route.query }"
        class="rounded-lg py-3 text-center text-muted"
        active-class="active"
        >{{ name === "login" ? "登录" : "创建账号" }}</RouterLink
      >
    </nav>
    <label class="grid gap-2"
      >用户名
      <span class="field"
        ><Icon name="user" /><input
          v-model.trim="body.username"
          autocomplete="username"
          required
          pattern="[A-Za-z0-9_\-]{3,48}"
          placeholder="输入用户名"
      /></span>
    </label>
    <label class="grid gap-2"
      >密码
      <span class="field"
        ><Icon name="shield" /><input
          v-model="body.password"
          type="password"
          required
          minlength="8"
          maxlength="72"
          :autocomplete="register ? 'new-password' : 'current-password'"
          placeholder="输入密码"
      /></span>
    </label>
    <p class="text-xs leading-5 text-muted">
      用户名限 3–48 位字母、数字、下划线或短横线。密码至少 8 个字符，最多 72
      字节。
    </p>
    <p v-if="error" class="alert" role="alert">{{ error }}</p>
    <button class="btn-primary" :disabled="busy">
      {{ busy ? "提交中…" : register ? "注册并登录" : "登录"
      }}<Icon name="arrow-right" />
    </button>
    <RouterLink class="btn-ghost" to="/"
      ><Icon name="arrow-left" />返回商城继续浏览</RouterLink
    >
  </form>
</template>
<style scoped>
.active {
  background: var(--surface-elevated);
  color: var(--text);
  box-shadow:
    var(--inset),
    0 2px 5px var(--shadow);
}
</style>
