<script setup lang="ts">
import { ElSwitch } from "element-plus";
import { ref } from "vue";
import type { Models, Product } from "@shop/api-client";
const props = defineProps<{ item?: Product; groups: Models["Category"][]; busy: boolean }>();
const emit = defineEmits<{ save: [value: Models["ProductInput"]]; close: [] }>();
const item = props.item;
const draft = ref<Models["ProductInput"]>(
  item
    ? {
        categoryId: item.categoryId,
        title: item.title,
        slug: item.slug,
        summary: item.summary,
        coverImage: item.coverImage || undefined,
        iconText: item.iconText || undefined,
        deliveryNote: item.deliveryNote || undefined,
        description: item.description,
        sourceType: item.sourceType,
        pricingType: item.pricingType,
        deliveryType: item.deliveryType,
        status: item.status,
        featured: item.featured,
        attributes: item.attributes,
        formFields: item.formFields,
        images: [...item.images],
        skus: item.skus.map((s) => ({ ...s })),
      }
    : {
        categoryId: props.groups[0]?.id || 0,
        title: "",
        slug: "",
        summary: "",
        description: "",
        sourceType: "SELF",
        pricingType: "FIXED",
        deliveryType: "MANUAL",
        status: "DRAFT",
        featured: false,
        attributes: [],
        formFields: [],
        skus: [],
        images: [],
      },
);
const sources = { SELF: "自营", SUPPLIER: "供应商" };
const prices = {
  FIXED: "固定售价",
  COST_PLUS: "成本加价（预留）",
  CUSTOM: "定制报价",
  FREE: "免费",
};
const deliveries = {
  CONTACT: "私信联系",
  MANUAL: "人工交付",
  DOWNLOAD: "下载",
  LICENSE_KEY: "卡密",
  API: "API",
};
const states = { DRAFT: "草稿", PUBLISHED: "上架", UNPUBLISHED: "下架" };
function save() {
  emit("save", {
    ...draft.value,
    coverImage: draft.value.coverImage?.trim() || undefined,
    images: draft.value.images.map((url) => url.trim()),
  });
}
</script>
<template>
  <form class="editor" @submit.prevent="save">
    <div class="fields">
      <label>商品名称<el-input v-model="draft.title" required maxlength="120" /></label>
      <label
        >Slug（小写英文、数字及连字符）<el-input v-model="draft.slug" required maxlength="120"
      /></label>
      <label
        >分类<el-select v-model="draft.categoryId"
          ><el-option v-for="c in groups" :key="c.id" :value="c.id" :label="c.name" /></el-select
      ></label>
      <label
        >来源<el-select v-model="draft.sourceType"
          ><el-option v-for="(v, k) in sources" :key="k" :value="k" :label="v" /></el-select
      ></label>
      <label
        >定价<el-select v-model="draft.pricingType"
          ><el-option v-for="(v, k) in prices" :key="k" :value="k" :label="v" /></el-select
      ></label>
      <label
        >交付方式<el-select v-model="draft.deliveryType"
          ><el-option v-for="(v, k) in deliveries" :key="k" :value="k" :label="v" /></el-select
      ></label>
      <label>无图符号<el-input v-model="draft.iconText" maxlength="32" /></label>
      <label>封面图 HTTPS 地址<el-input v-model="draft.coverImage" maxlength="512" /></label>
    </div>
    <label>设为首页精选（featured）<el-switch v-model="draft.featured" /></label>
    <label>一句话简介<el-input v-model="draft.summary" required maxlength="255" /></label>
    <label>交付说明<el-input v-model="draft.deliveryNote" maxlength="255" /></label>
    <label
      >详情<el-input type="textarea" v-model="draft.description" maxlength="10000" :rows="3"
    /></label>
    <strong>规格 / 售价（元） / 库存</strong>
    <div v-for="(s, i) in draft.skus" :key="i" class="row">
      <el-input v-model="s.name" placeholder="规格名称" required maxlength="100" />
      <el-input-number
        v-model="s.price"
        :min="0"
        :precision="2"
        :step="0.01"
        :max="9999999999.99"
        :controls="false"
        aria-label="售价"
      />
      <el-input-number
        v-model="s.stock"
        :min="0"
        :precision="0"
        :max="2147483647"
        :controls="false"
        aria-label="库存"
      />
      <el-button @click="draft.skus.splice(i, 1)">移除</el-button>
    </div>
    <div>
      <el-button
        :disabled="draft.skus.length >= 50"
        @click="draft.skus.push({ name: '', price: 0, stock: 0 })"
        >添加规格</el-button
      >
      <el-button :disabled="draft.images.length >= 20" @click="draft.images.push('')"
        >添加详情图</el-button
      >
    </div>
    <div v-for="(_, i) in draft.images" :key="i" class="row">
      <el-input v-model="draft.images[i]" required placeholder="详情图 HTTPS 地址" /><el-button
        @click="draft.images.splice(i, 1)"
        >移除</el-button
      >
    </div>
    <label
      >发布状态<el-select v-model="draft.status"
        ><el-option v-for="(v, k) in states" :key="k" :value="k" :label="v" /></el-select
    ></label>
    <div>
      <el-button @click="emit('close')">取消</el-button
      ><el-button type="primary" native-type="submit" :loading="busy">保存商品</el-button>
    </div>
  </form>
</template>
