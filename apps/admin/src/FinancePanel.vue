<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  finance,
  type FinanceCategory,
  type FinancePaymentMethod,
  type FinanceProductPreset,
  type FinanceRecordInput,
  type FinanceRecordPage,
  type FinanceRecordType,
  type FinanceRecordView,
  type FinanceSummary,
} from "@shop/api-client";

const emit = defineEmits<{
  error: [e: unknown];
}>();

const busy = ref(false);
const saving = ref(false);
const summary = ref<FinanceSummary>();
const pageData = ref<FinanceRecordPage>();
const presets = ref<FinanceProductPreset[]>([]);

const filters = reactive({
  month: "",
  type: "" as FinanceRecordType | "",
  category: "" as FinanceCategory | "",
  q: "",
  page: 1,
  size: 20,
});

const typeLabels: Record<FinanceRecordType, string> = {
  SALE_INCOME: "成交收款",
  REFUND: "退款",
  EXPENSE: "运营支出",
};

const categoryLabels: Record<FinanceCategory, string> = {
  AI_GOODS: "AI 数字商品",
  RECHARGE: "代充服务",
  CUSTOM_SERVICE: "定制开发",
  DIGITAL_SELF: "自营数字商品",
  OTHER: "其他",
};

const paymentLabels: Record<FinancePaymentMethod, string> = {
  WECHAT: "微信",
  ALIPAY: "支付宝",
  USDT: "USDT",
  BANK: "银行转账",
  OTHER: "其他",
};

