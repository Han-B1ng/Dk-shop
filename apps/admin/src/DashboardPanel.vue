<script setup lang="ts">
import { onMounted, ref } from "vue";
import { ElMessage } from "element-plus";
import {
  analytics,
  api,
  read,
  message,
  type AnalyticsOverview,
  type Models,
} from "@shop/api-client";

const emit = defineEmits<{
  error: [e: unknown];
  navigate: [tab: string];
  synced: [];
}>();

const busy = ref(false);
const syncing = ref(false);
const testingNotify = ref(false);
const summary = ref<Models["DashboardSummary"]>();
const recentAnalytics = ref<AnalyticsOverview>();

const sourceLabels: Record<string, string> = {
  "hanb1ng.com": "主页导流 (hanb1ng.com)",
  direct: "直接访问",
  search: "搜索引擎",
  social: "社交 / 社区",
  other: "其他外链",
};

function money(val: number | null | undefined): string {
  return `¥${Number(val ?? 0).toFixed(2)}`;
}

async function reload() {
  busy.value = true;
  try {
    const [dash, an] = await Promise.all([
      read(api.GET("/api/v1/admin/dashboard")) as Promise<Models["DashboardSummary"]>,
      analytics.overview(7).catch(() => undefined),
    ]);
    summary.value = dash;
    recentAnalytics.value = an;
  } catch (e) {
    emit("error", e);
  } finally {
    busy.value = false;
  }
}

async function syncNow() {
  if (syncing.value) return;
  syncing.value = true;
  try {
    const res = await read(api.POST("/api/v1/admin/supplier/sync"));
    ElMessage.success(
      `同步完成：获取 ${res.totalFetched} 款，新增 ${res.created}，更新 ${res.updated}，停用 ${res.deactivated}`,
    );
    emit("synced");
    await reload();
  } catch (e) {
    emit("error", e);
  } finally {
    syncing.value = false;
  }
}

async function sendTestNotify() {
  if (testingNotify.value) return;
  testingNotify.value = true;
  try {
    const res = await read(api.POST("/api/v1/admin/ops/notify-test"));
    if (res.dispatched) {
      ElMessage.success("测试运营通知已发出，请查收管理员邮箱或 Webhook");
    } else {
      ElMessage.warning("当前环境未配置 SMTP 邮件或 Webhook，未实际投递");
    }
  } catch (e) {
    ElMessage.error(message(e));
  } finally {
    testingNotify.value = false;
  }
}

onMounted(reload);
defineExpose({ reload });
</script>

