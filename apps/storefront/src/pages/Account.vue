<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { account, ApiError, message, profile } from "@shop/api-client";
import { syncTime, useShop } from "../shop";
import Icon from "../components/Icon.vue";

const router = useRouter();
const shop = useShop();
const password = reactive({
  currentPassword: "",
  newPassword: "",
  confirmation: "",
});
const passwordError = ref("");
const sessionError = ref("");
const profileError = ref("");
const submitting = ref(false);
const leaving = ref(false);
const loading = ref(true);
const revoking = ref("");
const pendingRevoke = ref("");
const sessions = ref<Awaited<ReturnType<typeof account.sessions>>>([]);

function signInAgain() {
  shop.clearSession();
  return router.replace({ name: "login", query: { redirect: "/account" } });
}

async function loadSessions() {
  loading.value = true;
  sessionError.value = "";
  try {
    sessions.value = await account.sessions();
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) await signInAgain();
    else sessionError.value = message(e);
  } finally {
    loading.value = false;
  }
}
onMounted(loadSessions);

async function changePassword() {
  if (submitting.value || leaving.value) return;
  passwordError.value = "";
  if (password.newPassword !== password.confirmation) {
    passwordError.value = "两次输入的新密码不一致。";
    return;
  }
  if (
    [password.currentPassword, password.newPassword].some(
      (value) => new TextEncoder().encode(value).length > 72,
    )
  ) {
    passwordError.value = "密码不能超过 72 字节。";
    return;
  }
  submitting.value = true;
  try {
    await account.changePassword({
      currentPassword: password.currentPassword,
      newPassword: password.newPassword,
    });
  } catch (e) {
    passwordError.value = message(e);
    submitting.value = false;
    return;
  }
  shop.notify("密码已修改，请重新登录");
  await signInAgain();
}

async function revoke(session: (typeof sessions.value)[number]) {
  const { id, current } = session;
  if (revoking.value) return;
  revoking.value = id;
  sessionError.value = "";
  try {
    await account.revoke(id);
    if (current) {
      shop.notify("当前会话已撤销，请重新登录");
      await signInAgain();
      return;
    }
    sessions.value = sessions.value.filter((session) => session.id !== id);
    pendingRevoke.value = "";
    shop.notify("已撤销该设备的登录会话");
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) await signInAgain();
    else sessionError.value = message(e);
  } finally {
    revoking.value = "";
  }
}

async function logout() {
  if (submitting.value || leaving.value) return;
  leaving.value = true;
  profileError.value = "";
  try {
    await shop.logout();
    await router.replace("/");
  } catch (e) {
    profileError.value = message(e);
  } finally {
    leaving.value = false;
  }
}

onMounted(async () => {
  try {
    const user = await profile();
    if (!shop.user.username) return;
    if (!user.username) await signInAgain();
    else shop.user = user;
  } catch (e) {
    profileError.value = message(e);
  }
});
</script>

<template>
  <div class="mx-auto my-6 max-w-[850px] space-y-5">
    <header class="route-heading">
      <p class="micro">SHOP ACCOUNT</p>
      <h1>个人中心</h1>
    </header>
    <div class="grid items-start gap-5 md:grid-cols-2">
      <section class="panel space-y-5" aria-labelledby="profile-heading">
        <h2 id="profile-heading">账号资料</h2>
        <dl class="grid gap-4">
          <div class="space-y-1">
            <dt class="text-xs text-muted">用户名</dt>
            <dd class="break-all">{{ shop.user.username }}</dd>
          </div>
          <div class="space-y-1">
            <dt class="text-xs text-muted">邮箱</dt>
            <dd class="break-all">{{ shop.user.email || "未关联邮箱" }}</dd>
          </div>
        </dl>
        <p v-if="profileError" class="alert" role="alert">{{ profileError }}</p>
        <button
          type="button"
          class="btn-secondary"
          :disabled="leaving || submitting"
          @click="logout"
        >
          <Icon name="logout" />退出登录
        </button>
      </section>
      <form class="panel grid gap-4" @submit.prevent="changePassword">
        <h2>修改密码</h2>
        <label class="grid gap-2">
          当前密码
          <span class="field"
            ><input
              v-model="password.currentPassword"
              type="password"
              required
              maxlength="72"
              autocomplete="current-password"
          /></span>
        </label>
        <label class="grid gap-2">
          新密码
          <span class="field"
            ><input
              v-model="password.newPassword"
              type="password"
              required
              minlength="8"
              maxlength="72"
              autocomplete="new-password"
          /></span>
        </label>
        <label class="grid gap-2">
          确认新密码
          <span class="field"
            ><input
              v-model="password.confirmation"
              type="password"
              required
              minlength="8"
              maxlength="72"
              autocomplete="new-password"
          /></span>
        </label>
        <p class="text-xs text-muted">
          密码至少 8 个字符，最多 72 字节。修改后需重新登录。
        </p>
        <p v-if="passwordError" class="alert" role="alert">
          {{ passwordError }}
        </p>
        <button class="btn-primary" :disabled="submitting || leaving">
          {{ submitting ? "保存中…" : "保存新密码" }}
        </button>
      </form>
    </div>
    <section class="panel space-y-4" aria-labelledby="sessions-heading">
      <h2 id="sessions-heading">设备与会话</h2>
      <p v-if="sessionError" class="alert" role="alert">
        {{ sessionError }}
        <button type="button" class="underline" @click="loadSessions">
          刷新会话
        </button>
      </p>
      <p v-if="loading" role="status" class="text-muted">正在加载会话…</p>
      <p v-else-if="!sessions.length && !sessionError" class="text-muted">
        暂无活动会话
      </p>
      <ul v-if="sessions.length" class="divide-y divide-line">
        <li
          v-for="session in sessions"
          :key="session.id"
          class="flex flex-wrap items-center justify-between gap-3 py-3"
        >
          <div class="min-w-0 space-y-1">
            <p class="break-words">
              {{ session.device }}
              <span v-if="session.current" class="text-xs text-muted"
                >· 当前会话</span
              >
            </p>
            <p class="text-xs text-muted">
              最近活动
              <time :datetime="session.lastActiveAt">{{
                syncTime(session.lastActiveAt)
              }}</time>
            </p>
          </div>
          <div
            v-if="pendingRevoke === session.id"
            class="flex flex-wrap items-center gap-2"
          >
            <button
              type="button"
              class="btn-secondary"
              :disabled="!!revoking"
              @click="revoke(session)"
            >
              {{ revoking === session.id ? "撤销中…" : "确认撤销" }}
            </button>
            <button
              type="button"
              class="btn-ghost"
              :disabled="!!revoking"
              @click="pendingRevoke = ''"
            >
              取消
            </button>
          </div>
          <button
            v-else
            type="button"
            class="btn-secondary"
            :disabled="!!revoking"
            @click="pendingRevoke = session.id"
          >
            撤销会话
          </button>
        </li>
      </ul>
    </section>
  </div>
</template>
