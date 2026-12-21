<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import { api, read, type Models } from "@shop/api-client";

const emit = defineEmits<{ error: [e: unknown] }>();

type Status = Models["AdminServiceRequestView"]["status"];
const statusLabels: Record<Status, string> = {
  PENDING: "待评估",
  QUOTED: "已报价",
  IN_PROGRESS: "开发中",
  DELIVERED: "已交付",
  CLOSED: "已关闭",
};
const statusTypes: Record<Status, "warning" | "primary" | "success" | "info"> = {
  PENDING: "warning",
  QUOTED: "primary",
  IN_PROGRESS: "primary",
  DELIVERED: "success",
  CLOSED: "info",
};

const busy = ref(false);
const saving = ref(false);
const statusFilter = ref<Status | "">("");
const q = ref("");
const page = ref(1);
const data = ref<Models["AdminServiceRequestPage"]>();

const drawer = ref(false);
const active = ref<Models["AdminServiceRequestView"]>();
const editForm = reactive<{
  status: Status;
  adminReply: string;
  internalNote: string;
}>({
  status: "PENDING",
  adminReply: "",
  internalNote: "",
});

async function reload(n = page.value) {
  busy.value = true;
  try {
    data.value = await read(
      api.GET("/api/v1/admin/service-requests", {
        params: {
          query: {
            status: statusFilter.value || undefined,
            q: q.value.trim() || undefined,
            page: n,
            size: 15,
          },
        },
      }),
    );
    page.value = n;
  } catch (e) {
    emit("error", e);
  } finally {
    busy.value = false;
  }
}

function openDrawer(row: Models["AdminServiceRequestView"]) {
  active.value = row;
  editForm.status = row.status;
  editForm.adminReply = row.adminReply || "";
  editForm.internalNote = row.internalNote || "";
  drawer.value = true;
}

async function save() {
  if (!active.value || saving.value) return;
  saving.value = true;
  try {
    active.value = await read(
      api.PUT("/api/v1/admin/service-requests/{id}", {
        params: { path: { id: active.value.id } },
        body: {
          status: editForm.status,
          adminReply: editForm.adminReply,
          internalNote: editForm.internalNote,
        },
      }),
    );
    ElMessage.success("定制需求单已更新");
    drawer.value = false;
    await reload();
  } catch (e) {
    emit("error", e);
  } finally {
    saving.value = false;
  }
}

onMounted(() => reload(1));
defineExpose({ reload });
</script>

<template>
  <div>
    <form class="row" @submit.prevent="reload(1)">
      <el-select
        v-model="statusFilter"
        placeholder="全部状态"
        clearable
        style="width: 150px"
        @change="reload(1)"
      >
        <el-option
          v-for="(label, key) in statusLabels"
          :key="key"
          :label="label"
          :value="key"
        />
      </el-select>
      <el-input
        v-model="q"
        placeholder="搜索单号、服务主题、联系方式或用户名"
        clearable
      />
      <el-button native-type="submit" :loading="busy">查询</el-button>
    </form>

    <el-table :data="data?.items" row-key="id" :empty-text="busy ? '加载中…' : '暂无定制需求单'">
      <el-table-column prop="requestNo" label="需求单号" width="175" />
      <el-table-column prop="serviceTitle" label="服务主题" min-width="180" />
      <el-table-column prop="contactInfo" label="联系方式" min-width="150" />
      <el-table-column label="预算 / 周期" min-width="160">
        <template #default="{ row }">
          {{ row.budgetRange || "—" }} / {{ row.expectedTimeline || "—" }}
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="statusTypes[row.status as Status]">
            {{ statusLabels[row.status as Status] || row.status }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="提交时间" width="160">
        <template #default="{ row }">
          {{ new Date(row.createdAt).toLocaleString() }}
        </template>
      </el-table-column>
      <el-table-column label="操作" width="110">
        <template #default="{ row }">
          <el-button type="primary" plain size="small" @click="openDrawer(row)">
            处理 / 回复
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      layout="prev,pager,next,total"
      :current-page="page"
      :page-size="15"
      :total="data?.total || 0"
      @current-change="(n: number) => reload(n)"
    />

    <el-drawer
      v-model="drawer"
      :title="active ? `处理需求单 · ${active.requestNo}` : '处理需求单'"
      size="min(560px, 94vw)"
      destroy-on-close
    >
      <div v-if="active" class="drawer-body">
        <div class="meta-box">
          <p><strong>服务主题：</strong>{{ active.serviceTitle }}</p>
          <p><strong>联系方式：</strong>{{ active.contactInfo }}</p>
          <p v-if="active.username"><strong>登录账号：</strong>{{ active.username }}</p>
          <p v-if="active.productSlug"><strong>关联商品：</strong>{{ active.productSlug }}</p>
          <p>
            <strong>预算 / 周期：</strong>{{ active.budgetRange || "未填" }} /
            {{ active.expectedTimeline || "未填" }}
          </p>
          <p><strong>需求详情：</strong></p>
          <pre class="detail-pre">{{ active.detail }}</pre>
        </div>

        <form class="editor" @submit.prevent="save">
          <label>
            需求状态
            <el-select v-model="editForm.status">
              <el-option
                v-for="(label, key) in statusLabels"
                :key="key"
                :label="label"
                :value="key"
              />
            </el-select>
          </label>
          <label>
            客户可见报价 / 排期回复（将在前台进度查询页展示）
            <el-input
              v-model="editForm.adminReply"
              type="textarea"
              :rows="4"
              maxlength="4000"
              placeholder="输入评估结论、工期排期与报价说明"
            />
          </label>
          <label>
            内部备注（仅管理员可见，公开接口绝不返回）
            <el-input
              v-model="editForm.internalNote"
              type="textarea"
              :rows="3"
              maxlength="4000"
              placeholder="成本评估、客户背景或内部跟进记录"
            />
          </label>
          <div>
            <el-button type="primary" native-type="submit" :loading="saving">
              保存状态与回复
            </el-button>
          </div>
        </form>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.drawer-body {
  display: grid;
  gap: 18px;
}
.meta-box {
  background: #f5f7fa;
  border-radius: 10px;
  padding: 14px;
  font-size: 13px;
  display: grid;
  gap: 6px;
}
.meta-box p {
  margin: 0;
}
.detail-pre {
  margin: 4px 0 0;
  white-space: pre-wrap;
  font: inherit;
  color: #303133;
  background: white;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  padding: 10px;
}
</style>
