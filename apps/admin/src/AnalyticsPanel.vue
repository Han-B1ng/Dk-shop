<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { analytics, type AnalyticsOverview } from "@shop/api-client";

const emit = defineEmits<{
  error: [e: unknown];
}>();

const days = ref<7 | 30>(7);
const busy = ref(false);
const data = ref<AnalyticsOverview>();

const sourceLabels: Record<string, string> = {
  "hanb1ng.com": "个人主页导流 (hanb1ng.com)",
  direct: "直接访问 / 站内",
  search: "搜索引擎",
  social: "社交 / 社区",
  other: "其他外链",
};

const maxDailyPv = computed(() => {
  const list = data.value?.dailyTrend || [];
  return Math.max(1, ...list.map((d) => d.pv));
});

function barHeight(val: number): string {
  if (val <= 0) return "4%";
  return `${Math.max(8, Math.round((val / maxDailyPv.value) * 100))}%`;
}

function shortDate(iso: string): string {
  return iso.slice(5);
}

function conversionRate(views: number, clicks: number): string {
  if (views <= 0) return clicks > 0 ? "100%" : "0.0%";
  return `${((clicks / views) * 100).toFixed(1)}%`;
}

async function reload(targetDays: 7 | 30 = days.value) {
  days.value = targetDays;
  busy.value = true;
  try {
    data.value = await analytics.overview(targetDays);
  } catch (e) {
    emit("error", e);
  } finally {
    busy.value = false;
  }
}

onMounted(() => reload(days.value));
defineExpose({ reload });
</script>

