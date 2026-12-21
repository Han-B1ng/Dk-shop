<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import {
  pricing,
  type DefaultMarkupMode,
  type PricingSettings,
  type ProductPricing,
  type ProductPricingInput,
} from "@shop/api-client";
import PricingRuleEditor from "./PricingRuleEditor.vue";

const emit = defineEmits<{
  error: [err: unknown];
  updated: [];
}>();

const busy = ref(false);
const query = ref("");
const settings = ref<PricingSettings>({
  defaultMode: "FIXED_MARKUP",
  defaultValue: 10,
  minMarkup: 0,
  updatedAt: "",
});
const settingsForm = reactive<{
  defaultMode: DefaultMarkupMode;
  defaultValue: number;
  minMarkup: number;
}>({
  defaultMode: "FIXED_MARKUP",
  defaultValue: 10,
  minMarkup: 0,
});
const products = ref<ProductPricing[]>([]);
const selectedId = ref<number | null>(null);
const filterMode = ref<"ALL" | "CUSTOM" | "INHERIT" | "INVERTED">("ALL");

function isCustomRule(p: ProductPricing) {
  return p.ruleMode !== "INHERIT" || p.skus.some((s) => s.ruleMode !== "INHERIT");
}

const stats = computed(() => {
  const total = products.value.length;
  const custom = products.value.filter(isCustomRule).length;
  const inverted = products.value.filter((p) => p.costInverted).length;
  return { total, custom, inherit: total - custom, inverted };
});

const filteredProducts = computed(() => {
  if (filterMode.value === "CUSTOM") return products.value.filter(isCustomRule);
  if (filterMode.value === "INHERIT") return products.value.filter((p) => !isCustomRule(p));
  if (filterMode.value === "INVERTED") return products.value.filter((p) => p.costInverted);
  return products.value;
});

const selectedProduct = computed(
  () =>
    filteredProducts.value.find((p) => p.productId === selectedId.value) ??
    filteredProducts.value[0] ??
    null,
);

const globalModeOptions: { value: DefaultMarkupMode; label: string }[] = [
  { value: "FIXED_MARKUP", label: "固定加价（元）" },
  { value: "PERCENT_MARKUP", label: "比例加价（%）" },
];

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

async function loadAll() {
  const [s, list] = await Promise.all([pricing.settings(), pricing.products(query.value)]);
  settings.value = s;
  settingsForm.defaultMode = s.defaultMode;
  settingsForm.defaultValue = s.defaultValue;
  settingsForm.minMarkup = s.minMarkup;
  products.value = list;
  if (!list.length) {
    selectedId.value = null;
  } else if (!selectedId.value || !list.some((p) => p.productId === selectedId.value)) {
    selectedId.value = list[0].productId;
  }
}

async function searchProducts() {
  const list = await pricing.products(query.value);
  products.value = list;
  if (!list.length) {
    selectedId.value = null;
  } else if (!selectedId.value || !list.some((p) => p.productId === selectedId.value)) {
    selectedId.value = list[0].productId;
  }
}

async function saveGlobalSettings() {
  const res = await pricing.updateSettings({
    defaultMode: settingsForm.defaultMode,
    defaultValue: Number(settingsForm.defaultValue) || 0,
    minMarkup: Number(settingsForm.minMarkup) || 0,
  });
  settings.value = res.settings;
  ElMessage.success(
    `全局默认加价已保存，已重算 ${res.recalculatedProducts} 款商品 / ${res.recalculatedSkus} 个规格`,
  );
  await searchProducts();
  emit("updated");
}

async function saveProductRule(body: ProductPricingInput) {
  if (!selectedProduct.value) return;
  const updated = await pricing.updateProduct(selectedProduct.value.productId, body);
  products.value = products.value.map((p) =>
    p.productId === updated.productId ? updated : p,
  );
  ElMessage.success("加价规则已保存并更新展示价");
  emit("updated");
}

async function resetProductRule() {
  if (!selectedProduct.value) return;
  const updated = await pricing.resetProduct(selectedProduct.value.productId);
  products.value = products.value.map((p) =>
    p.productId === updated.productId ? updated : p,
  );
  ElMessage.success("已重置为继承默认加价");
  emit("updated");
}

