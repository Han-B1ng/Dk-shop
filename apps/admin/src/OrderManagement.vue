<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import {
  ElAlert,
  ElMessage,
  ElTag,
  ElTimeline,
  ElTimelineItem,
} from "element-plus";
import { orders, type Order } from "@shop/api-client";

const emit = defineEmits<{ error: [error: unknown] }>();

const orderStates: Record<string, string> = {
  PENDING_PAYMENT: "待支付",
  PROCESSING: "处理中",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
  CLOSED: "已关闭",
};
const paymentStates: Record<string, string> = {
  UNPAID: "未支付",
  PAID: "已支付",
};
const deliveryStates: Record<string, string> = {
  PENDING: "待交付",
  PROCESSING: "交付中",
  DELIVERED: "已交付",
  UNKNOWN: "结果未知",
  MANUAL_REVIEW: "待人工核查",
  FAILED: "交付失败",
};
const deliveryTypes: Record<string, string> = {
  CONTACT: "私信联系",
  MANUAL: "人工交付",
  DOWNLOAD: "下载",
  LICENSE_KEY: "卡密",
  API: "API",
};
const paymentResults: Record<string, string> = {
  SUCCESS: "成功",
  FAIL: "失败",
  FAILED: "失败",
  TIMEOUT: "超时",
  AMOUNT_MISMATCH: "金额异常",
  PAID: "已支付",
};

const date = new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai" });
const dateTime = new Intl.DateTimeFormat("zh-CN", {
  timeZone: "Asia/Shanghai",
  dateStyle: "short",
  timeStyle: "medium",
  hourCycle: "h23",
});
const currency = new Intl.NumberFormat("zh-CN", {
  style: "currency",
  currency: "CNY",
});
const cents = (amount: number) => Math.round(amount * 100);
const time = (value: string) => {
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? "—" : dateTime.format(parsed);
};
const byNewest = (a: string, b: string) => Date.parse(b) - Date.parse(a);
const isSuccessful = (status: string) =>
  status === "SUCCESS" || status === "PAID";
const amountMismatch = (order: Order, payment: Order["payments"][number]) =>
  cents(payment.amount) !== cents(order.amount);
const hasDeliveryIssue = (order: Order) =>
  ["UNKNOWN", "MANUAL_REVIEW", "FAILED"].includes(order.deliveryStatus);
const isPendingDelivery = (order: Order) =>
  order.status === "PROCESSING" &&
  order.paymentStatus === "PAID" &&
  order.deliveryStatus !== "DELIVERED";

const canComplete = (order: Order) =>
  isPendingDelivery(order) &&
  (order.deliveryType === "MANUAL" || order.deliveryStatus === "MANUAL_REVIEW");

const list = ref<Order[]>([]);
const stock = ref<Awaited<ReturnType<typeof orders.inventory>>>([]);
const busy = ref(false);
const loaded = ref(false);
const today = ref(date.format(new Date()));
const view = ref("orders");
const query = ref("");
const orderState = ref("");
const paymentState = ref("");
const deliveryState = ref("");
const exceptionsOnly = ref(false);
const paymentMismatchOnly = ref(false);
const selectedNo = ref("");
const detailOpen = ref(false);
const completionContent = ref("");
const importOpen = ref(false);
const importDraft = ref({ slug: "", skuName: "", codeLines: "" });

const payments = computed(() =>
  list.value
    .flatMap((order) =>
      order.payments.map((payment, index) => ({
        ...payment,
        key: order.orderNo + "/" + index,
        orderNo: order.orderNo,
        expected: order.amount,
        amountMismatch: amountMismatch(order, payment),
      })),
    )
    .sort((a, b) => byNewest(a.at, b.at)),
);
const mismatchOrderNos = computed(
  () =>
    new Set(
      payments.value
        .filter((row) => row.amountMismatch)
        .map((row) => row.orderNo),
    ),
);
const hasIssue = (order: Order) =>
  hasDeliveryIssue(order) || mismatchOrderNos.value.has(order.orderNo);
