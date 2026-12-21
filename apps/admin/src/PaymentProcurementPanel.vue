<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  payments,
  procurement,
  type PaymentChannelStatus,
  type PaymentTransactionView,
  type ProcurementConfigView,
  type ProcurementOrderView,
  type SupplierProductPolicyView,
} from "@shop/api-client";

const emit = defineEmits<{ error: [error: unknown] }>();

const busy = ref(false);
const subTab = ref("payments");

const channels = ref<PaymentChannelStatus[]>([]);
const txList = ref<PaymentTransactionView[]>([]);
const procConfig = ref<ProcurementConfigView>();
const policyRows = ref<
  (SupplierProductPolicyView & { draftEnabled: boolean; draftMinProfit: number | null })[]
>([]);
const procOrders = ref<ProcurementOrderView[]>([]);

const confirmDialog = ref(false);
const confirmTarget = ref<PaymentTransactionView>();
const confirmForm = reactive({
  paidAmount: 0,
  referenceNo: "",
  note: "",
});

const channelLabels: Record<string, string> = {
  ALIPAY: "支付宝",
  WECHAT: "微信支付",
  MANUAL_QR: "人工核验收款码",
};

const txStatusLabels: Record<string, string> = {
  PENDING: "待支付",
  PAID: "已入账",
  FAILED: "失败",
  CLOSED: "已关闭",
  REFUNDED: "已退款",
};

const procStatusLabels: Record<string, string> = {
  PENDING: "待询价",
  QUOTED: "已询价",
  CIRCUIT_BROKEN: "利润熔断转人工",
  SUBMITTED: "已提交采购",
  UNKNOWN_TIMEOUT: "超时待查单",
  DELIVERED: "已自动交付",
  FAILED: "采购失败转人工",
  MANUAL_FALLBACK: "保留人工处理",
};

function txTagType(status: string) {
  if (status === "PAID") return "success";
  if (status === "PENDING") return "warning";
  if (status === "FAILED") return "danger";
  return "info";
}

function procTagType(status: string) {
  if (status === "DELIVERED") return "success";
  if (status === "CIRCUIT_BROKEN" || status === "FAILED") return "danger";
  if (status === "UNKNOWN_TIMEOUT" || status === "MANUAL_FALLBACK") return "warning";
  return "info";
}

function formatTime(value: string | null) {
  if (!value) return "—";
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? "—" : d.toLocaleString("zh-CN", { hour12: false });
}

async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  try {
    await fn();
  } catch (e) {
    emit("error", e);
  } finally {
    busy.value = false;
  }
}

async function reload() {
  const [ch, txs, cfg, policies, orders] = await Promise.all([
    payments.channels(),
    payments.adminList(),
    procurement.config(),
    procurement.products(),
    procurement.orders(),
  ]);
  channels.value = ch;
  txList.value = txs;
  procConfig.value = cfg;
  policyRows.value = policies.map((p) => ({
    ...p,
    draftEnabled: p.autoProcureEnabled,
    draftMinProfit: p.minProfitAmount,
  }));
  procOrders.value = orders;
}

onMounted(() => run(reload));

function openManualConfirm(tx: PaymentTransactionView) {
  confirmTarget.value = tx;
  confirmForm.paidAmount = Number(tx.amount);
  confirmForm.referenceNo = "";
  confirmForm.note = "";
  confirmDialog.value = true;
}

async function submitManualConfirm() {
  if (!confirmTarget.value) return;
  await ElMessageBox.confirm(
    `确认已收到付款单 ${confirmTarget.value.paymentNo} 的实付款 ¥${confirmForm.paidAmount.toFixed(2)}？确认后将立即入账并推进发货流程。`,
    "人工确认收款",
  );
  await payments.adminConfirm(confirmTarget.value.paymentNo, {
    paidAmount: confirmForm.paidAmount,
    referenceNo: confirmForm.referenceNo.trim() || undefined,
    note: confirmForm.note.trim() || undefined,
  });
  confirmDialog.value = false;
  ElMessage.success("收款已人工核验确认");
  await reload();
}