function todayIso(): string {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

function money(val: number | null | undefined): string {
  const n = Number(val ?? 0);
  return `¥${n.toFixed(2)}`;
}

const dialogOpen = ref(false);
const editingId = ref<number | null>(null);
const selectedPresetSlug = ref("");
const form = reactive<FinanceRecordInput>({
  recordDate: todayIso(),
  recordType: "SALE_INCOME",
  category: "AI_GOODS",
  title: "",
  productSlug: "",
  customerContact: "",
  revenueAmount: 0,
  costAmount: 0,
  feeAmount: 0,
  paymentMethod: "WECHAT",
  note: "",
});

const previewNetProfit = computed(() => {
  const rev = Number(form.revenueAmount) || 0;
  const cost = Number(form.costAmount) || 0;
  const fee = Number(form.feeAmount) || 0;
  if (form.recordType === "SALE_INCOME") {
    return +(rev - cost - fee).toFixed(2);
  }
  return +(-(rev + cost + fee)).toFixed(2);
});

const previewMarginRate = computed(() => {
  const rev = Number(form.revenueAmount) || 0;
  if (form.recordType !== "SALE_INCOME" || rev <= 0) return "0.00%";
  return `${((previewNetProfit.value / rev) * 100).toFixed(2)}%`;
});

function applyPreset(slug: string) {
  selectedPresetSlug.value = slug;
  const preset = presets.value.find((p) => p.slug === slug);
  if (!preset) return;
  form.recordType = "SALE_INCOME";
  form.category = preset.category;
  form.title = preset.title;
  form.productSlug = preset.slug;
  form.revenueAmount = Number(preset.displayPrice ?? 0);
  form.costAmount = Number(preset.referenceCost ?? 0);
}

function openCreate() {
  editingId.value = null;
  selectedPresetSlug.value = "";
  Object.assign(form, {
    recordDate: todayIso(),
    recordType: "SALE_INCOME" as FinanceRecordType,
    category: "AI_GOODS" as FinanceCategory,
    title: "",
    productSlug: "",
    customerContact: "",
    revenueAmount: 0,
    costAmount: 0,
    feeAmount: 0,
    paymentMethod: "WECHAT" as FinancePaymentMethod,
    note: "",
  });
  dialogOpen.value = true;
}

function openEdit(row: FinanceRecordView) {
  editingId.value = row.id;
  selectedPresetSlug.value = row.productSlug || "";
  Object.assign(form, {
    recordDate: row.recordDate,
    recordType: row.recordType,
    category: row.category,
    title: row.title,
    productSlug: row.productSlug || "",
    customerContact: row.customerContact || "",
    revenueAmount: Number(row.revenueAmount),
    costAmount: Number(row.costAmount),
    feeAmount: Number(row.feeAmount),
    paymentMethod: row.paymentMethod,
    note: row.note || "",
  });
  dialogOpen.value = true;
}

async function saveRecord() {
  if (!form.title.trim()) {
    ElMessage.warning("请填写收支标题");
    return;
  }
  saving.value = true;
  try {
    const payload: FinanceRecordInput = {
      recordDate: form.recordDate,
      recordType: form.recordType,
      category: form.category,
      title: form.title.trim(),
      productSlug: form.productSlug?.trim() || null,
      customerContact: form.customerContact?.trim() || null,
      revenueAmount: Number(form.revenueAmount) || 0,
      costAmount: Number(form.costAmount) || 0,
      feeAmount: Number(form.feeAmount) || 0,
      paymentMethod: form.paymentMethod,
      note: form.note?.trim() || null,
    };
    if (editingId.value) {
      await finance.update(editingId.value, payload);
      ElMessage.success("记账记录已更新");
    } else {
      await finance.create(payload);
      ElMessage.success("记账已保存");
    }
    dialogOpen.value = false;
    await reload(1);
  } catch (e) {
    emit("error", e);
  } finally {
    saving.value = false;
  }
}

async function removeRecord(row: FinanceRecordView) {
  try {
    await ElMessageBox.confirm(
      `确认删除记账流水「${row.recordNo} · ${row.title}」？`,
      "删除记账",
    );
    await finance.remove(row.id);
    ElMessage.success("已删除");
    await reload();
  } catch (e) {
    if (e !== "cancel" && e !== "close") emit("error", e);
  }
}

function csvCell(v: unknown): string {
  const s = String(v ?? "");
  if (/[",\n\r]/.test(s)) {
    return `"${s.replace(/"/g, '""')}"`;
  }
  return s;
}

async function exportCsv() {
  try {
    const res = await finance.records({
      month: filters.month,
      type: filters.type,
      category: filters.category,
      q: filters.q,
      page: 1,
      size: 100,
    });
    const header = [
      "单号",
      "日期",
      "类型",
      "分类",
      "标题",
      "商品Slug",
      "客户联系",
      "实收金额",
      "成本金额",
      "手续费",
      "净毛利",
      "收款方式",
      "备注",
    ];
    const lines = [
      header.map(csvCell).join(","),
      ...res.items.map((r) =>
        [
          r.recordNo,
          r.recordDate,
          typeLabels[r.recordType],
          categoryLabels[r.category],
          r.title,
          r.productSlug || "",
          r.customerContact || "",
          Number(r.revenueAmount).toFixed(2),
          Number(r.costAmount).toFixed(2),
          Number(r.feeAmount).toFixed(2),
          Number(r.netProfit).toFixed(2),
          paymentLabels[r.paymentMethod],
          r.note || "",
        ]
          .map(csvCell)
          .join(","),
      ),
    ];
    const blob = new Blob(["\uFEFF" + lines.join("\r\n")], {
      type: "text/csv;charset=utf-8",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = `hanb1ng-shop-finance-${filters.month || todayIso()}.csv`;
    a.click();
    URL.revokeObjectURL(url);
    ElMessage.success(`已导出 ${res.items.length} 条流水`);
  } catch (e) {
    emit("error", e);
  }
}

async function reload(targetPage = filters.page) {
  filters.page = targetPage;
  busy.value = true;
  try {
    const [sumRes, recRes, presetRes] = await Promise.all([
      finance.summary(6),
      finance.records({
        month: filters.month,
        type: filters.type,
        category: filters.category,
        q: filters.q,
        page: filters.page,
        size: filters.size,
      }),
      presets.value.length ? Promise.resolve(presets.value) : finance.productPresets(),
    ]);
    summary.value = sumRes;
    pageData.value = recRes;
    presets.value = presetRes;
  } catch (e) {
    emit("error", e);
  } finally {
    busy.value = false;
  }
}

onMounted(() => reload(1));
defineExpose({ reload });
</script>

<template>
  <div class="fin-wrap">
    <template v-if="summary">
      <div class="kpi-grid">
        <div class="kpi-card">
          <span class="kpi-label">本月实收营收</span>
          <strong class="kpi-num">{{ money(summary.currentMonth.revenue) }}</strong>
          <span class="kpi-sub">成交 {{ summary.currentMonth.orderCount }} 笔</span>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">本月成本与手续费</span>
          <strong class="kpi-num">
            {{ money(summary.currentMonth.cost + summary.currentMonth.fee) }}
          </strong>
          <span class="kpi-sub">
            成本 {{ money(summary.currentMonth.cost) }} · 手续费
            {{ money(summary.currentMonth.fee) }}
            <template v-if="summary.currentMonth.refund + summary.currentMonth.expense > 0">
              · 退/支 {{ money(summary.currentMonth.refund + summary.currentMonth.expense) }}
            </template>
          </span>
        </div>
        <div class="kpi-card highlight">
          <span class="kpi-label">本月净毛利</span>
          <strong
            class="kpi-num"
            :class="summary.currentMonth.netProfit >= 0 ? 'pos' : 'neg'"
          >
            {{ money(summary.currentMonth.netProfit) }}
          </strong>
          <span class="kpi-sub">
            本月毛利率 {{ Number(summary.currentMonth.marginRate).toFixed(2) }}%
          </span>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">历史累计净毛利</span>
          <strong
            class="kpi-num"
            :class="summary.allTime.netProfit >= 0 ? 'pos' : 'neg'"
          >
            {{ money(summary.allTime.netProfit) }}
          </strong>
          <span class="kpi-sub">
            累计营收 {{ money(summary.allTime.revenue) }} · 综合毛利率
            {{ Number(summary.allTime.marginRate).toFixed(2) }}%
          </span>
        </div>
      </div>

      <section class="panel-box">
        <div class="panel-head">
          <h3>近 6 个月毛利月报</h3>
          <div class="cat-chips">
            <el-tag
              v-for="cat in summary.byCategory"
              :key="cat.category"
              size="small"
              type="info"
            >
              {{ categoryLabels[cat.category] }}：净利 {{ money(cat.netProfit) }} ({{ cat.count }} 笔)
            </el-tag>
          </div>
        </div>
        <el-table :data="summary.monthlyReport" size="small" row-key="month">
          <el-table-column prop="month" label="月份" width="100" />
          <el-table-column prop="orderCount" label="成交单数" width="88" align="right" />
          <el-table-column label="实收营收" width="110" align="right">
            <template #default="{ row }">{{ money(row.revenue) }}</template>
          </el-table-column>
          <el-table-column label="采购成本" width="110" align="right">
            <template #default="{ row }">{{ money(row.cost) }}</template>
          </el-table-column>
          <el-table-column label="手续费" width="96" align="right">
            <template #default="{ row }">{{ money(row.fee) }}</template>
          </el-table-column>
          <el-table-column label="退款 / 支出" width="110" align="right">
            <template #default="{ row }">{{ money(row.refund + row.expense) }}</template>
          </el-table-column>
          <el-table-column label="净毛利" width="110" align="right">
            <template #default="{ row }">
              <strong :class="row.netProfit >= 0 ? 'pos' : 'neg'">
                {{ money(row.netProfit) }}
              </strong>
            </template>
          </el-table-column>
          <el-table-column label="毛利率" width="96" align="right">
            <template #default="{ row }">
              {{ Number(row.marginRate).toFixed(2) }}%
            </template>
          </el-table-column>
        </el-table>
      </section>
    </template>

    <section class="panel-box">
      <div class="toolbar">
        <div class="toolbar-left">
          <el-button type="primary" @click="openCreate">+ 记一笔</el-button>
          <el-button @click="exportCsv">导出 CSV 对账单</el-button>
          <el-button :loading="busy" @click="reload(filters.page)">刷新</el-button>
        </div>
        <form class="filters" @submit.prevent="reload(1)">
          <el-input
            v-model.trim="filters.month"
            placeholder="月份 YYYY-MM"
            clearable
            style="width: 136px"
            @clear="reload(1)"
          />
          <el-select
            v-model="filters.type"
            placeholder="全部类型"
            clearable
            style="width: 120px"
            @change="reload(1)"
          >
            <el-option value="SALE_INCOME" label="成交收款" />
            <el-option value="REFUND" label="退款" />
            <el-option value="EXPENSE" label="运营支出" />
          </el-select>
          <el-select
            v-model="filters.category"
            placeholder="全部分类"
            clearable
            style="width: 132px"
            @change="reload(1)"
          >
            <el-option value="AI_GOODS" label="AI 数字商品" />
            <el-option value="RECHARGE" label="代充服务" />
            <el-option value="CUSTOM_SERVICE" label="定制开发" />
            <el-option value="DIGITAL_SELF" label="自营数字商品" />
            <el-option value="OTHER" label="其他" />
          </el-select>
          <el-input
            v-model.trim="filters.q"
            placeholder="搜索单号/标题/客户"
            clearable
            style="width: 180px"
            @clear="reload(1)"
          />
          <el-button native-type="submit">筛选</el-button>
        </form>
      </div>

      <el-table :data="pageData?.items || []" row-key="id" size="small">
        <el-table-column prop="recordDate" label="日期" width="104" />
        <el-table-column prop="recordNo" label="流水号" width="154" />
        <el-table-column label="类型" width="88">
          <template #default="{ row }">
            <el-tag
              size="small"
              :type="row.recordType === 'SALE_INCOME' ? 'success' : row.recordType === 'REFUND' ? 'warning' : 'danger'"
            >
              {{ typeLabels[row.recordType as FinanceRecordType] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="分类" width="112">
          <template #default="{ row }">
            {{ categoryLabels[row.category as FinanceCategory] }}
          </template>
        </el-table-column>
        <el-table-column prop="title" label="标题 / 商品" min-width="180" />
        <el-table-column label="实收" width="94" align="right">
          <template #default="{ row }">{{ money(row.revenueAmount) }}</template>
        </el-table-column>
        <el-table-column label="成本" width="90" align="right">
          <template #default="{ row }">{{ money(row.costAmount) }}</template>
        </el-table-column>
        <el-table-column label="手续费" width="84" align="right">
          <template #default="{ row }">{{ money(row.feeAmount) }}</template>
        </el-table-column>
        <el-table-column label="净毛利" width="98" align="right">
          <template #default="{ row }">
            <strong :class="row.netProfit >= 0 ? 'pos' : 'neg'">
              {{ money(row.netProfit) }}
            </strong>
          </template>
        </el-table-column>
        <el-table-column label="方式" width="76">
          <template #default="{ row }">
            {{ paymentLabels[row.paymentMethod as FinancePaymentMethod] }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="116" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="removeRecord(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          background
          layout="total, prev, pager, next"
          :total="pageData?.total || 0"
          :page-size="filters.size"
          :current-page="filters.page"
          @current-change="(p: number) => reload(p)"
        />
      </div>
    </section>

    <el-dialog
      v-model="dialogOpen"
      :title="editingId ? '编辑记账流水' : '记一笔'"
      width="560px"
    >
      <el-form label-width="96px" class="fin-form">
        <el-form-item label="快捷选商品">
          <el-select
            :model-value="selectedPresetSlug"
            filterable
            clearable
            placeholder="选择在售商品自动带出售价与参考成本（可选）"
            style="width: 100%"
            @update:model-value="(val: string) => applyPreset(val)"
          >
            <el-option
              v-for="p in presets"
              :key="p.slug"
              :value="p.slug"
              :label="`${p.title}（售价 ${money(p.displayPrice)} / 成本 ${p.referenceCost != null ? money(p.referenceCost) : '自填'}）`"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="记账日期" required>
          <el-input v-model="form.recordDate" type="date" />
        </el-form-item>

        <div class="form-row-2">
          <el-form-item label="收支类型" required>
            <el-select v-model="form.recordType" style="width: 100%">
              <el-option value="SALE_INCOME" label="成交收款" />
              <el-option value="REFUND" label="退款" />
              <el-option value="EXPENSE" label="运营支出" />
            </el-select>
          </el-form-item>
          <el-form-item label="业务分类" required>
            <el-select v-model="form.category" style="width: 100%">
              <el-option value="AI_GOODS" label="AI 数字商品" />
              <el-option value="RECHARGE" label="代充服务" />
              <el-option value="CUSTOM_SERVICE" label="定制开发" />
              <el-option value="DIGITAL_SELF" label="自营数字商品" />
              <el-option value="OTHER" label="其他" />
            </el-select>
          </el-form-item>
        </div>

        <el-form-item label="收支标题" required>
          <el-input
            v-model="form.title"
            maxlength="160"
            placeholder="例如：ChatGPT Plus 代充 / 个人主页定制"
          />
        </el-form-item>

        <div class="form-row-3">
          <el-form-item label="实收/金额" required>
            <el-input-number
              v-model="form.revenueAmount"
              :min="0"
              :precision="2"
              :step="10"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="采购成本">
            <el-input-number
              v-model="form.costAmount"
              :min="0"
              :precision="2"
              :step="10"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="手续费">
            <el-input-number
              v-model="form.feeAmount"
              :min="0"
              :precision="2"
              :step="1"
              controls-position="right"
              style="width: 100%"
            />
          </el-form-item>
        </div>

        <div class="profit-preview">
          <span>
            预计本笔净毛利：
            <strong :class="previewNetProfit >= 0 ? 'pos' : 'neg'">
              {{ money(previewNetProfit) }}
            </strong>
          </span>
          <span>毛利率：<strong>{{ previewMarginRate }}</strong></span>
        </div>

        <div class="form-row-2">
          <el-form-item label="收款方式" required>
            <el-select v-model="form.paymentMethod" style="width: 100%">
              <el-option value="WECHAT" label="微信" />
              <el-option value="ALIPAY" label="支付宝" />
              <el-option value="USDT" label="USDT" />
              <el-option value="BANK" label="银行转账" />
              <el-option value="OTHER" label="其他" />
            </el-select>
          </el-form-item>
          <el-form-item label="客户联系">
            <el-input
              v-model="form.customerContact"
              maxlength="160"
              placeholder="Telegram / 微信（选填）"
            />
          </el-form-item>
        </div>

        <el-form-item label="备注">
          <el-input
            v-model="form.note"
            type="textarea"
            :rows="2"
            maxlength="2000"
            placeholder="对账说明、供应商单号等（选填）"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="dialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveRecord">
          保存记账
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.fin-wrap {
  display: grid;
  gap: 18px;
}
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 12px;
}
.kpi-card {
  border: 1px solid #e4e7ed;
  border-radius: 12px;
  padding: 16px;
  background: #fafafa;
  display: grid;
  gap: 6px;
}
.kpi-card.highlight {
  background: #f0f9eb;
  border-color: #c2e7b0;
}
.kpi-label {
  font-size: 13px;
  color: #606266;
}
.kpi-num {
  font-size: 26px;
  line-height: 1.1;
  color: #303133;
}
.kpi-sub {
  font-size: 12px;
  color: #909399;
}
.panel-box {
  border: 1px solid #ebeef5;
  border-radius: 12px;
  padding: 16px;
  background: #fff;
}
.panel-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}
.panel-head h3 {
  margin: 0;
  font-size: 15px;
}
.cat-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.toolbar {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}
.toolbar-left,
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.pager {
  margin-top: 14px;
  display: flex;
  justify-content: flex-end;
}
.pos {
  color: #2f9e44;
}
.neg {
  color: #f56c6c;
}
.form-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.form-row-3 {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr;
  gap: 8px;
}
.profit-preview {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: #f5f7fa;
  border-radius: 8px;
  padding: 10px 14px;
  margin-bottom: 16px;
  font-size: 13px;
}
</style>
