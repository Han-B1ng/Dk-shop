<script setup lang="ts">
import { computed, reactive, watch } from "vue";
import type {
  PriceRuleMode,
  PricingSettings,
  ProductPricing,
  ProductPricingInput,
} from "@shop/api-client";

const props = defineProps<{
  product: ProductPricing;
  settings: PricingSettings;
  busy?: boolean;
}>();

const emit = defineEmits<{
  save: [body: ProductPricingInput];
  reset: [];
}>();

const productRuleOptions: { value: PriceRuleMode; label: string }[] = [
  { value: "INHERIT", label: "继承全局默认加价" },
  { value: "FIXED_PRICE", label: "固定展示价" },
  { value: "FIXED_MARKUP", label: "固定加价（元）" },
  { value: "PERCENT_MARKUP", label: "比例加价（%）" },
];

const skuRuleOptions: { value: PriceRuleMode; label: string }[] = [
  { value: "INHERIT", label: "继承商品级 / 默认规则" },
  { value: "FIXED_PRICE", label: "固定展示价" },
  { value: "FIXED_MARKUP", label: "固定加价（元）" },
  { value: "PERCENT_MARKUP", label: "比例加价（%）" },
];

interface SkuDraft {
  id: number;
  name: string;
  basePrice: number;
  ruleMode: PriceRuleMode;
  ruleValue: number;
}

const form = reactive<{
  ruleMode: PriceRuleMode;
  ruleValue: number;
  skus: SkuDraft[];
}>({
  ruleMode: "INHERIT",
  ruleValue: 0,
  skus: [],
});

function syncFromProps(p: ProductPricing) {
  form.ruleMode = p.ruleMode;
  form.ruleValue = p.ruleValue ?? (p.ruleMode === "FIXED_PRICE" ? p.estimatedDisplayPrice : 0);
  form.skus = p.skus.map((s) => ({
    id: s.id,
    name: s.name,
    basePrice: s.basePrice,
    ruleMode: s.ruleMode,
    ruleValue: s.ruleValue ?? (s.ruleMode === "FIXED_PRICE" ? s.displayPrice : 0),
  }));
}

watch(() => props.product, syncFromProps, { immediate: true });

function calcGlobal(basePrice: number): number {
  const safeBase = Math.max(0, Number(basePrice) || 0);
  const defaultVal = Math.max(0, Number(props.settings.defaultValue) || 0);
  const minMarkup = Math.max(0, Number(props.settings.minMarkup) || 0);
  let markup =
    props.settings.defaultMode === "PERCENT_MARKUP"
      ? (safeBase * defaultVal) / 100
      : defaultVal;
  if (minMarkup > 0 && markup < minMarkup) markup = minMarkup;
  return Math.round((safeBase + markup) * 100) / 100;
}

function applyRule(basePrice: number, mode: PriceRuleMode, value: number): number {
  const safeBase = Math.max(0, Number(basePrice) || 0);
  const safeVal = Math.max(0, Number(value) || 0);
  if (mode === "FIXED_PRICE") return Math.round(safeVal * 100) / 100;
  if (mode === "FIXED_MARKUP") return Math.round((safeBase + safeVal) * 100) / 100;
  if (mode === "PERCENT_MARKUP") {
    return Math.round((safeBase + (safeBase * safeVal) / 100) * 100) / 100;
  }
  return safeBase;
}

function estimatePrice(
  basePrice: number,
  skuMode: PriceRuleMode,
  skuValue: number,
): number {
  if (skuMode !== "INHERIT") return applyRule(basePrice, skuMode, skuValue);
  if (form.ruleMode !== "INHERIT") return applyRule(basePrice, form.ruleMode, form.ruleValue);
  return calcGlobal(basePrice);
}

const productEstimate = computed(() =>
  estimatePrice(props.product.referencePrice, "INHERIT", 0),
);

const productCostInverted = computed(
  () => productEstimate.value < props.product.referencePrice,
);

function onProductModeChange(mode: PriceRuleMode) {
  if (mode === "FIXED_PRICE" && (!form.ruleValue || form.ruleValue <= 0)) {
    form.ruleValue = productEstimate.value;
  } else if (mode === "FIXED_MARKUP" && form.ruleValue === 0) {
    form.ruleValue = Number(props.settings.defaultValue) || 10;
  }
}

function onSkuModeChange(sku: SkuDraft, mode: PriceRuleMode) {
  if (mode === "FIXED_PRICE" && (!sku.ruleValue || sku.ruleValue <= 0)) {
    sku.ruleValue = estimatePrice(sku.basePrice, "INHERIT", 0);
  } else if (mode === "FIXED_MARKUP" && sku.ruleValue === 0) {
    sku.ruleValue = Number(props.settings.defaultValue) || 10;
  }
}

