<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  support,
  type SupportKbArticle,
  type SupportKbArticleInput,
  type SupportKbCategory,
  type SupportTicketDetail,
  type SupportTicketPriority,
  type SupportTicketStatus,
  type SupportTicketSummary,
  type SupportTicketType,
} from "@shop/api-client";

const emit = defineEmits<{ (e: "error", err: unknown): void }>();

const section = ref<"tickets" | "kb">("tickets");
const busy = ref(false);

// ---- Tickets ----
const tickets = ref<SupportTicketSummary[]>([]);
const ticketFilter = reactive<{
  status: SupportTicketStatus | "";
  type: SupportTicketType | "";
  q: string;
}>({ status: "", type: "", q: "" });

const detailDrawer = ref(false);
const activeTicket = ref<SupportTicketDetail | null>(null);
const replyText = ref("");
const replyNextStatus = ref<SupportTicketStatus>("WAITING_USER");
const editStatus = ref<SupportTicketStatus>("OPEN");
const editPriority = ref<SupportTicketPriority>("NORMAL");

const statusLabels: Record<SupportTicketStatus, string> = {
  OPEN: "待处理",
  IN_PROGRESS: "处理中",
  WAITING_USER: "待用户回复",
  RESOLVED: "已解决",
  CLOSED: "已关闭",
};

const typeLabels: Record<SupportTicketType, string> = {
  AFTER_SALES: "售后问题",
  TOPUP_REQUEST: "代充需求",
  CUSTOM_REQUEST: "定制需求",
  CONSULTATION: "购买咨询",
};

const kbCategoryLabels: Record<SupportKbCategory, string> = {
  FAQ: "常见问题",
  PURCHASE: "购买与付款",
  AFTER_SALES: "售后保障",
  CUSTOM: "代充与定制",
};

// ---- KB ----
const kbList = ref<SupportKbArticle[]>([]);
const kbQuery = ref("");
const kbDialog = ref(false);
const editingKbId = ref<number | null>(null);
const kbForm = reactive<SupportKbArticleInput>({
  slug: "",
  title: "",
  category: "FAQ",
  keywords: "",
  content: "",
  published: true,
  sortOrder: 50,
});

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

async function loadTickets() {
  tickets.value = await support.adminListTickets(ticketFilter);
}

async function openTicket(ticketNo: string) {
  activeTicket.value = await support.adminGetTicket(ticketNo);
  editStatus.value = activeTicket.value.status;
  editPriority.value = activeTicket.value.priority;
  replyNextStatus.value =
    activeTicket.value.status === "OPEN" ? "WAITING_USER" : activeTicket.value.status;
  replyText.value = "";
  detailDrawer.value = true;
}

async function saveTicketStatus() {
  if (!activeTicket.value) return;
  activeTicket.value = await support.adminUpdateTicketStatus(
    activeTicket.value.ticketNo,
    editStatus.value,
    editPriority.value,
  );
  ElMessage.success("工单状态已更新");
  await loadTickets();
}

async function sendAdminReply() {
  if (!activeTicket.value || !replyText.value.trim()) return;
  activeTicket.value = await support.adminReplyTicket(
    activeTicket.value.ticketNo,
    replyText.value.trim(),
    replyNextStatus.value,
  );
  editStatus.value = activeTicket.value.status;
  replyText.value = "";
  ElMessage.success("回复已发送");
  await loadTickets();
}

async function loadKb() {
  kbList.value = await support.adminListKb(kbQuery.value);
}

function openKbDialog(item?: SupportKbArticle) {
  if (item) {
    editingKbId.value = item.id;
    kbForm.slug = item.slug;
    kbForm.title = item.title;
    kbForm.category = item.category;
    kbForm.keywords = item.keywords;
    kbForm.content = item.content;
    kbForm.published = item.published;
    kbForm.sortOrder = item.sortOrder;
  } else {
    editingKbId.value = null;
    kbForm.slug = "";
    kbForm.title = "";
    kbForm.category = "FAQ";
    kbForm.keywords = "";
    kbForm.content = "";
    kbForm.published = true;
    kbForm.sortOrder = 50;
  }
  kbDialog.value = true;
}

async function saveKb() {
  if (editingKbId.value) {
    await support.adminUpdateKb(editingKbId.value, { ...kbForm });
    ElMessage.success("知识库条目已更新");
  } else {
    await support.adminCreateKb({ ...kbForm });
    ElMessage.success("知识库条目已创建");
  }
  kbDialog.value = false;
  await loadKb();
}