const visiblePayments = computed(() =>
  paymentMismatchOnly.value
    ? payments.value.filter((row) => row.amountMismatch)
    : payments.value,
);
const filteredOrders = computed(() => {
  const term = query.value.trim().toLowerCase();
  return list.value.filter(
    (order) =>
      (!term ||
        [order.orderNo, order.title, order.skuName, order.contact].some(
          (value) => value.toLowerCase().includes(term),
        )) &&
      (!orderState.value || order.status === orderState.value) &&
      (!paymentState.value || order.paymentStatus === paymentState.value) &&
      (!deliveryState.value || order.deliveryStatus === deliveryState.value) &&
      (!exceptionsOnly.value || hasIssue(order)),
  );
});
const selected = computed(() =>
  list.value.find((order) => order.orderNo === selectedNo.value),
);
const assignments = computed(() =>
  list.value.filter(
    (order) =>
      order.deliveryType === "LICENSE_KEY" &&
      order.deliveryStatus === "DELIVERED",
  ),
);
const counts = computed(() => {
  const isToday = (value: string) => {
    const parsed = new Date(value);
    return (
      !Number.isNaN(parsed.getTime()) && date.format(parsed) === today.value
    );
  };
  const paidCents = payments.value
    .filter(
      (row) =>
        isSuccessful(row.status) && !row.amountMismatch && isToday(row.at),
    )
    .reduce((sum, row) => sum + cents(row.amount), 0);
  return {
    today: list.value.filter((order) => isToday(order.createdAt)).length,
    volume: currency.format(paidCents / 100),
    pending: list.value.filter(isPendingDelivery).length,
    exceptions: list.value.filter(hasIssue).length,
  };
});

async function run(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  try {
    await action();
  } catch (error) {
    emit("error", error);
  } finally {
    busy.value = false;
  }
}

async function refresh() {
  const [orderList, inventory] = await Promise.all([
    orders.adminList(),
    orders.inventory(),
  ]);
  list.value = orderList.sort((a, b) => byNewest(a.createdAt, b.createdAt));
  stock.value = inventory;
  today.value = date.format(new Date());
  loaded.value = true;
}
onMounted(() => run(refresh));

function openOrder(orderNo: string) {
  selectedNo.value = orderNo;
  completionContent.value = "";
  detailOpen.value = true;
}

async function complete() {
  const order = selected.value;
  const content = completionContent.value.trim();
  if (!order || !canComplete(order) || !content) return;
  const updated = await orders.complete(order.orderNo, content);
  list.value = list.value.map((item) =>
    item.orderNo === updated.orderNo ? updated : item,
  );
  completionContent.value = "";
  ElMessage.success("模拟交付已完成");
  await refresh();
}

function openImport(item?: (typeof stock.value)[number]) {
  importDraft.value = {
    slug: item?.slug ?? "",
    skuName: item?.skuName ?? "",
    codeLines: "",
  };
  importOpen.value = true;
}

async function importCodes() {
  const { slug, skuName, codeLines } = importDraft.value;
  const codes = [
    ...new Set(
      codeLines
        .split(/\r?\n/)
        .map((line) => line.trim())
        .filter(Boolean),
    ),
  ];
  if (!slug.trim() || !skuName.trim() || !codes.length) {
    ElMessage.warning("请填写商品 Slug、规格名称及至少一条测试卡密");
    return;
  }
  if (codes.length > 100 || codes.some((code) => code.length > 500)) {
    ElMessage.warning("单次最多导入 100 条测试卡密，每条最多 500 个字符");
    return;
  }
  await orders.importCodes({
    slug: slug.trim(),
    skuName: skuName.trim(),
    codes,
  });
  importDraft.value.codeLines = "";
  importOpen.value = false;
  ElMessage.success("测试卡密已导入");
  await refresh();
}
</script>