<template>
  <div class="an-wrap">
    <div class="an-toolbar">
      <div class="an-range">
        <el-button
          :type="days === 7 ? 'primary' : 'default'"
          @click="reload(7)"
        >
          近 7 天
        </el-button>
        <el-button
          :type="days === 30 ? 'primary' : 'default'"
          @click="reload(30)"
        >
          近 30 天
        </el-button>
      </div>
      <div class="an-meta">
        <el-tag type="info" size="small">零 Cookie · 零明文 IP · 按天脱敏汇总</el-tag>
        <el-button :loading="busy" @click="reload(days)">刷新统计</el-button>
      </div>
    </div>

    <template v-if="data">
      <div class="kpi-grid">
        <div class="kpi-card">
          <span class="kpi-label">今日浏览量 (PV)</span>
          <strong class="kpi-num">{{ data.todayPv }}</strong>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">今日独立访客 (UV)</span>
          <strong class="kpi-num">{{ data.todayUv }}</strong>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">近 {{ data.days }} 天总 PV</span>
          <strong class="kpi-num">{{ data.totalPv }}</strong>
        </div>
        <div class="kpi-card">
          <span class="kpi-label">近 {{ data.days }} 天累计日 UV</span>
          <strong class="kpi-num">{{ data.totalUv }}</strong>
        </div>
      </div>

      <section class="panel-box">
        <div class="panel-head">
          <h3>每日流量趋势（近 {{ data.days }} 天）</h3>
          <div class="legend">
            <span class="legend-item"><i class="dot pv" />PV</span>
            <span class="legend-item"><i class="dot uv" />UV</span>
          </div>
        </div>
        <div class="chart-scroll">
          <div class="bar-chart" :class="{ dense: data.days > 14 }">
            <div
              v-for="point in data.dailyTrend"
              :key="point.date"
              class="bar-col"
              :title="`${point.date}：PV ${point.pv} / UV ${point.uv}`"
            >
              <div class="bar-pair">
                <div class="bar pv" :style="{ height: barHeight(point.pv) }">
                  <span v-if="data.days <= 7 && point.pv > 0" class="bar-val">
                    {{ point.pv }}
                  </span>
                </div>
                <div class="bar uv" :style="{ height: barHeight(point.uv) }" />
              </div>
              <span class="bar-date">{{ shortDate(point.date) }}</span>
            </div>
          </div>
        </div>
      </section>

      <div class="two-col">
        <section class="panel-box">
          <div class="panel-head">
            <h3>来源渠道分布</h3>
            <span class="sub-hint">突出主页导流效果</span>
          </div>
          <div v-if="data.sources.length" class="source-list">
            <div
              v-for="src in data.sources"
              :key="src.source"
              class="source-row"
              :class="{ highlight: src.source === 'hanb1ng.com' }"
            >
              <div class="source-top">
                <span class="source-name">
                  {{ sourceLabels[src.source] || src.source }}
                  <el-tag
                    v-if="src.source === 'hanb1ng.com'"
                    type="success"
                    size="small"
                  >
                    主页导流
                  </el-tag>
                </span>
                <span class="source-nums">
                  PV {{ src.pv }} · UV {{ src.uv }} ·
                  <strong>{{ Number(src.ratio).toFixed(1) }}%</strong>
                </span>
              </div>
              <div class="progress-track">
                <div
                  class="progress-fill"
                  :class="{ accent: src.source === 'hanb1ng.com' }"
                  :style="{ width: `${Math.min(100, Math.max(2, Number(src.ratio)))}%` }"
                />
              </div>
            </div>
          </div>
          <p v-else class="empty-tip">暂无来源记录</p>
        </section>

        <section class="panel-box">
          <div class="panel-head">
            <h3>热门商品排行 Top 10</h3>
            <span class="sub-hint">浏览与咨询点击转化</span>
          </div>
          <el-table
            v-if="data.topProducts.length"
            :data="data.topProducts"
            size="small"
            row-key="productSlug"
          >
            <el-table-column type="index" label="#" width="44" />
            <el-table-column prop="productTitle" label="商品 / 咨询项" min-width="160" />
            <el-table-column prop="views" label="浏览" width="76" align="right" />
            <el-table-column prop="inquiryClicks" label="咨询点击" width="88" align="right" />
            <el-table-column label="转化率" width="80" align="right">
              <template #default="{ row }">
                {{ conversionRate(row.views, row.inquiryClicks) }}
              </template>
            </el-table-column>
          </el-table>
          <p v-else class="empty-tip">近 {{ data.days }} 天暂无商品浏览记录</p>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.an-wrap {
  display: grid;
  gap: 18px;
}
.an-toolbar {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}
.an-range,
.an-meta {
  display: flex;
  align-items: center;
  gap: 8px;
}
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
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
.kpi-label {
  font-size: 13px;
  color: #606266;
}
.kpi-num {
  font-size: 28px;
  line-height: 1.1;
  color: #303133;
}
.panel-box {
  border: 1px solid #ebeef5;
  border-radius: 12px;
  padding: 16px;
  background: #fff;
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}
.panel-head h3 {
  margin: 0;
  font-size: 15px;
}
.sub-hint {
  font-size: 12px;
  color: #909399;
}
.legend {
  display: flex;
  gap: 12px;
  font-size: 12px;
  color: #606266;
}
.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}
.dot {
  width: 10px;
  height: 10px;
  border-radius: 2px;
  display: inline-block;
}
.dot.pv {
  background: #409eff;
}
.dot.uv {
  background: #67c23a;
}
.chart-scroll {
  overflow-x: auto;
}
.bar-chart {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  height: 180px;
  padding-top: 22px;
  min-width: 420px;
}
.bar-chart.dense {
  gap: 4px;
  min-width: 680px;
}
.bar-col {
  flex: 1;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
}
.bar-pair {
  width: 100%;
  flex: 1;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  gap: 3px;
}
.bar {
  width: 42%;
  max-width: 22px;
  min-width: 5px;
  border-radius: 4px 4px 0 0;
  position: relative;
  transition: height 0.2s ease;
}
.bar.pv {
  background: #409eff;
}
.bar.uv {
  background: #67c23a;
}
.bar-val {
  position: absolute;
  top: -18px;
  left: 50%;
  transform: translateX(-50%);
  font-size: 11px;
  color: #606266;
  white-space: nowrap;
}
.bar-date {
  font-size: 11px;
  color: #909399;
  white-space: nowrap;
}
.two-col {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 16px;
}
.source-list {
  display: grid;
  gap: 12px;
}
.source-row {
  padding: 10px 12px;
  border-radius: 8px;
  background: #fafafa;
  border: 1px solid #f0f2f5;
  display: grid;
  gap: 8px;
}
.source-row.highlight {
  background: #f0f9eb;
  border-color: #c2e7b0;
}
.source-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.source-name {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 500;
}
.source-nums {
  font-size: 12px;
  color: #606266;
}
.progress-track {
  height: 7px;
  border-radius: 99px;
  background: #ebeef5;
  overflow: hidden;
}
.progress-fill {
  height: 100%;
  border-radius: 99px;
  background: #409eff;
}
.progress-fill.accent {
  background: #67c23a;
}
.empty-tip {
  margin: 0;
  color: #909399;
  font-size: 13px;
}
</style>
