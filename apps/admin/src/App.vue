<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, ElTag } from "element-plus";
import {
  account,
  api,
  ApiError,
  orders,
  pricing,
  read,
  login,
  config,
  categories,
  profile,
  message,
  type Models,
  type PricingSettings,
  type Product,
  type ProductPricing,
  type ProductPricingInput,
} from "@shop/api-client";
import ProductForm from "./ProductForm.vue";
import DashboardPanel from "./DashboardPanel.vue";
import AnalyticsPanel from "./AnalyticsPanel.vue";
import FinancePanel from "./FinancePanel.vue";
import ServiceRequestsPanel from "./ServiceRequestsPanel.vue";
import OrderManagement from "./OrderManagement.vue";
import PricingPanel from "./PricingPanel.vue";
import PricingRuleEditor from "./PricingRuleEditor.vue";
import SupportPanel from "./SupportPanel.vue";
import PaymentProcurementPanel from "./PaymentProcurementPanel.vue";
const credentials = reactive({
  username: "",
  password: "",
  email: "",
  code: "",
});
const emailAuth = ref<boolean>();
const emailInput = ref<{ input?: HTMLInputElement }>();
const sentTo = ref("");
const codeStatus = ref("");
function editEmail() {
  sentTo.value = "";
  credentials.code = "";
  codeStatus.value = "";
}
async function sendAdminCode() {
  if (!emailAuth.value || !emailInput.value?.input?.reportValidity()) return;
  const email = credentials.email.trim();
  await account.sendCode(email, "ADMIN_LOGIN");
  if (credentials.email.trim() !== email) return;
  sentTo.value = email;
  codeStatus.value = "若该邮箱可用于后台登录，验证码将发送至该邮箱。";
}
const simulatedOrders = ref(false);
const admin = ref(false),
  busy = ref(false),
  tab = ref("dashboard");
const site = ref<Models["Site"]>(),
  groups = ref<Models["Category"][]>([]);
const data = ref<Models["Page"]>(),
  q = ref(""),
  page = ref(1);
const selected = ref<Product>(),
  editing = ref(false);
