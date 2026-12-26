<template>
  <div class="app-container env-alert-data-page">
    <!-- 顶部栏 -->
    <div class="alert-header-card">
      <div>
        <h2>室内环境预警事件与处置中心</h2>
        <p>实时记录 Redis ZSet 10s 滑动窗触发的一级关注、二级严重告警及 60s 心跳离线事件</p>
      </div>
      <div class="header-actions">
        <el-button icon="Refresh" :loading="offlineLoading" @click="handleCheckOffline">
          立即执行 60s 离线巡检
        </el-button>
        <el-button type="primary" plain icon="RefreshRight" @click="getList">刷新列表</el-button>
      </div>
    </div>

    <!-- 检索与状态标签 -->
    <div class="filter-panel">
      <el-form :model="queryParams" :inline="true">
        <el-form-item label="设备名称">
          <el-input
            v-model="queryParams.deviceName"
            placeholder="如 ENV-STM32"
            clearable
            style="width: 180px"
            @keyup.enter="handleQuery"
          />
        </el-form-item>
        <el-form-item label="预警级别">
          <el-select v-model="queryParams.alertLevel" placeholder="全部级别" clearable style="width: 135px" @change="handleQuery">
            <el-option label="一级预警" :value="1" />
            <el-option label="二级告警" :value="2" />
          </el-select>
        </el-form-item>
        <el-form-item label="处置状态">
          <el-radio-group v-model="queryParams.status" @change="handleQuery">
            <el-radio-button :value="undefined">全部</el-radio-button>
            <el-radio-button :value="0">待处理</el-radio-button>
            <el-radio-button :value="1">已处理</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
          <el-button icon="RefreshLeft" @click="resetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <!-- 表格 -->
    <el-table v-loading="loading" :data="alertDataList" border stripe>
      <el-table-column label="设备名称" prop="deviceName" min-width="145" />
      <el-table-column label="监测点位" prop="deviceDescription" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.deviceDescription || row.accessLocation || '--' }}</template>
      </el-table-column>
      <el-table-column label="预警分级" width="125" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.type === 3" type="info" effect="dark">设备离线告警</el-tag>
          <el-tag v-else-if="Number(row.alertLevel) >= 2" type="danger" effect="light">二级告警</el-tag>
          <el-tag v-else type="warning" effect="light">一级预警</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="指标" prop="functionId" width="90" align="center">
        <template #default="{ row }">
          <span class="mono-pill">{{ row.functionId }}</span>
        </template>
      </el-table-column>
      <el-table-column label="触发数值" prop="dataValue" width="110" align="center">
        <template #default="{ row }">
          <strong :class="Number(row.alertLevel) >= 2 ? 'text-danger' : 'text-warn'">{{ row.dataValue }}</strong>
        </template>
      </el-table-column>
      <el-table-column label="告警触发详情" prop="alertReason" min-width="290" show-overflow-tooltip />
      <el-table-column label="触发时间" prop="createTime" width="165" align="center" />
      <el-table-column label="状态" width="95" align="center">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">
            {{ row.status === 1 ? '已处理' : '待处理' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="处置人" prop="processorName" width="100" align="center">
        <template #default="{ row }">{{ row.processorName || '--' }}</template>
      </el-table-column>
      <el-table-column label="处置记录" prop="processingResult" min-width="160" show-overflow-tooltip>
        <template #default="{ row }">{{ row.processingResult || '--' }}</template>
      </el-table-column>
      <el-table-column label="操作" fixed="right" width="90" align="center">
        <template #default="{ row }">
          <el-button
            v-if="row.status === 0"
            link
            type="primary"
            @click="openHandleDialog(row)"
          >
            处置
          </el-button>
          <span v-else class="handled-text">已完成</span>
        </template>
      </el-table-column>
    </el-table>

    <pagination
      v-show="total > 0"
      :total="total"
      v-model:page="queryParams.pageNum"
      v-model:limit="queryParams.pageSize"
      @pagination="getList"
    />

    <!-- 告警处置弹窗 -->
    <el-dialog v-model="handleDialogOpen" title="环境告警闭环处置" width="480px" append-to-body>
      <el-form label-width="92px">
        <el-form-item label="目标设备">{{ currentRow.deviceName }} ({{ currentRow.deviceDescription || '--' }})</el-form-item>
        <el-form-item label="告警原因">{{ currentRow.alertReason }}</el-form-item>
        <el-form-item label="处置措施" required>
          <el-input
            v-model="handleRemark"
            type="textarea"
            :rows="3"
            placeholder="例如：已通知楼管开启新风排风并检查传感器点位"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleDialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="handleSubmitting" @click="submitHandle">确认完成处置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="AlertData">
import { getCurrentInstance, onMounted, reactive, ref } from 'vue';
import { listAlertData, handleAlertRule } from '@/api/nursing/alertData';
import { checkOfflineDevices } from '@/api/nursing/alertRule';

const { proxy } = getCurrentInstance();

const loading = ref(false);
const offlineLoading = ref(false);
const handleDialogOpen = ref(false);
const handleSubmitting = ref(false);
const alertDataList = ref([]);
const total = ref(0);
const currentRow = ref({});
const handleRemark = ref('');

const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  deviceName: undefined,
  alertLevel: undefined,
  status: undefined
});