function submit() {
  emit("save", {
    ruleMode: form.ruleMode,
    ruleValue: form.ruleMode === "INHERIT" ? undefined : Number(form.ruleValue) || 0,
    skus: form.skus.map((s) => ({
      id: s.id,
      ruleMode: s.ruleMode,
      ruleValue: s.ruleMode === "INHERIT" ? undefined : Number(s.ruleValue) || 0,
    })),
  });
}

function formatMoney(v: number) {
  return (Number(v) || 0).toFixed(2);
}

function unitSuffix(mode: PriceRuleMode) {
  return mode === "PERCENT_MARKUP" ? "%" : "元";
}

function marginSummary(basePrice: number, displayPrice: number) {
  const diff = Math.round((displayPrice - basePrice) * 100) / 100;
  const pct = basePrice > 0 ? Math.round((diff / basePrice) * 1000) / 10 : 0;
  const sign = diff >= 0 ? "+" : "";
  return `${sign}¥${diff.toFixed(2)} (${sign}${pct.toFixed(1)}%)`;
}

const quickPresets: { label: string; mode: PriceRuleMode; value: number }[] = [
  { label: "+¥10", mode: "FIXED_MARKUP", value: 10 },
  { label: "+¥20", mode: "FIXED_MARKUP", value: 20 },
  { label: "+15%", mode: "PERCENT_MARKUP", value: 15 },
  { label: "+25%", mode: "PERCENT_MARKUP", value: 25 },
];

function applyQuickPreset(mode: PriceRuleMode, value: number) {
  form.ruleMode = mode;
  form.ruleValue = value;
}
</script>

<template>
  <div class="pricing-rule-editor">
    <div class="pricing-product-meta">
      <div class="meta-title-row">
        <strong class="meta-title">{{ product.title }}</strong>
        <el-tag v-if="product.featured" size="small" type="warning">精选</el-tag>
        <el-tag v-if="productCostInverted" size="small" type="danger">成本倒挂预警</el-tag>
      </div>
      <div class="meta-sub">
        <span>Slug: {{ product.slug }}</span>
        <span>上游参考价 ¥{{ formatMoney(product.referencePrice) }}</span>
      </div>
    </div>

    <div class="rule-section">
      <div class="rule-heading">商品级规则</div>
      <div class="estimate-row">
        <span class="estimate-pill" :class="{ inverted: productCostInverted }">
          预计展示价 ¥{{ formatMoney(productEstimate) }}
        </span>
        <span class="margin-text" :class="{ inverted: productCostInverted }">
          毛利 {{ marginSummary(product.referencePrice, productEstimate) }}
        </span>
      </div>
      <div class="preset-row">
        <span class="preset-label">快捷加价：</span>
        <button
          v-for="preset in quickPresets"
          :key="preset.label"
          type="button"
          class="preset-chip"
          :disabled="busy"
          @click="applyQuickPreset(preset.mode, preset.value)"
        >
          {{ preset.label }}
        </button>
      </div>
      <div class="rule-control-row">
        <el-select
          v-model="form.ruleMode"
          class="rule-select"
          :disabled="busy"
          @change="onProductModeChange"
        >
          <el-option
            v-for="opt in productRuleOptions"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </el-select>
        <div v-if="form.ruleMode !== 'INHERIT'" class="rule-value-wrap">
          <el-input-number
            v-model="form.ruleValue"
            :min="0"
            :precision="2"
            :step="form.ruleMode === 'PERCENT_MARKUP' ? 1 : 5"
            :disabled="busy"
            controls-position="right"
          />
          <span class="unit-label">{{ unitSuffix(form.ruleMode) }}</span>
        </div>
      </div>
    </div>

    <div
      v-for="sku in form.skus"
      :key="sku.id"
      class="sku-rule-card"
    >
      <div class="sku-header">
        <div class="rule-heading">SKU 规则 · {{ sku.name }}</div>
        <span class="sku-base-cost">基价 ¥{{ formatMoney(sku.basePrice) }}</span>
      </div>
      <div class="estimate-row">
        <span
          class="estimate-pill"
          :class="{ inverted: estimatePrice(sku.basePrice, sku.ruleMode, sku.ruleValue) < sku.basePrice }"
        >
          预计展示价 ¥{{ formatMoney(estimatePrice(sku.basePrice, sku.ruleMode, sku.ruleValue)) }}
        </span>
        <span
          class="margin-text"
          :class="{ inverted: estimatePrice(sku.basePrice, sku.ruleMode, sku.ruleValue) < sku.basePrice }"
        >
          毛利 {{ marginSummary(sku.basePrice, estimatePrice(sku.basePrice, sku.ruleMode, sku.ruleValue)) }}
        </span>
        <el-tag
          v-if="estimatePrice(sku.basePrice, sku.ruleMode, sku.ruleValue) < sku.basePrice"
          size="small"
          type="danger"
        >
          低于成本
        </el-tag>
      </div>
      <div class="rule-control-row">
        <el-select
          v-model="sku.ruleMode"
          class="rule-select"
          :disabled="busy"
          @change="(mode: PriceRuleMode) => onSkuModeChange(sku, mode)"
        >
          <el-option
            v-for="opt in skuRuleOptions"
            :key="opt.value"
            :label="opt.label"
            :value="opt.value"
          />
        </el-select>
        <div v-if="sku.ruleMode !== 'INHERIT'" class="rule-value-wrap">
          <el-input-number
            v-model="sku.ruleValue"
            :min="0"
            :precision="2"
            :step="sku.ruleMode === 'PERCENT_MARKUP' ? 1 : 5"
            :disabled="busy"
            controls-position="right"
          />
          <span class="unit-label">{{ unitSuffix(sku.ruleMode) }}</span>
        </div>
      </div>
    </div>

    <div class="rule-actions">
      <button type="button" class="btn-save" :disabled="busy" @click="submit">
        保存规则
      </button>
      <button type="button" class="btn-reset" :disabled="busy" @click="emit('reset')">
        重置商品级规则
      </button>
    </div>
  </div>
