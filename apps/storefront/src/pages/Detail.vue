<script setup lang="ts">
import { ref, watch, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import { api, read, message, ApiError, type Product } from "@shop/api-client";
import {
  useShop,
  useFavorite,
  price,
  deliveries,
  fulfillmentLabel,
  syncTime,
  visibleProduct,
  productTitle,
  productSummary,
  productDisplayAttributes,
} from "../shop";
import { getServiceGuide } from "../services-content";
import { canPurchase, testNotice, yuan } from "../order-flow";
import { trackEvent } from "../analytics";
import Icon from "../components/Icon.vue";
import StatusBadge from "../components/StatusBadge.vue";
import ProductStage from "../components/ProductStage.vue";
import ServiceRequestBox from "../components/ServiceRequestBox.vue";
const route = useRoute(),
  router = useRouter(),
  shop = useShop();
const p = ref<Product>(),
  error = ref(""),
  index = ref(0),
  photo = ref(""),
  switching = ref(false),
  failed = ref(new Set<string>());
let requestSeq = 0;
const sku = computed(() => p.value?.skus[index.value]);
const note = ref("");
const draftFields = ref<Record<string, string>>({});
const purchasable = computed(
  () =>
    !!(
      shop.simulatedOrders &&
      p.value &&
      sku.value &&
      canPurchase(p.value, sku.value)
    ),
);
const siblingFilter = ref("");
const filteredSiblings = computed(() => {
  const list = p.value?.siblings || [];
  const keyword = siblingFilter.value.trim().toLowerCase();
  if (!keyword) return list;
  return list.filter((s) =>
    `${s.variantLabel || ""} ${s.title}`.toLowerCase().includes(keyword),
  );
});
async function loadDetail(slug: string) {
  const req = ++requestSeq;
  const prev = p.value;
  error.value = "";
  if (prev) {
    switching.value = true;
  }
  try {
    const data = (await read(
      api.GET("/api/v1/products/{slug}", { params: { path: { slug } } }),
    )) as Product;
    if (req !== requestSeq) return;
    if (!visibleProduct(data, shop.simulatedOrders)) {
      await shop.init();
      if (req !== requestSeq) return;
      if (!visibleProduct(data, shop.simulatedOrders)) {
        error.value = "商品不存在或已下架";
        return;
      }
    }
    const sameGroup = Boolean(
      prev?.groupKey && data.groupKey && prev.groupKey === data.groupKey,
    );
    if (!sameGroup) {
      siblingFilter.value = "";
      if (prev) {
        window.scrollTo({ top: 0 });
      }
    }
    photo.value = "";
    invalid.value = "";
    failed.value = new Set<string>();
    p.value = data;
    const displayTitle = productTitle(data, shop.simulatedOrders);
    document.title = `${displayTitle} · Han_B1ng Shop`;
    trackEvent({
      eventType: "PRODUCT_VIEW",
      route: "detail",
      productSlug: data.slug,
      productTitle: displayTitle,
    });
    const draft =
      shop.simulatedOrders && shop.checkout?.slug === data.slug
        ? shop.checkout
        : undefined;
    const previous = data.skus.findIndex((s) => s.name === draft?.skuName);
    const firstInStock = data.skus.findIndex((s) => s.stock > 0);
    index.value =
      previous >= 0 ? previous : firstInStock >= 0 ? firstInStock : 0;
    draftFields.value = Object.fromEntries(
      (data.formFields || []).map(({ key }) => [key, draft?.fields[key] ?? ""]),
    );
  } catch (e) {
    if (req !== requestSeq) return;
    error.value =
      e instanceof ApiError && e.status === 404
        ? "商品不存在或已下架"
        : message(e);
  } finally {
    if (req === requestSeq) {
      switching.value = false;
    }
  }
}
watch(
  () => String(route.params.slug),
  (slug) => {
    void loadDetail(slug);
  },
  { immediate: true },
);
const toggle = useFavorite();
const images = computed(() => [
  ...new Set(
    [p.value?.coverImage, ...(p.value?.images || [])].filter(
      (src): src is string => !!src && !failed.value.has(src),
    ),
  ),
]);
const amount = computed(() =>
  purchasable.value && sku.value
    ? yuan(sku.value.price)
    : p.value &&
      price(p.value, sku.value ? index.value : undefined, shop.simulatedOrders),
);
const source = computed(() =>
  p.value?.sourceType === "SELF" ? "自营服务" : "第三方数字商品",
);
const serviceGuide = computed(() =>
  p.value?.sourceType === "SELF" ? getServiceGuide(p.value.slug) : undefined,
);
const displayAttributes = computed(() => {
  if (!p.value) return [];
  const base = productDisplayAttributes(p.value, shop.simulatedOrders);
  if (base.length) return base;
  if (serviceGuide.value) {
    return [
      { label: "参考周期", value: serviceGuide.value.timeline },
      { label: "报价方式", value: serviceGuide.value.pricingHint },
    ];
  }
  return [];
});
const currentImage = computed(() =>
  images.value.includes(photo.value) ? photo.value : images.value[0],
);
const fields = ref<HTMLFieldSetElement>();
const invalid = ref("");
function validatedFields(product: Product) {
  const values: [string, string][] = [];
  const controls = fields.value?.querySelectorAll<
    HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement
  >("input,select,textarea");
  for (const [i, field] of (product.formFields || []).entries()) {
    const control = controls?.[i];
    if (!control) return;
    const value =
      field.type === "select" ? control.value : control.value.trim();
    const invalidEmail =
      value &&
      field.type === "email" &&
      (control.validity.typeMismatch ||
        (purchasable.value && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)));
    if ((field.required && !value.trim()) || invalidEmail) {
      invalid.value = field.key;
      shop.notify((value ? "请检查" : "请先填写") + field.label);
      control.focus({ preventScroll: true });
      control.scrollIntoView({ behavior: "smooth", block: "center" });
      return;
    }
    values.push([field.key, value]);
  }
  return Object.fromEntries(values);
}
function checkout() {
  if (!p.value || !sku.value || !purchasable.value) return;
  const values = validatedFields(p.value);
  if (!values) return;
  const previous =
    shop.checkout?.slug === p.value.slug ? shop.checkout : undefined;
  const sameSelection =
    previous?.skuName === sku.value.name &&
    previous.expectedPrice === sku.value.price &&
    JSON.stringify(previous.fields) === JSON.stringify(values);
  shop.checkout = {
    slug: p.value.slug,
    title: p.value.title,
    skuName: sku.value.name,
    expectedPrice: sku.value.price,
    deliveryType: p.value.deliveryType,
    fields: values,
    fieldLabels: Object.fromEntries(
      (p.value.formFields || []).map(({ key, label }) => [key, label]),
    ),
    contact: previous?.contact ?? "",
    attempt: sameSelection ? previous?.attempt : undefined,
  };
  return router.push({ name: "checkout" });
}
function inquire(action: "telegram" | "copy") {
  if (!p.value) return;
  const lines = [
    "你好，我想咨询以下商品",
    "商品：" + productTitle(p.value, shop.simulatedOrders),
  ];
  if (p.value.groupTitle && p.value.siblings && p.value.siblings.length > 1) {
    lines.push("系列：" + p.value.groupTitle);
  }
  if (p.value.variantLabel) {
    lines.push("款式：" + p.value.variantLabel);
  }
  if (sku.value) lines.push("规格：" + sku.value.name);
  if (amount.value) lines.push("展示参考价：" + amount.value);
  if (shop.simulatedOrders) {
    const values = validatedFields(p.value);
    if (!values) return;
    for (const field of p.value.formFields || []) {
      if (values[field.key]) lines.push(field.label + "：" + values[field.key]);
    }
  } else {
    let hasFilledField = false;
    for (const field of p.value.formFields || []) {
      const value = (draftFields.value[field.key] || "").trim();
      if (value) {
        lines.push(field.label + "：" + value);
        hasFilledField = true;
      }
    }
    if (note.value.trim()) {
      lines.push("需求备注：" + note.value.trim());
    } else if (!hasFilledField && serviceGuide.value) {
      lines.push(...serviceGuide.value.inquiryPrompt);
    }
  }
  const draft = lines.join("\n");
  trackEvent({
    eventType: "INQUIRY_CLICK",
    route: "detail",
    productSlug: p.value.slug,
    productTitle: productTitle(p.value, shop.simulatedOrders),
  });
  if (action === "copy") return shop.copy(draft, "需求单");
  const url = new URL(shop.site?.telegram || "https://t.me/HAN_B1NG");
  url.searchParams.set("text", draft);
  window.location.assign(url.href);
}
const warning = computed(() => {
  if (!shop.simulatedOrders || purchasable.value) return "";
  if (sku.value && sku.value.stock <= 0)
    return "当前规格缺货，可咨询补货时间。";
  if (p.value?.unavailableReason) return p.value.unavailableReason;
  if (!p.value?.purchasable && p.value?.pricingType !== "CUSTOM")
    return "暂未开放购买，可私信了解详情。";
  return "";
});
function copyLink() {
  shop.copy(window.location.href, "商品链接");
}
</script>
<template>
  <nav class="breadcrumb" aria-label="面包屑导航">
    <RouterLink
      class="inline-flex shrink-0 items-center gap-2 hover:text-ink"
      to="/products"
      ><Icon name="arrow-left" />全部商品</RouterLink
    >
    <template v-if="p">
      /
      <span class="truncate text-ink">{{
        productTitle(p, shop.simulatedOrders)
      }}</span></template
    >
  </nav>
  <div v-if="error" class="panel empty" role="alert">
    <Icon name="info" />{{ error
    }}<RouterLink class="btn-secondary" to="/products">返回全部商品</RouterLink>
  </div>
  <div
    v-else-if="p"
    class="grid items-start gap-6 transition-opacity duration-150 md:grid-cols-12"
    :class="{ 'opacity-70': switching }"
    :aria-busy="switching"
  >
    <div class="min-w-0 space-y-4 md:col-span-7">
      <ProductStage
        :product="p"
        :src="currentImage"
        priority
        @failed="failed.add($event)"
      />
      <div v-if="images.length > 1" class="flex gap-3 overflow-x-auto p-1">
        <button
          v-for="(src, i) in images"
          :key="src"
          class="shrink-0 rounded-lg border border-line p-1 aria-pressed:border-ink"
          :aria-pressed="currentImage === src"
          :aria-label="'预览图片 ' + (i + 1)"
          @click="photo = src"
        >
          <img
            referrerpolicy="no-referrer"
            @error="failed.add(src)"
            class="h-14 w-20 rounded object-cover"
            :src="src"
            alt=""
          />
        </button>
      </div>
      <dl
        v-if="displayAttributes.length"
        class="panel grid grid-cols-2 gap-5"
      >
        <div
          v-for="attr in displayAttributes"
          :key="attr.label"
          class="space-y-1"
        >
          <dt class="text-xs text-muted">{{ attr.label }}</dt>
          <dd class="font-semibold">{{ attr.value }}</dd>
        </div>
      </dl>
    </div>
    <aside class="panel space-y-5 md:sticky md:col-span-5 md:row-span-2">
      <div class="flex items-center gap-3">
        <span class="micro">{{ source }}</span><StatusBadge
          :product="p"
          :simulated="purchasable"
        />
        <span v-if="switching" class="micro animate-pulse">切换中…</span>
        <button
          class="btn-ghost round ml-auto"
          aria-label="复制商品链接"
          title="复制商品链接"
          @click="copyLink"
        >
          <Icon name="copy" />
        </button>
      </div>
      <h1 class="text-3xl">{{ productTitle(p, shop.simulatedOrders) }}</h1>
      <p class="leading-6 text-muted">
        {{ productSummary(p, shop.simulatedOrders) }}
      </p>
      <p class="price border-t border-line pt-5 text-3xl" aria-live="polite">
        {{ amount }}
      </p>
      <time
        v-if="p.priceSyncedAt"
        class="micro block -mt-3"
        :datetime="p.priceSyncedAt"
        >{{ purchasable ? "测试订单价格" : "公开参考价" }} · 同步于
        {{ syncTime(p.priceSyncedAt) }}</time
      >
      <fieldset
        v-if="p.siblings && p.siblings.length > 1"
        class="sibling-switcher min-w-0 border-t border-line pt-4"
      >
        <legend class="mb-2.5 flex w-full items-center justify-between text-xs text-muted">
          <span>系列款式（共 {{ p.siblings.length }} 款）</span>
          <span v-if="p.groupTitle" class="truncate pl-2 opacity-75">{{ p.groupTitle }}</span>
        </legend>
        <input
          v-if="p.siblings.length > 6"
          v-model="siblingFilter"
          class="field mb-2.5 w-full text-xs"
          placeholder="快捷筛选款式（如 2FA、老号、恢复邮箱）"
          aria-label="筛选同系列款式"
        />
        <div
          class="sibling-grid grid gap-2"
          :class="{ 'sibling-scroll': p.siblings.length > 6 }"
        >
          <RouterLink
            v-for="sib in filteredSiblings"
            :key="sib.id"
            :to="'/products/' + sib.slug"
            class="sibling-item rounded-lg border px-3 py-2 text-left transition"
            :class="
              sib.slug === p.slug
                ? 'border-ink bg-line font-medium'
                : 'border-line-strong hover:border-muted'
            "
            :aria-current="sib.slug === p.slug ? 'true' : undefined"
          >
            <div class="flex items-start justify-between gap-2 text-xs">
              <span class="min-w-0 flex-1 leading-4">{{
                sib.variantLabel || sib.title
              }}</span>
              <span v-if="sib.minPrice != null" class="price shrink-0">
                ¥{{ Number(sib.minPrice).toFixed(2) }}
              </span>
            </div>
            <div class="mt-1 flex items-center gap-1.5 text-[10px] text-muted">
              <span class="sibling-tag">{{
                fulfillmentLabel(sib.fulfillmentTag)
              }}</span>
              <span v-if="sib.slug === p.slug" class="ml-auto text-ink">当前</span>
            </div>
          </RouterLink>
        </div>
      </fieldset>
      <fieldset v-if="p.skus.length" class="min-w-0">
        <legend class="mb-3 text-xs text-muted">选择规格</legend>
        <div class="variants grid gap-2">
          <button
            v-for="(s, i) in p.skus"
            :key="i"
            class="rounded-lg border border-line-strong p-3 text-left transition hover:border-muted aria-pressed:border-ink aria-pressed:bg-line"
            :aria-pressed="i === index"
            @click="index = i"
          >
            <span
              class="mb-2 flex items-center justify-between gap-1 font-medium"
              >{{ s.name }}<Icon v-if="index === i" name="check"
            /></span>
            <span class="flex flex-wrap justify-between gap-1 text-xs"
              ><span class="price">{{
                shop.simulatedOrders && p.pricingType !== "CUSTOM"
                  ? "¥" + s.price.toFixed(2)
                  : price(p, i, shop.simulatedOrders)
              }}</span
              ><span
                v-if="shop.simulatedOrders"
                :class="s.stock > 0 ? 'text-muted' : 'text-danger'"
                >{{ s.stock > 0 ? "现货" : "缺货" }}</span
              ></span
            >
          </button>
        </div>
      </fieldset>
      <p
        v-if="warning"
        role="status"
        class="flex gap-2 rounded-lg border border-line bg-line p-3 text-xs leading-5"
      >
        <Icon name="info" />{{ warning }}
      </p>
      <fieldset
        v-if="p.formFields?.length"
        ref="fields"
        class="min-w-0 space-y-4 border-t border-line pt-4"
      >
        <legend class="pr-3 font-semibold">
          {{
            shop.simulatedOrders
              ? "填写测试交付信息"
              : "咨询预设信息（选填，自动带入聊天草稿）"
          }}
        </legend>
        <label
          v-for="field in p.formFields"
          :key="field.key"
          class="grid min-w-0 gap-2"
          @input="invalid = ''"
        >
          <span
            >{{ field.label }}
            <span
              v-if="shop.simulatedOrders && field.required"
              class="text-danger"
              >*</span
            ></span
          >
          <select
            v-if="field.type === 'select'"
            v-model="draftFields[field.key]"
            class="field w-full"
            :required="shop.simulatedOrders && field.required"
            :aria-invalid="invalid === field.key"
          >
            <option value="">{{ field.placeholder || "请选择" }}</option>
            <option
              v-for="option in field.options"
              :key="option"
              :value="option"
            >
              {{ option }}
            </option>
          </select>
          <textarea
            v-else-if="field.type === 'textarea'"
            v-model="draftFields[field.key]"
            class="field w-full py-3"
            rows="3"
            :maxlength="purchasable ? 2000 : 1000"
            :required="shop.simulatedOrders && field.required"
            :aria-invalid="invalid === field.key"
            :placeholder="field.placeholder || undefined"
          ></textarea>
          <input
            v-else
            v-model="draftFields[field.key]"
            class="field w-full"
            :type="field.type === 'email' ? 'email' : 'text'"
            :maxlength="purchasable ? 2000 : 500"
            :required="shop.simulatedOrders && field.required"
            :aria-invalid="invalid === field.key"
            :placeholder="field.placeholder || undefined"
          />
        </label>
        <p
          v-if="shop.simulatedOrders"
          class="text-xs leading-5 text-muted"
        >
          {{
            purchasable
              ? "请填写测试交付信息。"
              : "点击 Telegram 咨询会将以上信息带入聊天草稿。"
          }}请勿填写密码或验证码。
        </p>
        <p
          v-else
          role="note"
          class="flex items-start gap-2 rounded-lg border border-line bg-line px-3 py-2 text-xs leading-5"
        >
          <Icon name="info" class="mt-0.5 shrink-0" />
          <span>
            已填项会自动拼入私信草稿与需求单，<strong>请勿填写密码或一次性验证码</strong>。
          </span>
        </p>
      </fieldset>
      <label v-if="!shop.simulatedOrders" class="grid gap-2">
        需求说明（选填）
        <textarea
          v-model="note"
          class="field w-full py-3"
          rows="3"
          maxlength="500"
          placeholder="说明用途或想确认的问题"
        ></textarea>
        <span class="text-xs leading-5 text-muted">
          需求会带入 Telegram
          聊天草稿，由你确认后发送。请勿填写账号凭据、密码或验证码。
        </span>
      </label>
      <p v-if="purchasable" class="text-xs leading-5 text-muted">
        {{ testNotice }}
      </p>
      <div class="hidden gap-2 md:grid">
        <button v-if="purchasable" class="btn-primary" @click="checkout">
          模拟购买<Icon name="arrow-right" />
        </button>
        <button v-else class="btn-primary" @click="inquire('telegram')">
          <Icon name="telegram" />Telegram 咨询<Icon name="arrow-up-right" />
        </button>
        <button
          v-if="!purchasable"
          class="btn-secondary"
          @click="inquire('copy')"
        >
          <Icon name="copy" />复制需求单
        </button>
        <button
          class="btn-secondary"
          :aria-pressed="p.favorite"
          :disabled="shop.saving.has(p.slug)"
          @click="toggle(p)"
        >
          <Icon :name="p.favorite ? 'heart-filled' : 'heart'" />{{
            p.favorite ? "取消收藏" : "收藏商品"
          }}
        </button>
      </div>
      <RouterLink
        class="flex items-center justify-center gap-2 text-xs text-muted hover:text-ink"
        to="/services"
        >查看合作说明 <Icon name="arrow-right"
      /></RouterLink>
    </aside>
    <div class="space-y-8 leading-7 md:col-span-7">
      <section>
        <h2><span class="micro">01 /</span> 详细介绍</h2>
        <p class="mt-3 whitespace-pre-wrap text-muted">
          {{
            serviceGuide
              ? serviceGuide.tagline
              : !shop.simulatedOrders && p.sourceType === "SUPPLIER"
                ? "本商品为第三方数字订阅，页面价格同步实时公开参考价。咨询时请告知所选规格与使用场景，以便核对当前库存、适用条件与最终报价。"
                : p.description || p.summary
          }}
        </p>
        <div v-if="serviceGuide" class="mt-5 grid gap-5 sm:grid-cols-2">
          <div class="rounded-lg border border-line bg-panel p-4">
            <h3 class="mb-2 text-sm font-semibold">适用场景</h3>
            <ul class="list-disc space-y-1.5 pl-4 text-sm text-muted">
              <li v-for="item in serviceGuide.scenarios" :key="item">
                {{ item }}
              </li>
            </ul>
          </div>
          <div class="rounded-lg border border-line bg-panel p-4">
            <h3 class="mb-2 text-sm font-semibold">标准交付清单</h3>
            <ul class="list-disc space-y-1.5 pl-4 text-sm text-muted">
              <li v-for="item in serviceGuide.deliverables" :key="item">
                {{ item }}
              </li>
            </ul>
          </div>
        </div>
      </section>
      <section class="border-t border-line pt-6">
        <h2>
          <span class="micro">02 /</span>
          {{
            shop.simulatedOrders
              ? "交付流程"
              : serviceGuide
                ? "合作流程与准备建议"
                : "咨询流程"
          }}
        </h2>
        <p
          v-if="shop.simulatedOrders"
          class="my-4 rounded-lg border border-line bg-panel p-4"
        >
          {{ deliveries[p.deliveryType] }} ·
          {{
            purchasable
              ? "模拟交付结果可在订单详情查看"
              : p.deliveryNote || "请先联系确认交付安排"
          }}
        </p>
        <ol
          v-if="purchasable"
          class="list-inside list-decimal space-y-2 text-muted"
        >
          <li>选择一件商品规格，填写测试交付资料。</li>
          <li>确认订单后选择模拟支付场景。</li>
          <li>在订单详情查看模拟交付进度和结果。</li>
        </ol>
        <template v-else-if="serviceGuide">
          <ol class="mt-3 list-inside list-decimal space-y-2 text-muted">
            <li>通过 Telegram 或复制需求单发送场景目标、参考样例与期望排期。</li>
            <li>双方确认功能范围、交付物清单与固定报价后正式启动。</li>
            <li>按里程碑演示进度，验收完成后移交源码与部署说明。</li>
          </ol>
          <div class="mt-4 rounded-lg border border-line bg-panel p-4">
            <h3 class="mb-2 text-sm font-semibold">咨询前建议准备</h3>
            <ul class="list-disc space-y-1.5 pl-4 text-sm text-muted">
              <li v-for="item in serviceGuide.prepareItems" :key="item">
                {{ item }}
              </li>
            </ul>
          </div>
        </template>
        <ol v-else class="mt-3 list-inside list-decimal space-y-2 text-muted">
          <li>选择感兴趣规格，点击「Telegram 咨询」或「复制需求单」。</li>
          <li>私信核对当前库存、适用条件与最新报价后再决定是否安排。</li>
        </ol>
      </section>
      <section
        v-if="p.pricingType === 'CUSTOM'"
        class="border-t border-line pt-6"
      >
        <h2 class="mb-4"><span class="micro">03 /</span> 发起定制需求</h2>
        <ServiceRequestBox
          :product-slug="p.slug"
          :default-title="productTitle(p, shop.simulatedOrders)"
        />
      </section>
      <section class="border-t border-line pt-6">
        <h2>
          <span class="micro">{{ p.pricingType === "CUSTOM" ? "04 /" : "03 /" }}</span>
          合作与售后须知
        </h2>
        <p class="mt-3 text-muted">
          {{
            serviceGuide
              ? "自营项目验收后默认提供 14 天原定功能范围的缺陷免费修复支持。"
              : "咨询过程切勿发送主密码或验证码；如需了解支持范围或反馈问题，"
          }}
          请查看
          <RouterLink
            class="underline"
            :to="{ name: 'policy', params: { document: 'terms' } }"
            >用户协议</RouterLink
          >
          与
          <RouterLink
            class="underline"
            :to="{ name: 'policy', params: { document: 'after-sales' } }"
            >售后说明</RouterLink
          >。
        </p>
      </section>
    </div>
    <div
      class="dock fixed inset-x-0 bottom-0 z-20 flex items-center gap-2 border-t border-line px-4 pt-3 pb-[calc(12px+env(safe-area-inset-bottom))] backdrop-blur-xl md:hidden"
    >
      <div class="mr-auto min-w-0">
        <p class="truncate text-xs text-muted">
          {{ sku?.name || productTitle(p, shop.simulatedOrders) }}
        </p>
        <p class="price">{{ amount }}</p>
      </div>
      <button
        v-if="!purchasable"
        class="btn-secondary round"
        aria-label="复制需求单"
        @click="inquire('copy')"
      >
        <Icon name="copy" />
      </button>
      <button
        class="btn-secondary round"
        :aria-label="p.favorite ? '取消收藏' : '收藏商品'"
        :aria-pressed="p.favorite"
        :disabled="shop.saving.has(p.slug)"
        @click="toggle(p)"
      >
        <Icon :name="p.favorite ? 'heart-filled' : 'heart'" />
      </button>
      <button v-if="purchasable" class="btn-primary" @click="checkout">
        模拟购买<Icon name="arrow-right" />
      </button>
      <button v-else class="btn-primary" @click="inquire('telegram')">
        <Icon name="telegram" />私信咨询
      </button>
    </div>
  </div>
  <div v-else class="panel empty animate-pulse" role="status">加载中…</div>
</template>
<style scoped>
.field[aria-invalid="true"] {
  border-color: var(--status-danger);
  outline-color: var(--status-danger);
}
@media (min-width: 768px) {
  aside {
    top: calc(var(--topbar-compact) + 16px);
    max-height: calc(100dvh - var(--topbar-compact) - 32px);
    overflow-y: auto;
  }
}
.dock {
  background: var(--frost);
}
.variants {
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 145px), 1fr));
}
.sibling-scroll {
  max-height: 260px;
  overflow-y: auto;
  padding-right: 4px;
}
.sibling-item {
  display: block;
}
.sibling-tag {
  border: 1px solid var(--line);
  border-radius: 999px;
  padding: 1px 6px;
}
</style>