async function saveProductPolicy(row: (typeof policyRows.value)[number]) {
  await procurement.updateProduct(row.productId, {
    autoProcureEnabled: row.draftEnabled,
    minProfitAmount: row.draftMinProfit,
  });
  ElMessage.success(`已保存「${row.productSlug}」自动采购策略`);
  await reload();
}

async function reconcileOrder(requestNo: string) {
  const res = await procurement.reconcile(requestNo);
  ElMessage.success(`查单完成，当前状态：${procStatusLabels[res.status] ?? res.status}`);
  await reload();
}

defineExpose({ reload: () => run(reload) });
</script>

<template>
  <section class="pp-wrap">
    <div class="row">
      <el-radio-group v-model="subTab">
        <el-radio-button value="payments">收款渠道与人工核销</el-radio-button>
        <el-radio-button value="whitelist">自动采购白名单</el-radio-button>
        <el-radio-button value="procurement">采购流水与超时查单</el-radio-button>
      </el-radio-group>
      <el-button :loading="busy" @click="run(reload)">刷新数据</el-button>
    </div>

    <!-- 1. Payment Channels & Manual QR Confirm -->
    <template v-if="subTab === 'payments'">
      <div class="status-grid">
        <div v-for="ch in channels" :key="ch.channel" class="status-card">
          <div class="status-head">
            <strong>{{ ch.label }}</strong>
            <el-tag :type="ch.enabled ? (ch.configured ? 'success' : 'warning') : 'info'">
              {{ !ch.enabled ? "未开启" : ch.configured ? "已就绪" : "待配密钥" }}
            </el-tag>
          </div>
          <p class="hint">
            {{ ch.manualConfirm ? "人工核验入账（支持保留半自动收款码）" : "官方异步回调验签入账" }}
          </p>
        </div>
      </div>

      <el-table :data="txList" row-key="paymentNo" empty-text="暂无收款流水">
        <el-table-column prop="paymentNo" label="付款单号" min-width="190" />
        <el-table-column prop="orderNo" label="订单号" min-width="210" show-overflow-tooltip />
        <el-table-column label="渠道" width="120">
          <template #default="{ row }">{{ channelLabels[row.channel] ?? row.channel }}</template>
        </el-table-column>
        <el-table-column label="金额" width="100">
          <template #default="{ row }">¥{{ Number(row.amount).toFixed(2) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="95">
          <template #default="{ row }">
            <el-tag :type="txTagType(row.status)">
              {{ txStatusLabels[row.status] ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="providerTradeNo" label="外部单号 / 凭证" min-width="150" show-overflow-tooltip />
        <el-table-column prop="confirmedBy" label="核验人" width="95" />
        <el-table-column label="创建时间" width="165">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.channel === 'MANUAL_QR' && row.status === 'PENDING'"
              type="primary"
              size="small"
              :disabled="busy"
              @click="openManualConfirm(row)"
            >
              确认收款
            </el-button>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>

      <el-dialog v-model="confirmDialog" title="人工确认收款（半自动收款码）" width="min(460px, 94vw)">
        <div v-if="confirmTarget" class="editor">
          <p>付款单号：<strong>{{ confirmTarget.paymentNo }}</strong></p>
          <p>应付金额：<strong>¥{{ Number(confirmTarget.amount).toFixed(2) }}</strong></p>
          <label>
            核实实收金额（必须与订单金额一致）
            <el-input-number v-model="confirmForm.paidAmount" :min="0" :precision="2" :step="1" />
          </label>
          <label>
            转账单号 / 流水号（选填）
            <el-input v-model="confirmForm.referenceNo" placeholder="例如微信/支付宝账单后几位" />
          </label>
          <label>
            备注（选填）
            <el-input v-model="confirmForm.note" placeholder="核验说明" />
          </label>
          <div class="row">
            <el-button @click="confirmDialog = false">取消</el-button>
            <el-button type="primary" :loading="busy" @click="run(submitManualConfirm)">
              确认入账
            </el-button>
          </div>
        </div>
      </el-dialog>
    </template>

    <!-- 2. Hongyu Auto-Procurement Whitelist (All OFF by default) -->
    <template v-else-if="subTab === 'whitelist'">
      <el-alert
        v-if="procConfig"
        :type="procConfig.enabled && !procConfig.dryRun ? 'warning' : 'info'"
        :closable="false"
        show-icon
        style="margin-bottom: 16px"
      >
        <template #title>
          全局自动采购：{{ procConfig.enabled ? "已开启" : "已关闭（保留人工）" }}
          ｜ 演练模式(Dry-Run)：{{ procConfig.dryRun ? "开启（不发真实采购单）" : "关闭（真实采购）" }}
          ｜ 鸿宇密钥：{{ procConfig.merchantConfigured ? "已配置" : "未配置" }}
          ｜ 默认最低利润：¥{{ Number(procConfig.defaultMinProfitAmount).toFixed(2) }}
          ｜ 白名单商品数：{{ procConfig.whitelistedProductCount }}
        </template>
      </el-alert>

      <el-table :data="policyRows" row-key="productId" empty-text="暂无鸿宇映射商品">
        <el-table-column prop="externalId" label="远端ID" width="90" />
        <el-table-column prop="productSlug" label="本地 Slug" min-width="150" />
        <el-table-column prop="rawName" label="商品名称" min-width="180" show-overflow-tooltip />
        <el-table-column label="自动采购" width="110">
          <template #default="{ row }">
            <el-switch v-model="row.draftEnabled" />
          </template>
        </el-table-column>
        <el-table-column label="最低利润下限 (¥)" width="170">
          <template #default="{ row }">
            <el-input-number
              v-model="row.draftMinProfit"
              :min="0"
              :precision="2"
              :step="1"
              placeholder="默认"
              size="small"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button
              type="primary"
              size="small"
              :disabled="busy"
              @click="run(() => saveProductPolicy(row))"
            >
              保存
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </template>

    <!-- 3. Procurement Ledger & Timeout Reconciliation -->
    <template v-else>
      <el-table :data="procOrders" row-key="requestNo" empty-text="暂无自动采购流水">
        <el-table-column prop="requestNo" label="18位防重单号" width="175" />
        <el-table-column prop="orderNo" label="商城订单号" min-width="180" show-overflow-tooltip />
        <el-table-column label="售价 / 询价成本" width="150">
          <template #default="{ row }">
            ¥{{ Number(row.saleAmount).toFixed(2) }} /
            {{ row.quotedCost == null ? "—" : "¥" + Number(row.quotedCost).toFixed(2) }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="140">
          <template #default="{ row }">
            <el-tag :type="procTagType(row.status)">
              {{ procStatusLabels[row.status] ?? row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="failureReason" label="熔断/失败/说明" min-width="200" show-overflow-tooltip />
        <el-table-column prop="queryAttempts" label="查单次数" width="85" />
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'UNKNOWN_TIMEOUT' || row.status === 'SUBMITTED'"
              type="warning"
              size="small"
              :disabled="busy"
              @click="run(() => reconcileOrder(row.requestNo))"
            >
              立即查单
            </el-button>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>
    </template>
  </section>
</template>

<style scoped>
.pp-wrap {
  display: grid;
  gap: 16px;
}
.status-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 12px;
}
.status-card {
  border: 1px solid #e4e7ed;
  border-radius: 10px;
  padding: 14px;
  background: #fafafa;
}
.status-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.hint {
  margin: 8px 0 0;
  font-size: 13px;
  color: #606266;
}
.muted {
  color: #909399;
}
</style>