function ruleBadgeText(p: ProductPricing) {
  if (p.ruleMode === "FIXED_PRICE") return `固定 ¥${(p.ruleValue ?? 0).toFixed(2)}`;
  if (p.ruleMode === "FIXED_MARKUP") return `+¥${(p.ruleValue ?? 0).toFixed(2)}`;
  if (p.ruleMode === "PERCENT_MARKUP") return `+${(p.ruleValue ?? 0).toFixed(0)}%`;
  const hasSkuOverride = p.skus.some((s) => s.ruleMode !== "INHERIT");
  return hasSkuOverride ? "SKU 独立规则" : "继承默认";
}

onMounted(() => run(loadAll));
defineExpose({ reload: () => run(loadAll) });
</script>

<template>
  <div class="pricing-panel">
    <section class="global-card">
      <div class="global-card-head">
        <div>
          <h3>全局默认加价规则</h3>
          <p class="global-hint">
            仅对供应商（SUPPLIER）商品生效；保存后将自动重算所有继承默认规则的商品展示价。
          </p>
        </div>
        <span v-if="settings.updatedAt" class="updated-at">
          更新于 {{ new Date(settings.updatedAt).toLocaleString() }}
        </span>
      </div>
      <form class="global-form" @submit.prevent="run(saveGlobalSettings)">
        <label class="inline-field">
          <span>加价方式</span>
          <el-select v-model="settingsForm.defaultMode" :disabled="busy" style="width: 170px">
            <el-option
              v-for="opt in globalModeOptions"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
        </label>
        <label class="inline-field">
          <span>{{ settingsForm.defaultMode === "PERCENT_MARKUP" ? "加价比例（%）" : "加价金额（元）" }}</span>
          <el-input-number
            v-model="settingsForm.defaultValue"
            :min="0"
            :precision="2"
            :step="settingsForm.defaultMode === 'PERCENT_MARKUP' ? 1 : 5"
            :disabled="busy"
            controls-position="right"
          />
        </label>
        <label v-if="settingsForm.defaultMode === 'PERCENT_MARKUP'" class="inline-field">
          <span>最低加价保护（元）</span>
          <el-input-number
            v-model="settingsForm.minMarkup"
            :min="0"
            :precision="2"
            :step="1"
            :disabled="busy"
            controls-position="right"
          />
        </label>
        <el-button type="primary" native-type="submit" :loading="busy">
          保存全局默认加价
        </el-button>
      </form>
    </section>

    <div class="pricing-workspace">
      <aside class="product-picker">
        <div class="picker-stats">
          <span>共 <strong>{{ stats.total }}</strong> 款</span>
          <span>单独定价 <strong>{{ stats.custom }}</strong></span>
          <span :class="{ danger: stats.inverted > 0 }">
            倒挂预警 <strong>{{ stats.inverted }}</strong>
          </span>
        </div>
        <form class="picker-search" @submit.prevent="run(searchProducts)">
          <el-input
            v-model="query"
            placeholder="搜索供应商商品名称 / slug"
            clearable
            @clear="run(searchProducts)"
          />
          <el-button native-type="submit" :disabled="busy">搜索</el-button>
        </form>
        <div class="picker-filters" role="group" aria-label="规则筛选">
          <button
            type="button"
            class="filter-chip"
            :class="{ active: filterMode === 'ALL' }"
            @click="filterMode = 'ALL'"
          >
            全部 ({{ stats.total }})
          </button>
          <button
            type="button"
            class="filter-chip"
            :class="{ active: filterMode === 'CUSTOM' }"
            @click="filterMode = 'CUSTOM'"
          >
            已自定义 ({{ stats.custom }})
          </button>
          <button
            type="button"
            class="filter-chip"
            :class="{ active: filterMode === 'INHERIT' }"
            @click="filterMode = 'INHERIT'"
          >
            继承默认 ({{ stats.inherit }})
          </button>
          <button
            type="button"
            class="filter-chip"
            :class="{ active: filterMode === 'INVERTED', warn: stats.inverted > 0 }"
            @click="filterMode = 'INVERTED'"
          >
            倒挂 ({{ stats.inverted }})
          </button>
        </div>
        <div class="picker-list">
          <button
            v-for="item in filteredProducts"
            :key="item.productId"
            type="button"
            class="picker-item"
            :class="{ active: selectedProduct?.productId === item.productId }"
            @click="selectedId = item.productId"
          >
            <div class="picker-item-top">
              <span class="picker-title">{{ item.title }}</span>
              <span class="picker-rule-tag" :class="{ custom: isCustomRule(item) }">
                {{ ruleBadgeText(item) }}
              </span>
            </div>
            <div class="picker-item-bottom">
              <span>成本 ¥{{ item.referencePrice.toFixed(2) }}</span>
              <strong class="picker-display-price" :class="{ inverted: item.costInverted }">
                展示 ¥{{ (item.skus[0]?.displayPrice ?? item.estimatedDisplayPrice).toFixed(2) }}
              </strong>
            </div>
          </button>
          <p v-if="!filteredProducts.length" class="empty-tip">
            {{
              products.length
                ? "当前筛选条件下暂无匹配商品。"
                : "暂无供应商商品，请先在「供应商 API 同步」中同步。"
            }}
          </p>
        </div>
      </aside>

      <section class="rule-workspace">
        <PricingRuleEditor
          v-if="selectedProduct"
          :product="selectedProduct"
          :settings="settings"
          :busy="busy"
          @save="(body) => run(() => saveProductRule(body))"
          @reset="run(resetProductRule)"
        />
        <p v-else class="empty-tip">请选择左侧任意供应商商品以配置分层加价规则。</p>
      </section>
    </div>
  </div>