const dashboardPanel = ref<{ reload: () => Promise<void> }>();
const analyticsPanel = ref<{ reload: () => Promise<void> }>();
const financePanel = ref<{ reload: () => Promise<void> }>();
const serviceRequestsPanel = ref<{ reload: (n?: number) => Promise<void> }>();
const pricingPanel = ref<{ reload: () => Promise<void> }>();
const supportPanel = ref<{ reload: () => Promise<void> }>();
const paymentProcurementPanel = ref<{ reload: () => Promise<void> }>();
const pricingDrawer = ref(false);
const drawerPricing = ref<ProductPricing>();
const drawerSettings = ref<PricingSettings>();
const group = ref({ id: 0, name: "", slug: "", sortOrder: 100, subtitle: "" });
const fields = {
  name: "商城名称",
  announcement: "公告",
  telegram: "Telegram 链接",
  homepage: "个人主页",
  wechat: "微信号",
  email: "邮箱",
};
function handleError(e: unknown) {
  if (e instanceof ApiError && [401, 403].includes(e.status)) admin.value = false;
  if (e !== "cancel" && e !== "close") ElMessage.error(message(e));
}
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  try {
    await fn();
  } catch (e) {
    handleError(e);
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
const supplier = ref<Models["SupplierStatus"]>();
const catalog = ref<Models["SupplierCatalogItem"][]>([]);
async function loadSupplier() {
  catalog.value = [];
  supplier.value = await read(api.GET("/api/v1/admin/supplier/status"));
  catalog.value = await read(api.GET("/api/v1/admin/supplier/catalog"));
}
async function syncSupplier() {
  const result = await read(api.POST("/api/v1/admin/supplier/sync"));
  ElMessage.success(
    `获取 ${result.totalFetched} 款，新增 ${result.created} 款，更新 ${result.updated} 款，停用 ${result.deactivated} 款`,
  );
  await Promise.all([load(), loadSupplier(), categories().then((v) => (groups.value = v))]);
}
async function refreshCatalogAfterSync() {
  await Promise.all([load(), categories().then((v) => (groups.value = v))]);
}
async function openPricing(item: Product) {
  const [s, p] = await Promise.all([pricing.settings(), pricing.product(item.id)]);
  drawerSettings.value = s;
  drawerPricing.value = p;
  pricingDrawer.value = true;
}
async function saveDrawerPricing(body: ProductPricingInput) {
  if (!drawerPricing.value) return;
  drawerPricing.value = await pricing.updateProduct(drawerPricing.value.productId, body);
  ElMessage.success("加价规则已保存并更新展示价");
  await load();
}
async function resetDrawerPricing() {
  if (!drawerPricing.value) return;
  drawerPricing.value = await pricing.resetProduct(drawerPricing.value.productId);
  ElMessage.success("已重置为继承默认加价");
  await load();
}
function onTabChange(name: string | number) {
  if (name === "dashboard") dashboardPanel.value?.reload();
  if (name === "analytics") analyticsPanel.value?.reload();
  if (name === "finance") financePanel.value?.reload();
  if (name === "service-requests") serviceRequestsPanel.value?.reload();
  if (name === "supplier") run(loadSupplier);
  if (name === "pricing") pricingPanel.value?.reload();
  if (name === "support") supportPanel.value?.reload();
  if (name === "payment-procurement") paymentProcurementPanel.value?.reload();
}
async function init() {
  const user = await profile();
  emailAuth.value = user.emailAuthEnabled === true;
  if (!user.admin) return;
  tab.value = "dashboard";
  admin.value = true;
  await Promise.all([
    load(),
    categories().then((v) => (groups.value = v)),
    orders.enabled().then((enabled) => (simulatedOrders.value = enabled)),
    config().then((v) => (site.value = v)),
  ]);
}
onMounted(() => run(init));
async function signIn() {
  const { username, password, email, code } = credentials;
  if (emailAuth.value && sentTo.value !== email.trim()) {
    throw Error("请先为当前管理员邮箱获取验证码");
  }
  const user = await login({
    username,
    password,
    ...(emailAuth.value ? { code: code.trim() } : {}),
  });
  credentials.password = "";
  editEmail();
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
    await api.PUT("/api/v1/admin/products/{id}", {
      params: { path: { id: selected.value.id } },
      body,
    });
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
  group.value = { id: 0, name: "", slug: "", sortOrder: 100, subtitle: "" };
}
async function saveGroup() {
  const { id, name, slug, sortOrder, subtitle } = group.value;
  const body = { name, slug, sortOrder: Number(sortOrder) || 100, subtitle: subtitle?.trim() || null };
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
    <div v-if="emailAuth === undefined" class="editor login">
      <p v-if="busy" role="status">正在加载登录设置…</p>
      <el-button v-else @click="run(init)">重试加载登录设置</el-button>
    </div>
    <form v-else-if="!admin" class="editor login" @submit.prevent="run(signIn)">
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
      <template v-if="emailAuth">
        <label>
          管理员邮箱
          <el-input
            ref="emailInput"
            v-model.trim="credentials.email"
            type="email"
            autocomplete="email"
            maxlength="254"
            required
            :disabled="busy"
            @input="editEmail"
          />
        </label>
        <label>
          邮箱验证码
          <el-input
            v-model.trim="credentials.code"
            inputmode="numeric"
            autocomplete="one-time-code"
            maxlength="6"
            pattern="[0-9]{6}"
            required
          />
        </label>
        <el-button :disabled="busy" @click="run(sendAdminCode)">
          {{ sentTo ? "重新发送验证码" : "发送验证码" }}
        </el-button>
        <p v-if="codeStatus" role="status">{{ codeStatus }}</p>
      </template>
      <el-button type="primary" native-type="submit" :loading="busy"
        >登录后台</el-button
      >
    </form>
    <el-tabs
      v-else
      v-model="tab"
      @tab-change="onTabChange"
    >
      <el-tab-pane label="工作台" name="dashboard">
        <DashboardPanel
          ref="dashboardPanel"
          @error="handleError"
          @navigate="(target) => { tab = target; onTabChange(target); }"
          @synced="() => run(refreshCatalogAfterSync)"
        />
      </el-tab-pane>
      <el-tab-pane label="流量统计" name="analytics" lazy>
        <AnalyticsPanel ref="analyticsPanel" @error="handleError" />
      </el-tab-pane>
      <el-tab-pane label="财务记账" name="finance" lazy>
        <FinancePanel ref="financePanel" @error="handleError" />
      </el-tab-pane>
      <el-tab-pane label="定制需求" name="service-requests" lazy>
        <ServiceRequestsPanel ref="serviceRequestsPanel" @error="handleError" />
      </el-tab-pane>
      <el-tab-pane label="商品" name="products">
        <form class="row" @submit.prevent="run(() => load(1))">
          <el-input v-model="q" placeholder="按名称或简介搜索" clearable />
          <el-button native-type="submit">搜索</el-button
          ><el-button type="primary" :disabled="!groups.length" @click="open()">新建商品</el-button>
        </form>
        <p v-if="!groups.length">请先创建分类。</p>
        <el-table :data="data?.items" row-key="id">
          <el-table-column prop="title" label="名称" min-width="150" />
          <el-table-column label="系列 / 锁定" min-width="140">
            <template #default="{ row }">
              <div class="flex flex-wrap gap-1">
                <el-tag v-if="row.groupKey" size="small" type="info">{{ row.groupKey }}</el-tag>
                <el-tag v-if="row.taxonomyLocked" size="small" type="success">已锁</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="sortOrder" label="权重" width="70" />
          <el-table-column label="精选" width="70">
            <template #default="{ row }"
              ><el-tag v-if="row.featured" type="warning">精选</el-tag></template
            >
          </el-table-column>
          <el-table-column label="来源" width="90">
            <template #default="{ row }">{{
              row.sourceType === "SELF" ? "自营" : "供应商"
            }}</template>
          </el-table-column>
          <el-table-column label="状态" width="110"
            ><template #default="{ row }">{{
              row.status === "PUBLISHED" ? "已上架" : row.status === "DRAFT" ? "草稿" : "已下架"
            }}</template></el-table-column
          >
          <el-table-column label="展示价" width="105">
            <template #default="{ row }">{{
              row.skus?.length ? `¥${Math.min(...row.skus.map((s: any) => s.price)).toFixed(2)}` : "—"
            }}</template>
          </el-table-column>
          <el-table-column label="操作" width="290"
            ><template #default="{ row }">
              <el-button @click="open(row)">编辑 / 上下架</el-button
              ><el-button
                v-if="row.sourceType === 'SUPPLIER'"
                type="primary"
                plain
                @click="run(() => openPricing(row))"
                >加价规则</el-button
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
        <el-drawer
          v-model="pricingDrawer"
          title="分层加价规则"
          size="min(520px, 94vw)"
          destroy-on-close
        >
          <PricingRuleEditor
            v-if="pricingDrawer && drawerPricing && drawerSettings"
            :product="drawerPricing"
            :settings="drawerSettings"
            :busy="busy"
            @save="(body) => run(() => saveDrawerPricing(body))"
            @reset="run(resetDrawerPricing)"
          />
        </el-drawer>
      </el-tab-pane>
      <el-tab-pane label="加价规则" name="pricing" lazy>
        <PricingPanel
          ref="pricingPanel"
          @error="handleError"
          @updated="() => run(() => load())"
        />
      </el-tab-pane>
      <el-tab-pane v-if="simulatedOrders" label="模拟交易" name="transactions" lazy>
        <OrderManagement @error="handleError" />
      </el-tab-pane>
      <el-tab-pane label="客服工单与知识库" name="support" lazy>
        <SupportPanel ref="supportPanel" @error="handleError" />
      </el-tab-pane>
      <el-tab-pane label="收款与采购" name="payment-procurement" lazy>
        <PaymentProcurementPanel
          ref="paymentProcurementPanel"
          @error="handleError"
        />
      </el-tab-pane>
      <el-tab-pane label="供应商 API 同步" name="supplier">
        <div class="row">
          <el-button type="primary" :disabled="busy" @click="run(syncSupplier)"
            >立即同步鸿宇商品与参考价</el-button
          >
          <el-button :loading="busy" @click="run(loadSupplier)">刷新状态与目录</el-button>
        </div>
        <div v-if="supplier" class="fields">
          <span>当前模式 · {{ supplier.mode }}</span>
          <span
            >最近同步 ·
            {{
              supplier.lastSyncedAt ? new Date(supplier.lastSyncedAt).toLocaleString() : "尚未同步"
            }}</span
          >
          <span>已同步商品 · {{ supplier.syncedCount }}</span>
          <span>活跃商品 · {{ supplier.activeCount }}</span>
        </div>
        <h3>远端商品映射</h3>
        <el-table
          :data="catalog"
          row-key="externalId"
          :empty-text="busy ? '正在加载…' : '暂无远端商品'"
        >
          <el-table-column prop="externalId" label="远端 ID" width="105" />
          <el-table-column prop="rawName" label="远端名称" min-width="190" />
          <el-table-column prop="productKind" label="类型" width="120" />
          <el-table-column label="参考价" width="110"
            ><template #default="{ row }"
              >¥{{ row.referencePrice.toFixed(2) }}</template
            ></el-table-column
          >
          <el-table-column label="远端状态" width="95"
            ><template #default="{ row }">{{
              row.remoteActive ? "活跃" : "停用"
            }}</template></el-table-column
          >
          <el-table-column label="本地商品" min-width="160"
            ><template #default="{ row }">{{
              row.mapped ? row.productSlug || row.productId : "未映射"
            }}</template></el-table-column
          >
        </el-table>
      </el-tab-pane>
      <el-tab-pane label="分类" name="categories">
        <form class="row" @submit.prevent="run(saveGroup)">
          <el-input v-model.trim="group.name" placeholder="分类名称" required /><el-input
            v-model.trim="group.slug"
            placeholder="分类 slug"
            required
          /><el-input-number
            v-model="group.sortOrder"
            :min="0"
            :max="99999"
            :precision="0"
            :controls="false"
            aria-label="排序权重"
          /><el-input v-model.trim="group.subtitle" placeholder="简短说明（选填）" /><el-button type="primary" native-type="submit">{{
            group.id ? "保存修改" : "新建分类"
          }}</el-button
          ><el-button v-if="group.id" @click="reset">取消</el-button>
        </form>
        <el-table :data="groups"
          ><el-table-column prop="sortOrder" label="权重" width="80" /><el-table-column prop="name" label="分类" /><el-table-column
            prop="slug"
            label="Slug"
          /><el-table-column prop="subtitle" label="说明" min-width="160" /><el-table-column label="操作"
            ><template #default="{ row }"
              ><el-button @click="group = { id: row.id, name: row.name, slug: row.slug, sortOrder: row.sortOrder ?? 100, subtitle: row.subtitle || '' }">编辑</el-button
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