<template>
  <div class="dash-wrap">
    <div class="dash-actions">
      <el-button :loading="busy" @click="reload">刷新工作台</el-button>
      <el-button type="primary" :loading="syncing" @click="syncNow">
        立即同步供应商目录
      </el-button>
      <el-button :loading="testingNotify" @click="sendTestNotify">
        发送测试通知
      </el-button>
      <el-button @click="emit('navigate', 'analytics')">查看完整统计</el-button>
      <el-button @click="emit('navigate', 'finance')">财务记账</el-button>
    </div>

    <template v-if="summary">
      <div class="stat-grid">
        <div class="stat-card clickable" @click="emit('navigate', 'analytics')">
          <span class="stat-label">今日流量（PV / UV）</span>
          <strong class="stat-num">
            {{ summary.todayPv }} <span class="slash">/</span> {{ summary.todayUv }}
          </strong>
          <span class="stat-sub">零 Cookie 统计 · 点击看近 7/30 天趋势</span>
        </div>
        <div class="stat-card clickable" @click="emit('navigate', 'finance')">
          <span class="stat-label">本月实收 / 净毛利</span>
          <strong class="stat-num pos">
            {{ money(summary.monthNetProfit) }}
          </strong>
          <span class="stat-sub">
            本月营收 {{ money(summary.monthRevenue) }} · 点击记一笔 / 看月报
          </span>
        </div>
        <div class="stat-card clickable" @click="emit('navigate', 'support')">
          <span class="stat-label">待处理工单</span>
          <strong class="stat-num" :class="{ warn: summary.pendingTickets > 0 }">
            {{ summary.pendingTickets }}
          </strong>
          <span class="stat-sub">点击前往客服中心</span>
        </div>
        <div class="stat-card clickable" @click="emit('navigate', 'service-requests')">
          <span class="stat-label">待跟进定制需求</span>
          <strong class="stat-num" :class="{ warn: summary.pendingServiceRequests > 0 }">
            {{ summary.pendingServiceRequests }}
          </strong>
          <span class="stat-sub">点击回复报价与排期</span>
        </div>
        <div class="stat-card">
          <span class="stat-label">请求人工接管会话</span>
          <strong class="stat-num" :class="{ warn: summary.humanSupportSessions > 0 }">
            {{ summary.humanSupportSessions }}
          </strong>
          <span class="stat-sub">AI 客服触发转人工总数</span>
        </div>
        <div class="stat-card clickable" @click="emit('navigate', 'products')">
          <span class="stat-label">在售商品总数</span>
          <strong class="stat-num">{{ summary.publishedProducts.total }}</strong>
          <span class="stat-sub">
            自营 {{ summary.publishedProducts.selfServices }} · AI 商品
            {{ summary.publishedProducts.aiGoods }} · 代充
            {{ summary.publishedProducts.recharge }}
          </span>
        </div>
      </div>

      <div class="status-strip">
        <el-tag :type="summary.opsStatus.emailConfigured ? 'success' : 'info'">
          邮件运营提醒：{{ summary.opsStatus.emailConfigured ? "已启用" : "未配置" }}
        </el-tag>
        <el-tag :type="summary.opsStatus.deepSeekEnabled ? 'success' : 'warning'">
          AI 客服模型：{{
            summary.opsStatus.deepSeekEnabled
              ? `DeepSeek (${summary.opsStatus.deepSeekModel})`
              : "本地工具模式"
          }}
        </el-tag>
        <el-tag :type="summary.opsStatus.scheduledSyncEnabled ? 'success' : 'info'">
          每小时价格巡检：{{ summary.opsStatus.scheduledSyncEnabled ? "已开启" : "未开启" }}
        </el-tag>
        <el-tag :type="summary.outOfStockSupplierProducts > 0 ? 'warning' : 'success'">
          上游缺货已上架商品：{{ summary.outOfStockSupplierProducts }}
        </el-tag>
        <el-tag type="info">
          最近同步：{{
            summary.supplierStatus.lastSyncedAt
              ? new Date(summary.supplierStatus.lastSyncedAt).toLocaleString()
              : "尚未同步"
          }}
        </el-tag>
      </div>

      <section v-if="recentAnalytics" class="inversion-box">
        <div class="inversion-head">
          <h3>近 7 天来源与热门商品 Top 5</h3>
          <div class="quick-links">
            <el-button link type="primary" @click="emit('navigate', 'analytics')">
              查看完整统计 →
            </el-button>
            <el-button link type="primary" @click="emit('navigate', 'finance')">
              财务记账 →
            </el-button>
          </div>
        </div>
        <div class="mini-analytics">
          <div class="mini-sources">
            <div class="mini-title">来源分布（总 PV {{ recentAnalytics.totalPv }}）</div>
            <div v-if="recentAnalytics.sources.length" class="mini-source-list">
              <div
                v-for="s in recentAnalytics.sources"
                :key="s.source"
                class="mini-source-row"
              >
                <span>{{ sourceLabels[s.source] || s.source }}</span>
                <span>PV {{ s.pv }} ({{ Number(s.ratio).toFixed(1) }}%)</span>
              </div>
            </div>
            <p v-else class="muted-tip">近 7 天暂无访问来源数据</p>
          </div>
          <div class="mini-products">
            <div class="mini-title">热门商品 Top 5</div>
            <el-table
              v-if="recentAnalytics.topProducts.length"
              :data="recentAnalytics.topProducts.slice(0, 5)"
              size="small"
              row-key="productSlug"
            >
              <el-table-column prop="productTitle" label="商品" min-width="150" />
              <el-table-column prop="views" label="浏览" width="68" align="right" />
              <el-table-column prop="inquiryClicks" label="咨询" width="68" align="right" />
            </el-table>
            <p v-else class="muted-tip">近 7 天暂无商品浏览记录</p>
          </div>
        </div>
      </section>

      <section class="inversion-box">
        <div class="inversion-head">
          <h3>价格倒挂预警（上游参考成本 &gt; 当前展示售价）</h3>
          <el-tag :type="summary.invertedProducts.length ? 'danger' : 'success'">
            {{
              summary.invertedProducts.length
                ? `${summary.invertedProducts.length} 款异常`
                : "状态健康"
            }}
          </el-tag>
        </div>
        <el-table
          v-if="summary.invertedProducts.length"
          :data="summary.invertedProducts"
          row-key="id"
          size="small"
        >
          <el-table-column prop="title" label="商品名称" min-width="200" />
          <el-table-column prop="slug" label="Slug" min-width="150" />
          <el-table-column label="上游参考成本" width="130">
            <template #default="{ row }">¥{{ row.basePrice.toFixed(2) }}</template>
          </el-table-column>
          <el-table-column label="当前展示价" width="120">
            <template #default="{ row }">¥{{ row.displayPrice.toFixed(2) }}</template>
          </el-table-column>
          <el-table-column label="倒挂差额" width="120">
            <template #default="{ row }">
              <span class="neg">
                -¥{{ (row.basePrice - row.displayPrice).toFixed(2) }}
              </span>
            </template>
          </el-table-column>
        </el-table>
        <p v-else class="healthy-tip">
          所有已上架供应商商品的当前展示售价均高于或等于上游参考成本。
        </p>
      </section>
    </template>
  </div>