</template>

<style scoped>
.pricing-panel {
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.global-card {
  background: #f8fafc;
  border: 1px solid #e5e7eb;
  border-radius: 14px;
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.global-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
.global-card-head h3 {
  margin: 0 0 4px;
  font-size: 16px;
  color: #1f2329;
}
.global-hint {
  margin: 0;
  font-size: 13px;
  color: #6b7280;
}
.updated-at {
  font-size: 12px;
  color: #8c939d;
}
.global-form {
  display: flex;
  align-items: flex-end;
  gap: 14px;
  flex-wrap: wrap;
}
.inline-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
  color: #4b5563;
}
.pricing-workspace {
  display: grid;
  grid-template-columns: 320px minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}
.product-picker {
  display: flex;
  flex-direction: column;
  gap: 12px;
  border: 1px solid #e5e7eb;
  border-radius: 14px;
  padding: 14px;
  background: #ffffff;
}
.picker-search {
  display: flex;
  gap: 8px;
}
.picker-stats {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12px;
  color: #6b7280;
  padding: 6px 8px;
  border-radius: 8px;
  background: #f8fafc;
}
.picker-stats strong {
  color: #1f2329;
}
.picker-stats .danger strong {
  color: #d93025;
}
.picker-filters {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.filter-chip {
  appearance: none;
  border: 1px solid #e5e7eb;
  background: #ffffff;
  color: #4b5563;
  font-size: 12px;
  padding: 4px 9px;
  border-radius: 999px;
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease, color 0.15s ease;
}
.filter-chip:hover {
  border-color: #c6dcfb;
}
.filter-chip.active {
  border-color: #007aff;
  background: #eaf3ff;
  color: #0b6ef6;
  font-weight: 500;
}
.filter-chip.warn:not(.active) {
  border-color: #fbc4c4;
  color: #d93025;
}
.picker-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 540px;
  overflow-y: auto;
}
.picker-item {
  text-align: left;
  border: 1px solid #edf0f4;
  background: #ffffff;
  border-radius: 10px;
  padding: 10px 12px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.picker-item:hover {
  border-color: #c6dcfb;
  background: #f8fbff;
}
.picker-item.active {
  border-color: #007aff;
  background: #f0f7ff;
}
.picker-item-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.picker-title {
  font-size: 14px;
  font-weight: 500;
  color: #1f2329;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.picker-rule-tag {
  flex-shrink: 0;
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 999px;
  background: #f3f4f6;
  color: #6b7280;
}
.picker-rule-tag.custom {
  background: #eaf3ff;
  color: #0b6ef6;
}
.picker-item-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: #6b7280;
}
.picker-display-price {
  color: #1f2329;
}
.picker-display-price.inverted {
  color: #d93025;
}
.rule-workspace {
  border: 1px solid #e5e7eb;
  border-radius: 14px;
  padding: 20px 22px;
  background: #ffffff;
}
.empty-tip {
  color: #8c939d;
  font-size: 14px;
  text-align: center;
  padding: 24px 0;
}
@media (max-width: 820px) {
  .pricing-workspace {
    grid-template-columns: 1fr;
  }
}
</style>