async function removeKb(item: SupportKbArticle) {
  await ElMessageBox.confirm(`确认删除知识库条目「${item.title}」？`, "删除确认");
  await support.adminDeleteKb(item.id);
  ElMessage.success("已删除");
  await loadKb();
}

function formatTime(iso: string) {
  return new Date(iso).toLocaleString();
}

async function reload() {
  await run(async () => {
    await Promise.all([loadTickets(), loadKb()]);
  });
}

defineExpose({ reload });
onMounted(reload);
</script>

<template>
  <div class="support-admin">
    <div class="row">
      <el-radio-group v-model="section">
        <el-radio-button value="tickets">工单管理 ({{ tickets.length }})</el-radio-button>
        <el-radio-button value="kb">知识库 / FAQ ({{ kbList.length }})</el-radio-button>
      </el-radio-group>
      <el-button :loading="busy" @click="reload">刷新</el-button>
    </div>

    <!-- Tickets Section -->
    <template v-if="section === 'tickets'">
      <form class="row" @submit.prevent="run(loadTickets)">
        <el-select v-model="ticketFilter.status" placeholder="全部状态" clearable style="width: 140px">
          <el-option v-for="(label, key) in statusLabels" :key="key" :label="label" :value="key" />
        </el-select>
        <el-select v-model="ticketFilter.type" placeholder="全部类型" clearable style="width: 140px">
          <el-option v-for="(label, key) in typeLabels" :key="key" :label="label" :value="key" />
        </el-select>
        <el-input v-model="ticketFilter.q" placeholder="按单号、标题、用户名或商品搜索" clearable />
        <el-button type="primary" native-type="submit" :loading="busy">筛选</el-button>
      </form>

      <el-table :data="tickets" row-key="ticketNo" empty-text="暂无工单">
        <el-table-column prop="ticketNo" label="单号" width="175" />
        <el-table-column prop="username" label="用户" width="110" />
        <el-table-column label="类型" width="96">
          <template #default="{ row }">{{ typeLabels[row.ticketType as SupportTicketType] }}</template>
        </el-table-column>
        <el-table-column prop="subject" label="标题" min-width="180" />
        <el-table-column label="状态" width="105">
          <template #default="{ row }">
            <el-tag
              :type="
                row.status === 'OPEN'
                  ? 'danger'
                  : row.status === 'WAITING_USER'
                    ? 'warning'
                    : row.status === 'RESOLVED' || row.status === 'CLOSED'
                      ? 'success'
                      : 'info'
              "
            >
              {{ statusLabels[row.status as SupportTicketStatus] }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="165">
          <template #default="{ row }">{{ formatTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button type="primary" link @click="run(() => openTicket(row.ticketNo))">
              处理
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-drawer
        v-model="detailDrawer"
        :title="activeTicket ? `工单 ${activeTicket.ticketNo}` : '工单详情'"
        size="min(560px, 94vw)"
        destroy-on-close
      >
        <div v-if="activeTicket" class="editor">
          <div>
            <h3 style="margin: 0 0 6px">{{ activeTicket.subject }}</h3>
            <p style="margin: 0; color: #606266; font-size: 13px">
              用户：{{ activeTicket.username }} · 类型：{{ typeLabels[activeTicket.ticketType] }}
              <template v-if="activeTicket.productTitle"> · 商品：{{ activeTicket.productTitle }}</template>
              <template v-if="activeTicket.skuName"> / {{ activeTicket.skuName }}</template>
            </p>
            <p v-if="activeTicket.contactValue" style="margin: 4px 0 0; color: #606266; font-size: 13px">
              联系方式：{{ activeTicket.contactChannel }} · {{ activeTicket.contactValue }}
            </p>
          </div>

          <el-card shadow="never">
            <div style="white-space: pre-wrap">{{ activeTicket.details }}</div>
          </el-card>

          <div class="row">
            <el-select v-model="editStatus" style="width: 150px">
              <el-option v-for="(label, key) in statusLabels" :key="key" :label="label" :value="key" />
            </el-select>
            <el-select v-model="editPriority" style="width: 120px">
              <el-option label="低优先级" value="LOW" />
              <el-option label="普通" value="NORMAL" />
              <el-option label="高优先级" value="HIGH" />
            </el-select>
            <el-button :loading="busy" @click="run(saveTicketStatus)">更新状态</el-button>
          </div>

          <div class="editor">
            <el-card
              v-for="reply in activeTicket.replies"
              :key="reply.id"
              shadow="never"
              :body-style="{ padding: '10px 14px' }"
            >
              <div class="row" style="margin-bottom: 4px">
                <strong>
                  {{
                    reply.authorRole === "ADMIN"
                      ? `管理员 · ${reply.authorName}`
                      : reply.authorRole === "SYSTEM"
                        ? "系统通知"
                        : `用户 · ${reply.authorName}`
                  }}
                </strong>
                <span style="font-size: 12px; color: #909399">{{ formatTime(reply.createdAt) }}</span>
              </div>
              <div style="white-space: pre-wrap; font-size: 14px">{{ reply.content }}</div>
            </el-card>
          </div>

          <form class="editor" @submit.prevent="run(sendAdminReply)">
            <el-input
              v-model="replyText"
              type="textarea"
              :rows="3"
              maxlength="4000"
              placeholder="输入管理员回复内容…"
              required
            />
            <div class="row">
              <el-select v-model="replyNextStatus" style="width: 170px">
                <el-option v-for="(label, key) in statusLabels" :key="key" :label="`回复后置为：${label}`" :value="key" />
              </el-select>
              <el-button type="primary" native-type="submit" :loading="busy">发送回复</el-button>
            </div>
          </form>
        </div>
      </el-drawer>
    </template>

    <!-- KB Section -->
    <template v-else>
      <form class="row" @submit.prevent="run(loadKb)">
        <el-input v-model="kbQuery" placeholder="搜索知识库标题、关键词或正文" clearable />
        <el-button native-type="submit" :loading="busy">搜索</el-button>
        <el-button type="primary" @click="openKbDialog()">新建知识库条目</el-button>
      </form>

      <el-table :data="kbList" row-key="id" empty-text="暂无知识库条目">
        <el-table-column prop="sortOrder" label="排序" width="70" />
        <el-table-column prop="title" label="标题" min-width="180" />
        <el-table-column prop="slug" label="Slug" min-width="150" />
        <el-table-column label="分类" width="105">
          <template #default="{ row }">{{ kbCategoryLabels[row.category as SupportKbCategory] }}</template>
        </el-table-column>
        <el-table-column label="状态" width="85">
          <template #default="{ row }">
            <el-tag :type="row.published ? 'success' : 'info'">
              {{ row.published ? "已发布" : "草稿" }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140">
          <template #default="{ row }">
            <el-button link type="primary" @click="openKbDialog(row)">编辑</el-button>
            <el-button link type="danger" @click="run(() => removeKb(row))">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-dialog
        v-model="kbDialog"
        :title="editingKbId ? '编辑知识库条目' : '新建知识库条目'"
        width="min(640px, 94vw)"
        destroy-on-close
      >
        <form class="editor" @submit.prevent="run(saveKb)">
          <label>
            标题
            <el-input v-model.trim="kbForm.title" maxlength="160" required />
          </label>
          <label>
            Slug（仅小写字母、数字和连字符）
            <el-input v-model.trim="kbForm.slug" maxlength="120" required />
          </label>
          <div class="fields">
            <label>
              分类
              <el-select v-model="kbForm.category">
                <el-option v-for="(label, key) in kbCategoryLabels" :key="key" :label="label" :value="key" />
              </el-select>
            </label>
            <label>
              排序权重（越小越靠前）
              <el-input-number v-model="kbForm.sortOrder" :min="0" :max="9999" />
            </label>
          </div>
          <label>
            关键词（逗号分隔，用于智能客服检索）
            <el-input v-model.trim="kbForm.keywords" maxlength="255" />
          </label>
          <label>
            正文内容
            <el-input v-model="kbForm.content" type="textarea" :rows="6" maxlength="8000" required />
          </label>
          <label>
            <el-switch v-model="kbForm.published" active-text="前台与智能客服可见" inactive-text="仅后台草稿" />
          </label>
          <div class="row">
            <el-button @click="kbDialog = false">取消</el-button>
            <el-button type="primary" native-type="submit" :loading="busy">保存</el-button>
          </div>
        </form>
      </el-dialog>
    </template>
  </div>
</template>