</template>

<style scoped>
.pricing-rule-editor {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.pricing-product-meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-bottom: 12px;
  border-bottom: 1px solid #eef0f4;
}
.meta-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.meta-title {
  font-size: 16px;
  color: #1f2329;
}
.meta-sub {
  display: flex;
  gap: 16px;
  font-size: 13px;
  color: #6b7280;
  flex-wrap: wrap;
}
.rule-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.rule-heading {
  font-size: 15px;
  font-weight: 600;
  color: #1f2329;
}
.estimate-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.estimate-pill {
  display: inline-flex;
  align-items: center;
  padding: 3px 12px;
  border-radius: 999px;
  background: #eaf3ff;
  border: 1px solid #a8ccf8;
  color: #0b6ef6;
  font-size: 13px;
  font-weight: 500;
  line-height: 1.4;
}
.estimate-pill.inverted {
  background: #fef0f0;
  border-color: #fbc4c4;
  color: #d93025;
}
.margin-text {
  font-size: 12px;
  color: #16a34a;
  font-weight: 500;
}
.margin-text.inverted {
  color: #d93025;
}
.preset-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}
.preset-label {
  font-size: 12px;
  color: #6b7280;
}
.preset-chip {
  appearance: none;
  border: 1px solid #e5e7eb;
  background: #f8fafc;
  color: #374151;
  font-size: 12px;
  padding: 3px 10px;
  border-radius: 999px;
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.preset-chip:hover:not(:disabled) {
  border-color: #007aff;
  background: #eaf3ff;
  color: #0b6ef6;
}
.preset-chip:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
.rule-control-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.rule-select {
  width: 240px;
}
.rule-select :deep(.el-select__wrapper) {
  border-radius: 10px;
  min-height: 40px;
  font-size: 14px;
}
.rule-value-wrap {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.rule-value-wrap :deep(.el-input-number) {
  width: 140px;
}
.unit-label {
  font-size: 13px;
  color: #606266;
}
.sku-rule-card {
  background: #ffffff;
  border: 1px solid #e4e7ed;
  border-radius: 12px;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.sku-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.sku-base-cost {
  font-size: 12px;
  color: #8c939d;
}
.rule-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-top: 4px;
}
.btn-save {
  appearance: none;
  border: none;
  background: #007aff;
  color: #ffffff;
  font-size: 14px;
  font-weight: 500;
  padding: 9px 22px;
  border-radius: 10px;
  cursor: pointer;
  transition: background 0.15s ease, opacity 0.15s ease;
}
.btn-save:hover:not(:disabled) {
  background: #0066d6;
}
.btn-save:disabled,
.btn-reset:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
.btn-reset {
  appearance: none;
  background: #ffffff;
  color: #1f2329;
  border: 1px solid #dcdfe6;
  font-size: 14px;
  font-weight: 500;
  padding: 9px 20px;
  border-radius: 10px;
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.btn-reset:hover:not(:disabled) {
  border-color: #c0c4cc;
  background: #f9fafb;
}
</style>
