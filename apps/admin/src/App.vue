<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  api,
  ApiError,
  read,
  login,
  config,
  categories,
  profile,
  message,
  type Models,
  type Product,
} from "@shop/api-client";
import ProductForm from "./ProductForm.vue";
const credentials = reactive({ username: "", password: "" });
const admin = ref(false),
  busy = ref(false),
  tab = ref("products");
const site = ref<Models["Site"]>(),
  groups = ref<Models["Category"][]>([]);
const data = ref<Models["Page"]>(),
  q = ref(""),
  page = ref(1);
const selected = ref<Product>(),
  editing = ref(false);
const group = ref({ id: 0, name: "", slug: "" });
const fields = {
  name: "商城名称",
  announcement: "公告",
  telegram: "Telegram 链接",
  homepage: "个人主页",
  wechat: "微信号",
  email: "邮箱",
};
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  try {
    await fn();
  } catch (e) {
    if (e instanceof ApiError && [401, 403].includes(e.status)) admin.value = false;
    if (e !== "cancel" && e !== "close") ElMessage.error(message(e));
  } finally {
    busy.value = false;
  }
}
async function load(n = page.value) {
  const params = { query: { page: n, size: 12, q: q.value } };
  const result = await read(api.GET("/api/v1/admin/products", { params }));
  if (!result.items.length && n > 1) return load(1);
  data.value = result;
  page.value = n;
}
async function init() {
  const user = await profile();
  if (!user.admin) return;
  admin.value = true;
  await Promise.all([
    load(),
    categories().then((v) => (groups.value = v)),
    config().then((v) => (site.value = v)),
  ]);
}
onMounted(() => run(init));
async function signIn() {
  const user = await login(credentials);
  credentials.password = "";
  if (!user.admin) throw Error("当前账号没有管理员权限");
  await init();
}
async function logout() {
  await api.POST("/api/v1/auth/logout");
  location.reload();
}
function open(item?: Product) {
  selected.value = item;
  editing.value = true;
}
async function save(body: Models["ProductInput"]) {
  if (selected.value)
    await api.PUT("/api/v1/admin/products/{id}", { params: { path: { id: selected.value.id } }, body });
  else await api.POST("/api/v1/admin/products", { body });
  editing.value = false;
  ElMessage.success("商品已保存");
  await load();
}
async function remove(item: Product) {
  await ElMessageBox.confirm(
    "将一并删除规格、图片关联与用户收藏。确认删除「" + item.title + "」？",
    "删除商品",
  );
  await api.DELETE("/api/v1/admin/products/{id}", { params: { path: { id: item.id } } });
  await load();
}
function reset() {
  group.value = { id: 0, name: "", slug: "" };
}
async function saveGroup() {
  const { id, ...body } = group.value;
  if (id) await api.PUT("/api/v1/admin/categories/{id}", { params: { path: { id } }, body });
  else await api.POST("/api/v1/admin/categories", { body });
  reset();
  groups.value = await categories();
}
async function removeGroup(item: Models["Category"]) {
  await ElMessageBox.confirm("确认删除「" + item.name + "」？", "删除分类");
  await api.DELETE("/api/v1/admin/categories/{id}", { params: { path: { id: item.id } } });
  reset();
  groups.value = await categories();
}
async function saveSite() {
  if (!site.value) return;
  await api.PUT("/api/v1/admin/site/config", { body: site.value });
  ElMessage.success("站点配置已保存");
}
</script>
<template>
  <main>
    <header>
      <h1>商店管理</h1>
      <el-button v-if="admin" @click="run(logout)">退出</el-button>
    </header>
    <form v-if="!admin" class="editor login" @submit.prevent="run(signIn)">
      <el-input
        v-model="credentials.username"
        autocomplete="username"
        placeholder="管理员账号"
        required
      />
      <el-input
        v-model="credentials.password"
        autocomplete="current-password"
        placeholder="密码"
        type="password"
        required
      />
      <el-button type="primary" native-type="submit" :loading="busy">登录后台</el-button>
    </form>
    <el-tabs v-else v-model="tab">
      <el-tab-pane label="商品" name="products">
        <form class="row" @submit.prevent="run(() => load(1))">
          <el-input v-model="q" placeholder="按名称或简介搜索" clearable />
          <el-button native-type="submit">搜索</el-button
          ><el-button type="primary" :disabled="!groups.length" @click="open()">新建商品</el-button>
        </form>
        <p v-if="!groups.length">请先创建分类。</p>
        <el-table :data="data?.items" row-key="id">
          <el-table-column prop="title" label="名称" min-width="150" />
          <el-table-column prop="slug" label="Slug" min-width="150" />
          <el-table-column label="状态" width="110"
            ><template #default="{ row }">{{
              row.status === "PUBLISHED" ? "已上架" : row.status === "DRAFT" ? "草稿" : "已下架"
            }}</template></el-table-column
          >
          <el-table-column label="操作" width="220"
            ><template #default="{ row }">
              <el-button @click="open(row)">编辑 / 上下架</el-button
              ><el-button type="danger" link @click="run(() => remove(row))">删除</el-button>
            </template></el-table-column
          ></el-table
        >
        <el-pagination
          layout="prev,pager,next,total"
          :current-page="page"
          :page-size="12"
          :total="data?.total || 0"
          @current-change="(n: number) => run(() => load(n))"
        />
        <el-dialog
          v-model="editing"
          destroy-on-close
          :title="selected ? '编辑商品' : '新建商品'"
          width="min(720px, 94vw)"
        >
          <ProductForm
            v-if="editing"
            :item="selected"
            :groups="groups"
            :busy="busy"
            @save="(body) => run(() => save(body))"
            @close="editing = false"
          />
        </el-dialog>
      </el-tab-pane>
      <el-tab-pane label="分类" name="categories">
        <form class="row" @submit.prevent="run(saveGroup)">
          <el-input v-model.trim="group.name" placeholder="分类名称" required /><el-input
            v-model.trim="group.slug"
            placeholder="分类 slug"
            required
          /><el-button type="primary" native-type="submit">{{
            group.id ? "保存修改" : "新建分类"
          }}</el-button
          ><el-button v-if="group.id" @click="reset">取消</el-button>
        </form>
        <el-table :data="groups"
          ><el-table-column prop="name" label="分类" /><el-table-column
            prop="slug"
            label="Slug"
          /><el-table-column label="操作"
            ><template #default="{ row }"
              ><el-button @click="group = { ...row }">编辑</el-button
              ><el-button link type="danger" @click="run(() => removeGroup(row))"
                >删除</el-button
              ></template
            ></el-table-column
          ></el-table
        >
      </el-tab-pane>
      <el-tab-pane label="站点与联系方式" name="site"
        ><form v-if="site" class="editor" @submit.prevent="run(saveSite)">
          <label v-for="(label, key) in fields" :key="key"
            >{{ label }}<el-input v-model="site[key]"
          /></label>
          <el-button type="primary" native-type="submit" :loading="busy">保存站点配置</el-button>
        </form></el-tab-pane
      >
    </el-tabs>
  </main>
</template>
<style>
body {
  margin: 0;
  background: #f5f7fa;
  color: #303133;
  font: 15px system-ui;
}
main {
  max-width: 1050px;
  margin: 5vh auto;
  background: white;
  padding: 28px;
  border-radius: 16px;
}
header,
.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}
.editor,
label,
.fields {
  display: grid;
  gap: 12px;
}
.fields {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
label {
  gap: 6px;
}
.editor {
  max-width: 680px;
}
.login {
  max-width: 350px;
  margin: 40px auto;
}
.el-pagination {
  margin-top: 20px;
}
.row .el-input-number {
  flex-shrink: 0;
  width: 110px;
}
@media (max-width: 640px) {
  .fields {
    grid-template-columns: 1fr;
  }
  .row {
    flex-wrap: wrap;
  }
}
</style>