</template>

<style scoped>
.dash-wrap {
  display: grid;
  gap: 20px;
}
.dash-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 14px;
}
.stat-card {
  border: 1px solid #e4e7ed;
  border-radius: 12px;
  padding: 16px;
  background: #fafafa;
  display: grid;
  gap: 6px;
}
.stat-card.clickable {
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}
.stat-card.clickable:hover {
  border-color: #409eff;
  background: #f5f9ff;
}
.stat-label {
  font-size: 13px;
  color: #606266;
}
.stat-num {
  font-size: 26px;
  line-height: 1.1;
  color: #303133;
}
.stat-num .slash {
  font-weight: 400;
  color: #c0c4cc;
  font-size: 20px;
}
.stat-num.warn {
  color: #e6a23c;
}
.stat-num.pos {
  color: #2f9e44;
}
.stat-sub {
  font-size: 12px;
  color: #909399;
}
.status-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.inversion-box {
  border: 1px solid #ebeef5;
  border-radius: 12px;
  padding: 16px;
}
.inversion-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.inversion-head h3 {
  margin: 0;
  font-size: 15px;
}
.quick-links {
  display: flex;
  gap: 10px;
}
.mini-analytics {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
  gap: 16px;
}
.mini-title {
  font-size: 13px;
  font-weight: 600;
  color: #606266;
  margin-bottom: 8px;
}
.mini-source-list {
  display: grid;
  gap: 8px;
}
.mini-source-row {
  display: flex;
  justify-content: space-between;
  padding: 8px 10px;
  border-radius: 8px;
  background: #fafafa;
  font-size: 13px;
}
.muted-tip {
  margin: 0;
  font-size: 13px;
  color: #909399;
}
.healthy-tip {
  margin: 0;
  font-size: 13px;
  color: #67c23a;
}
.neg {
  color: #f56c6c;
  font-weight: 600;
}
</style>