<template>
  <el-alert
    title="仅用于模拟交易，请勿输入真实卡密或真实交付凭据。"
    type="warning"
    :closable="false"
  />

  <div class="summary-bar">
    <dl class="summary">
      <div>
        <dt>今日订单数</dt>
        <dd>{{ loaded ? counts.today : "—" }}</dd>
      </div>
      <div>
        <dt>今日模拟交易额</dt>
        <dd>{{ loaded ? counts.volume : "—" }}</dd>
      </div>
      <div>
        <dt>待交付订单</dt>
        <dd>{{ loaded ? counts.pending : "—" }}</dd>
      </div>
      <div>
        <dt>异常订单</dt>
        <dd>{{ loaded ? counts.exceptions : "—" }}</dd>
      </div>
    </dl>
    <el-button :loading="busy" @click="run(refresh)">刷新数据</el-button>
  </div>

  <el-tabs v-model="view">
    <el-tab-pane label="订单管理" name="orders">
      <div class="filters">
        <el-input
          v-model="query"
          aria-label="搜索订单"
          placeholder="订单号、商品、规格或联系方式"
          clearable
        />
        <el-select
          v-model="orderState"
          aria-label="订单状态"
          placeholder="订单状态"
          clearable
        >
          <el-option
            v-for="(label, value) in orderStates"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
        <el-select
          v-model="paymentState"
          aria-label="支付状态"
          placeholder="支付状态"
          clearable
        >
          <el-option
            v-for="(label, value) in paymentStates"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
        <el-select
          v-model="deliveryState"
          aria-label="交付状态"
          placeholder="交付状态"
          clearable
        >
          <el-option
            v-for="(label, value) in deliveryStates"
            :key="value"
            :label="label"
            :value="value"
          />
        </el-select>
        <label class="checkbox"
          ><input v-model="exceptionsOnly" type="checkbox" />只看异常</label
        >
      </div>
      <el-table
        :data="filteredOrders"
        row-key="orderNo"
        :empty-text="busy ? '正在加载…' : '没有匹配的订单'"
      >
        <el-table-column prop="orderNo" label="订单号" min-width="155" />
        <el-table-column label="商品 / 规格" min-width="145">
          <template #default="{ row }"
            >{{ row.title }}<br />{{ row.skuName }}</template
          >
        </el-table-column>
        <el-table-column label="金额" min-width="85">
          <template #default="{ row }">{{
            currency.format(row.amount)
          }}</template>
        </el-table-column>
        <el-table-column label="订单 / 支付" min-width="105">
          <template #default="{ row }">
            {{ orderStates[row.status] ?? row.status }}<br />{{
              paymentStates[row.paymentStatus] ?? row.paymentStatus
            }}
          </template>
        </el-table-column>
        <el-table-column label="交付状态" min-width="115">
          <template #default="{ row }">
            {{ deliveryStates[row.deliveryStatus] ?? row.deliveryStatus }}
            <div v-if="mismatchOrderNos.has(row.orderNo)">
              <el-tag type="danger" size="small">金额异常</el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="下单时间" min-width="155">
          <template #default="{ row }">{{ time(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button
              link
              :type="hasIssue(row) ? 'danger' : 'primary'"
              @click="openOrder(row.orderNo)"
            >
              {{ hasIssue(row) ? "核查" : "详情" }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-tab-pane>

    <el-tab-pane label="支付流水" name="payments" lazy>
      <label class="checkbox"
        ><input
          v-model="paymentMismatchOnly"
          type="checkbox"
        />只看金额异常</label
      >
      <el-table
        :data="visiblePayments"
        row-key="key"
        empty-text="暂无符合条件的模拟支付流水"
      >
        <el-table-column label="时间" min-width="150">
          <template #default="{ row }">{{ time(row.at) }}</template>
        </el-table-column>
        <el-table-column label="订单号" min-width="155">
          <template #default="{ row }">
            <el-button link type="primary" @click="openOrder(row.orderNo)">{{
              row.orderNo
            }}</el-button>
          </template>
        </el-table-column>
        <el-table-column label="订单金额" min-width="100">
          <template #default="{ row }">{{
            currency.format(row.expected)
          }}</template>
        </el-table-column>
        <el-table-column label="流水金额" min-width="100">
          <template #default="{ row }">{{
            currency.format(row.amount)
          }}</template>
        </el-table-column>
        <el-table-column label="结果" min-width="105">
          <template #default="{ row }">{{
            paymentResults[row.status] ?? row.status
          }}</template>
        </el-table-column>
        <el-table-column label="金额核对" min-width="115">
          <template #default="{ row }">
            <el-tag v-if="row.amountMismatch" type="danger">金额异常</el-tag>
            <span v-else>一致</span>
          </template>
        </el-table-column>
      </el-table>
    </el-tab-pane>

    <el-tab-pane label="测试卡密库存" name="inventory" lazy>
      <el-button type="primary" :disabled="busy" @click="openImport()"
        >导入测试卡密</el-button
      >
      <el-table :data="stock" empty-text="暂无测试卡密库存">
        <el-table-column prop="slug" label="商品 Slug" min-width="165" />
        <el-table-column prop="skuName" label="规格" min-width="130" />
        <el-table-column prop="available" label="可用数" min-width="90" />
        <el-table-column prop="used" label="已用数" min-width="90" />
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              :disabled="busy"
              @click="openImport(row)"
              >补充库存</el-button
            >
          </template>
        </el-table-column>
      </el-table>
      <h3>卡密分配记录</h3>
      <p>按已交付的卡密订单汇总，可查看交付内容和时间线。</p>
      <el-table
        :data="assignments"
        row-key="orderNo"
        empty-text="暂无已交付的卡密订单"
      >
        <el-table-column prop="orderNo" label="订单号" min-width="155" />
        <el-table-column prop="title" label="商品" min-width="150" />
        <el-table-column prop="skuName" label="规格" min-width="125" />
        <el-table-column label="记录" width="120">
          <template #default="{ row }">
            <el-button link type="primary" @click="openOrder(row.orderNo)"
              >查看交付详情</el-button
            >
          </template>
        </el-table-column>
      </el-table>
    </el-tab-pane>
  </el-tabs>

  <el-dialog
    v-model="detailOpen"
    title="模拟订单详情"
    width="min(740px, 94vw)"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
  >
    <template v-if="selected">
      <dl class="detail">
        <div>
          <dt>订单号</dt>
          <dd>{{ selected.orderNo }}</dd>
        </div>
        <div>
          <dt>商品 / 规格</dt>
          <dd>{{ selected.title }} / {{ selected.skuName }}</dd>
        </div>
        <div>
          <dt>订单金额</dt>
          <dd>{{ currency.format(selected.amount) }}</dd>
        </div>
        <div>
          <dt>联系方式</dt>
          <dd>{{ selected.contact || "—" }}</dd>
        </div>
        <div>
          <dt>下单时间</dt>
          <dd>{{ time(selected.createdAt) }}</dd>
        </div>
        <div>
          <dt>支付截止时间</dt>
          <dd>{{ time(selected.expiresAt) }}</dd>
        </div>
        <div>
          <dt>订单状态</dt>
          <dd>{{ orderStates[selected.status] ?? selected.status }}</dd>
        </div>
        <div>
          <dt>支付状态</dt>
          <dd>
            {{
              paymentStates[selected.paymentStatus] ?? selected.paymentStatus
            }}
          </dd>
        </div>
        <div>
          <dt>交付状态</dt>
          <dd>
            {{
              deliveryStates[selected.deliveryStatus] ?? selected.deliveryStatus
            }}
          </dd>
        </div>
        <div>
          <dt>交付方式</dt>
          <dd>
            {{ deliveryTypes[selected.deliveryType] ?? selected.deliveryType }}
          </dd>
        </div>
      </dl>

      <template v-if="Object.keys(selected.fields).length">
        <h3>下单填写信息</h3>
        <dl class="detail">
          <div v-for="(value, key) in selected.fields" :key="key">
            <dt>{{ key }}</dt>
            <dd>{{ value }}</dd>
          </div>
        </dl>
      </template>

      <template v-if="selected.content">
        <h3>模拟交付内容</h3>
        <p class="delivery-content">{{ selected.content }}</p>
      </template>

      <h3>支付核对</h3>
      <el-table :data="selected.payments" empty-text="暂无支付流水">
        <el-table-column label="时间" min-width="145">
          <template #default="{ row }">{{ time(row.at) }}</template>
        </el-table-column>
        <el-table-column label="流水金额" min-width="95">
          <template #default="{ row }">{{
            currency.format(row.amount)
          }}</template>
        </el-table-column>
        <el-table-column label="结果" min-width="100">
          <template #default="{ row }">{{
            paymentResults[row.status] ?? row.status
          }}</template>
        </el-table-column>
        <el-table-column label="金额核对" min-width="110">
          <template #default="{ row }">
            <el-tag
              v-if="selected && amountMismatch(selected, row)"
              type="danger"
              >金额异常</el-tag
            >
            <span v-else>一致</span>
          </template>
        </el-table-column>
      </el-table>

      <h3>订单时间线</h3>
      <el-timeline v-if="selected.events.length">
        <el-timeline-item
          v-for="(event, index) in [...selected.events].sort((a, b) =>
            byNewest(b.at, a.at),
          )"
          :key="index"
          :timestamp="time(event.at)"
          >{{ event.message }}</el-timeline-item
        >
      </el-timeline>
      <p v-else>暂无事件记录</p>

      <div v-if="selected.deliveryStatus === 'UNKNOWN'">
        <p>已模拟付款，正在核对供应商结果。转入人工核查后才能确认交付。</p>
        <el-button :loading="busy" @click="run(refresh)">刷新核查结果</el-button>
      </div>
      <form
        v-if="canComplete(selected)"
        class="editor"
        @submit.prevent="run(complete)"
      >
        <label>
          模拟交付内容
          <el-input
            v-model="completionContent"
            type="textarea"
            :rows="3"
            :disabled="busy"
            maxlength="4000"
            placeholder="填写模拟交付说明，请勿输入真实卡密或真实交付凭据"
          />
        </label>
        <div>
          <el-button
            type="primary"
            native-type="submit"
            :loading="busy"
            :disabled="!completionContent.trim()"
          >
            人工完成模拟交付
          </el-button>
        </div>
      </form>
    </template>
    <p v-else>当前列表中没有这笔订单，请刷新数据。</p>
  </el-dialog>

  <el-dialog
    v-model="importOpen"
    title="导入测试卡密"
    width="min(580px, 94vw)"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @closed="importDraft.codeLines = ''"
  >
    <form class="editor" @submit.prevent="run(importCodes)">
      <el-alert
        title="只使用虚构的测试卡密，请勿输入真实卡密。"
        type="warning"
        :closable="false"
      />
      <label
        >商品 Slug<el-input
          v-model="importDraft.slug"
          required
          maxlength="120"
          :disabled="busy"
      /></label>
      <label
        >规格名称<el-input
          v-model="importDraft.skuName"
          required
          maxlength="100"
          :disabled="busy"
      /></label>
      <label>
        测试卡密（每行一条）
        <el-input
          v-model="importDraft.codeLines"
          type="textarea"
          :rows="5"
          required
          :disabled="busy"
          placeholder="TEST-DEMO-001"
        />
      </label>
      <div>
        <el-button type="primary" native-type="submit" :loading="busy"
          >导入</el-button
        >
        <el-button :disabled="busy" @click="importOpen = false">取消</el-button>
      </div>
    </form>
  </el-dialog>
</template>

<style scoped>
.summary-bar,
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin: 16px 0;
}
.summary {
  flex: 1;
  min-width: 250px;
}
.summary,
.detail {
  display: grid;
  gap: 14px;
  margin: 0;
}
.summary {
  grid-template-columns: repeat(auto-fit, minmax(104px, 1fr));
}
.detail {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
dt {
  color: var(--el-text-color-secondary);
}
dd {
  margin: 4px 0 0;
  overflow-wrap: anywhere;
}
.summary dd {
  font-size: 20px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.filters .el-input {
  width: min(295px, 100%);
}
.filters .el-select {
  width: 136px;
}
.checkbox {
  display: inline-flex;
  align-items: center;
  width: fit-content;
}
.delivery-content {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
