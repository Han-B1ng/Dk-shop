<script setup lang="ts">
import { reactive, ref, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import { account, login, message } from "@shop/api-client";
import { policies } from "../policies";
import { useShop } from "../shop";
import Icon from "../components/Icon.vue";

const route = useRoute(),
  router = useRouter(),
  shop = useShop();
const register = route.name === "register";
const reset = route.name === "reset-password";
const emailEnabled = computed(() => shop.user.emailAuthEnabled === true);
const needsCode = computed(() => emailEnabled.value && (register || reset));
const error = ref("");
const status = ref("");
const busy = ref(false);
const sending = ref(false);
const emailInput = ref<HTMLInputElement>();
const sentTo = ref("");
const body = reactive({
  username: "",
  password: "",
  email: "",
  code: "",
  confirmation: "",
});

function editEmail() {
  sentTo.value = "";
  body.code = "";
  status.value = "";
}

async function sendCode() {
  if (
    busy.value ||
    sending.value ||
    !needsCode.value ||
    !emailInput.value?.reportValidity()
  )
    return;
  const email = body.email;
  sending.value = true;
  error.value = "";
  status.value = "";
  try {
    await account.sendCode(email, reset ? "RESET" : "REGISTER");
    if (email !== body.email) return;
    sentTo.value = email;
    status.value = reset
      ? "若该邮箱可用于找回账号，验证码将发送至该邮箱。"
      : "验证码已发送，请查看邮箱。";
  } catch (e) {
    error.value = message(e);
  } finally {
    sending.value = false;
  }
}
async function submit() {
  if (busy.value || sending.value || (reset && !emailEnabled.value)) return;
  error.value = "";
  if (needsCode.value && sentTo.value !== body.email) {
    error.value = "请先为当前邮箱获取验证码。";
    return;
  }
  if (new TextEncoder().encode(body.password).length > 72) {
    error.value = "密码不能超过 72 字节";
    return;
  }
  if (reset && body.password !== body.confirmation) {
    error.value = "两次输入的新密码不一致。";
    return;
  }
  busy.value = true;
  try {
    const { username, password, email, code } = body;
    if (reset) {
      await account.reset({ email, code, newPassword: password });
      shop.clearSession();
      shop.notify("密码已重置，请重新登录");
      await router.replace({ name: "login", query: route.query });
      return;
    }
    if (register) {
      await account.register({
        username,
        password,
        ...(needsCode.value ? { email, code } : {}),
      });
    }
    const user = await login({ username, password });
    shop.user = { emailAuthEnabled: shop.user.emailAuthEnabled, ...user };
    const target =
      typeof route.query.redirect === "string" ? route.query.redirect : "";
    await router.replace(
      /^\/(products(\/[a-z0-9-]+)?|favorites|services|account|checkout|orders(\/[a-zA-Z0-9_-]+)?|pay\/[a-zA-Z0-9_-]+(\/result)?)(\?.*)?$/.test(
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
    <h1 :class="reset ? 'text-2xl' : 'sr-only'">
      {{ reset ? "找回密码" : register ? "创建账号" : "登录" }}
    </h1>
    <nav
      v-if="!reset"
      class="grid grid-cols-2 rounded-[10px] border border-line bg-base p-1"
    >
      <RouterLink
        v-for="name in ['login', 'register']"
        :key="name"
        :to="{ name, query: route.query }"
        class="rounded-lg py-3 text-center text-muted"
        active-class="active"
        >{{ name === "login" ? "登录" : "创建账号" }}</RouterLink
      >
    </nav>
    <p v-if="reset && !emailEnabled" class="notice-bar">
      当前环境未开启邮箱找回密码。
    </p>
    <fieldset v-else class="grid min-w-0 gap-5" :disabled="busy">
      <label v-if="!reset" class="grid gap-2">
        用户名
        <span class="field">
          <Icon name="user" />
          <input
            v-model.trim="body.username"
            autocomplete="username"
            required
            pattern="[A-Za-z0-9_\-]{3,48}"
            placeholder="输入用户名"
          />
        </span>
      </label>
      <template v-if="needsCode">
        <label class="grid gap-2">
          邮箱
          <span class="field">
            <Icon name="mail" />
            <input
              ref="emailInput"
              v-model.trim="body.email"
              type="email"
              autocomplete="email"
              required
              maxlength="254"
              :disabled="sending"
              @input="editEmail"
            />
          </span>
        </label>
        <div class="flex flex-wrap items-end gap-2">
          <label class="grid min-w-[9rem] flex-1 gap-2">
            邮箱验证码
            <span class="field"
              ><input
                v-model.trim="body.code"
                required
                autocomplete="one-time-code"
                inputmode="numeric"
                maxlength="6"
                pattern="[0-9]{6}"
            /></span>
          </label>
          <button
            class="btn-secondary"
            type="button"
            :disabled="sending"
            @click="sendCode"
          >
            {{ sending ? "发送中…" : sentTo ? "重新发送" : "获取验证码" }}
          </button>
        </div>
        <p v-if="status" class="text-xs text-muted" role="status">
          {{ status }}
        </p>
      </template>
      <label class="grid gap-2">
        {{ reset ? "新密码" : "密码" }}
        <span class="field">
          <Icon name="shield" />
          <input
            v-model="body.password"
            type="password"
            required
            minlength="8"
            maxlength="72"
            :autocomplete="
              register || reset ? 'new-password' : 'current-password'
            "
            placeholder="输入密码"
          />
        </span>
      </label>
      <label v-if="reset" class="grid gap-2">
        确认新密码
        <span class="field"
          ><input
            v-model="body.confirmation"
            type="password"
            required
            minlength="8"
            maxlength="72"
            autocomplete="new-password"
        /></span>
      </label>
      <p v-if="register || reset" class="text-xs leading-5 text-muted">
        <template v-if="register"
          >用户名限 3–48 位字母、数字、下划线或短横线。</template
        >
        密码至少 8 个字符，最多 72 字节。
      </p>
    </fieldset>
    <nav
      v-if="register"
      class="flex flex-wrap gap-x-3 gap-y-1 text-xs text-muted"
      aria-label="注册说明"
    >
      <RouterLink
        v-for="(policy, document) in policies"
        :key="document"
        class="underline"
        :to="{ name: 'policy', params: { document } }"
        >{{ policy.title }}</RouterLink
      >
      <span>待经营者审核</span>
    </nav>
    <p v-if="error" class="alert" role="alert">{{ error }}</p>
    <button
      v-if="!reset || emailEnabled"
      class="btn-primary"
      :disabled="busy || sending"
    >
      {{
        busy ? "提交中…" : reset ? "重置密码" : register ? "注册并登录" : "登录"
      }}
      <Icon name="arrow-right" />
    </button>
    <RouterLink
      v-if="reset || (!register && emailEnabled)"
      class="btn-ghost"
      :to="{ name: reset ? 'login' : 'reset-password', query: route.query }"
    >
      {{ reset ? "返回登录" : "找回密码" }}
    </RouterLink>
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