const getList = async () => {
  loading.value = true;
  try {
    const res = await listAlertData(queryParams);
    alertDataList.value = res.rows || [];
    total.value = res.total || 0;
  } finally {
    loading.value = false;
  }
};

const handleQuery = () => {
  queryParams.pageNum = 1;
  getList();
};

const resetQuery = () => {
  queryParams.deviceName = undefined;
  queryParams.alertLevel = undefined;
  queryParams.status = undefined;
  handleQuery();
};

const openHandleDialog = (row) => {
  currentRow.value = row;
  handleRemark.value = '已安排现场通风与设备核查，环境指标恢复正常';
  handleDialogOpen.value = true;
};

const submitHandle = async () => {
  if (!handleRemark.value || !handleRemark.value.trim()) {
    proxy.$modal.msgWarning('请填写处置措施');
    return;
  }
  handleSubmitting.value = true;
  try {
    await handleAlertRule({
      id: currentRow.value.id,
      processingResult: handleRemark.value.trim()
    });
    proxy.$modal.msgSuccess('告警处置成功');
    handleDialogOpen.value = false;
    getList();
  } finally {
    handleSubmitting.value = false;
  }
};

const handleCheckOffline = async () => {
  offlineLoading.value = true;
  try {
    const res = await checkOfflineDevices(60);
    const data = res.data || {};
    proxy.$modal.msgSuccess(`离线巡检完成：新判定离线 ${data.newlyOfflineCount || 0} 台`);
    getList();
  } finally {
    offlineLoading.value = false;
  }
};

onMounted(() => {
  getList();
});
</script>

<style lang="scss" scoped>
.env-alert-data-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.alert-header-card {
  background: linear-gradient(125deg, #0b262c 0%, #103b43 100%);
  color: #f0fdfa;
  border-radius: 12px;
  padding: 18px 22px;
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 12px;

  h2 {
    margin: 0 0 6px;
    font-size: 18px;
  }

  p {
    margin: 0;
    font-size: 13px;
    color: #cbd5e1;
  }
}

.header-actions {
  display: flex;
  gap: 8px;
}

.filter-panel {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 10px;
  padding: 14px 16px 2px;
}

.mono-pill {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  background: #f1f5f9;
  padding: 2px 8px;
  border-radius: 6px;
}

.text-warn {
  color: #d97706;
  font-family: 'JetBrains Mono', Consolas, monospace;
}

.text-danger {
  color: #dc2626;
  font-family: 'JetBrains Mono', Consolas, monospace;
}

.handled-text {
  color: #94a3b8;
  font-size: 12px;
}
</style>
