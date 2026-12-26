<template>
  <div class="app-container env-alert-rule-page">
    <!-- 顶部说明条 -->
    <div class="rule-banner">
      <div>
        <h2>GB/T 18883—2022 双级阈值预警规则引擎</h2>
        <p>
          支持温度、湿度、PM2.5、甲醛、CO₂ 与噪声 6 类参数；基于 Redis ZSet 10s 滑动时间窗拦截瞬时毛刺，一级预警与二级告警独立沉默期支持升级穿透。
        </p>
      </div>
      <div class="banner-actions">
        <el-button icon="Refresh" :loading="offlineLoading" @click="handleCheckOffline">
          立即执行 60s 离线巡检
        </el-button>
        <el-button type="primary" plain icon="Bell" :loading="filterLoading" @click="handleTriggerFilter">
          快照全量评估
        </el-button>
        <el-button type="primary" icon="Plus" @click="handleAdd">新增预警规则</el-button>
      </div>
    </div>

    <!-- 检索栏 -->
    <el-form :model="queryParams" :inline="true" class="filter-bar">
      <el-form-item label="规则名称">
        <el-input
          v-model="queryParams.alertRuleName"
          placeholder="如 CO2 / 甲醛"
          clearable
          style="width: 180px"
          @keyup.enter="handleQuery"
        />
      </el-form-item>
      <el-form-item label="监测参数">
        <el-select v-model="queryParams.functionId" placeholder="全部参数" clearable style="width: 170px">
          <el-option v-for="s in SENSOR_OPTIONS" :key="s.value" :label="s.label" :value="s.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="预警级别">
        <el-select v-model="queryParams.alertLevel" placeholder="全部级别" clearable style="width: 130px">
          <el-option label="一级预警 (关注)" :value="1" />
          <el-option label="二级告警 (严重)" :value="2" />
        </el-select>
      </el-form-item>
      <el-form-item label="启用状态">
        <el-select v-model="queryParams.status" placeholder="全部" clearable style="width: 110px">
          <el-option label="已启用" :value="1" />
          <el-option label="已禁用" :value="0" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">查询</el-button>
        <el-button icon="RefreshLeft" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <!-- 规则列表 -->
    <el-table v-loading="loading" :data="alertRuleList" border stripe>
      <el-table-column label="规则名称" prop="alertRuleName" min-width="160" show-overflow-tooltip />
      <el-table-column label="传感器参数" prop="functionName" min-width="150">
        <template #default="{ row }">
          <span class="func-chip">{{ row.functionName || row.functionId }}</span>
        </template>
      </el-table-column>
      <el-table-column label="预警级别" prop="alertLevel" width="115" align="center">
        <template #default="{ row }">
          <el-tag :type="Number(row.alertLevel) >= 2 ? 'danger' : 'warning'" effect="light">
            {{ Number(row.alertLevel) >= 2 ? '二级告警' : '一级预警' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="越限表达式" width="130" align="center">
        <template #default="{ row }">
          <span class="mono-expr">{{ row.functionId }} {{ row.operator }} {{ row.value }}</span>
        </template>
      </el-table-column>
      <el-table-column label="防误报滑动窗" width="165" align="center">
        <template #default="{ row }">
          <span>{{ row.windowSeconds || 10 }}s 窗内连续 ≥ {{ row.duration || 2 }} 次</span>
        </template>
      </el-table-column>
      <el-table-column label="沉默期" width="95" align="center">
        <template #default="{ row }">{{ row.alertSilentPeriod || 5 }} 分钟</template>
      </el-table-column>
      <el-table-column label="适用范围" prop="deviceName" min-width="140" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.iotId === '-1'" size="small" type="info">全部终端</el-tag>
          <span v-else>{{ row.deviceName || row.iotId }}</span>
        </template>
      </el-table-column>
      <el-table-column label="生效时段" prop="alertEffectivePeriod" width="155" align="center" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-switch
            :model-value="row.status === 1"
            active-color="#0d9488"
            @change="(val) => handleToggleStatus(row, val)"
          />
        </template>
      </el-table-column>
      <el-table-column label="操作" fixed="right" width="135" align="center">
        <template #default="{ row }">
          <el-button link type="primary" icon="Edit" @click="handleUpdate(row)">编辑</el-button>
          <el-button link type="danger" icon="Delete" @click="handleDelete(row)">删除</el-button>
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

    <!-- 新增 / 编辑规则弹窗 -->
    <el-dialog v-model="dialogOpen" :title="dialogTitle" width="580px" append-to-body>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="规则名称" prop="alertRuleName">
          <el-input v-model="form.alertRuleName" placeholder="如 CO2严重缺氧二级告警" maxlength="40" />
        </el-form-item>
        <el-row :gutter="14">
          <el-col :span="12">
            <el-form-item label="监测参数" prop="functionId">
              <el-select v-model="form.functionId" placeholder="选择参数" style="width: 100%" @change="handleSensorChange">
                <el-option v-for="s in SENSOR_OPTIONS" :key="s.value" :label="s.label" :value="s.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="预警级别" prop="alertLevel">
              <el-radio-group v-model="form.alertLevel">
                <el-radio :value="1">一级预警</el-radio>
                <el-radio :value="2">二级告警</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="14">
          <el-col :span="12">
            <el-form-item label="比较运算符" prop="operator">
              <el-select v-model="form.operator" style="width: 100%">
                <el-option label="大于 (>)" value=">" />
                <el-option label="大于等于 (>=)" value=">=" />
                <el-option label="小于 (<)" value="<" />
                <el-option label="小于等于 (<=)" value="<=" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="判定阈值" prop="value">
              <el-input-number v-model="form.value" :precision="3" :step="1" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="14">
          <el-col :span="12">
            <el-form-item label="滑动窗(秒)" prop="windowSeconds">
              <el-input-number v-model="form.windowSeconds" :min="5" :max="300" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="连续越限次数" prop="duration">
              <el-input-number v-model="form.duration" :min="1" :max="20" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="14">
          <el-col :span="12">
            <el-form-item label="沉默期(分钟)" prop="alertSilentPeriod">
              <el-input-number v-model="form.alertSilentPeriod" :min="1" :max="1440" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="生效时段" prop="alertEffectivePeriod">
              <el-input v-model="form.alertEffectivePeriod" placeholder="00:00:00~23:59:59" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="适用设备" prop="iotId">
          <el-select v-model="form.iotId" placeholder="全部终端或指定设备" style="width: 100%" @change="handleDeviceChange">
            <el-option label="全部环境监测终端（通用规则）" value="-1" />
            <el-option
              v-for="d in deviceOptions"
              :key="d.iotId"
              :label="`${d.deviceName} (${d.iotId})`"
              :value="d.iotId"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存规则</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="AlertRule">
import { getCurrentInstance, onMounted, reactive, ref } from 'vue';
import {
  listAlertRule,
  getAlertRule,
  addAlertRule,
  updateAlertRule,
  delAlertRule,
  checkOfflineDevices,
  triggerAlertFilter
} from '@/api/nursing/alertRule';
import { listDevice } from '@/api/nursing/device';

const { proxy } = getCurrentInstance();

const SENSOR_OPTIONS = [
  { value: 'temp', label: '环境温度 (℃)' },
  { value: 'humi', label: '相对湿度 (%RH)' },
  { value: 'pm25', label: '细颗粒物 PM2.5 (μg/m³)' },
  { value: 'hcho', label: '甲醛 HCHO (mg/m³)' },
  { value: 'co2', label: '二氧化碳 CO2 (ppm)' },
  { value: 'noise', label: '环境噪声 (dB(A))' }
];

const loading = ref(false);
const offlineLoading = ref(false);
const filterLoading = ref(false);
const submitting = ref(false);
const dialogOpen = ref(false);
const dialogTitle = ref('新增双级预警规则');
const alertRuleList = ref([]);
const deviceOptions = ref([]);
const total = ref(0);
const formRef = ref(null);

const queryParams = reactive({
  pageNum: 1,
  pageSize: 20,
  alertRuleName: undefined,
  functionId: undefined,
  alertLevel: undefined,
  status: undefined
});

const form = reactive({
  id: undefined,
  alertRuleName: '',
  productKey: 'ALL',
  productName: '全部环境监测终端',
  moduleId: 'env',
  moduleName: '6类室内环境传感器',
  functionId: 'co2',
  functionName: '二氧化碳 CO2 (ppm)',
  iotId: '-1',
  deviceName: '全部设备',
  alertDataType: 1,
  alertLevel: 1,
  operator: '>',
  value: 1000,
  duration: 2,
  windowSeconds: 10,
  alertEffectivePeriod: '00:00:00~23:59:59',
  alertSilentPeriod: 10,
  status: 1
});

const rules = {
  alertRuleName: [{ required: true, message: '请输入规则名称', trigger: 'blur' }],
  functionId: [{ required: true, message: '请选择监测参数', trigger: 'change' }],
  operator: [{ required: true, message: '请选择比较运算符', trigger: 'change' }],
  value: [{ required: true, message: '请输入判定阈值', trigger: 'blur' }]
};

const getList = async () => {
  loading.value = true;
  try {
    const res = await listAlertRule(queryParams);
    alertRuleList.value = res.rows || [];
    total.value = res.total || 0;
  } finally {
    loading.value = false;
  }
};

const loadDevices = async () => {
  try {
    const res = await listDevice({ pageNum: 1, pageSize: 100 });
    deviceOptions.value = res.rows || [];
  } catch (e) {
    deviceOptions.value = [];
  }
};

const handleQuery = () => {
  queryParams.pageNum = 1;
  getList();
};

const resetQuery = () => {
  queryParams.alertRuleName = undefined;
  queryParams.functionId = undefined;
  queryParams.alertLevel = undefined;
  queryParams.status = undefined;
  handleQuery();
};

const resetForm = () => {
  Object.assign(form, {
    id: undefined,
    alertRuleName: '',
    productKey: 'ALL',
    productName: '全部环境监测终端',
    moduleId: 'env',
    moduleName: '6类室内环境传感器',
    functionId: 'co2',
    functionName: '二氧化碳 CO2 (ppm)',
    iotId: '-1',
    deviceName: '全部设备',
    alertDataType: 1,
    alertLevel: 1,
    operator: '>',
    value: 1000,
    duration: 2,
    windowSeconds: 10,
    alertEffectivePeriod: '00:00:00~23:59:59',
    alertSilentPeriod: 10,
    status: 1
  });
};

const handleSensorChange = (val) => {
  const hit = SENSOR_OPTIONS.find((item) => item.value === val);
  if (hit) form.functionName = hit.label;
};

const handleDeviceChange = (iotId) => {
  if (iotId === '-1') {
    form.productKey = 'ALL';
    form.productName = '全部环境监测终端';
    form.deviceName = '全部设备';
  } else {
    const dev = deviceOptions.value.find((d) => d.iotId === iotId);
    if (dev) {
      form.productKey = dev.productKey || 'ALL';
      form.productName = dev.productName || '全部环境监测终端';
      form.deviceName = dev.deviceName;
    }
  }
};

const handleAdd = () => {
  resetForm();
  dialogTitle.value = '新增双级预警规则';
  dialogOpen.value = true;
};

const handleUpdate = async (row) => {
  resetForm();
  const res = await getAlertRule(row.id);
  Object.assign(form, res.data || row);
  dialogTitle.value = '编辑预警规则';
  dialogOpen.value = true;
};

const submitForm = async () => {
  await formRef.value.validate();
  submitting.value = true;
  try {
    if (form.id) {
      await updateAlertRule({ ...form });
      proxy.$modal.msgSuccess('规则修改成功');
    } else {
      await addAlertRule({ ...form });
      proxy.$modal.msgSuccess('规则新增成功');
    }
    dialogOpen.value = false;
    getList();
  } finally {
    submitting.value = false;
  }
};

const handleToggleStatus = async (row, enabled) => {
  const target = enabled ? 1 : 0;
  await updateAlertRule({ id: row.id, status: target });
  row.status = target;
  proxy.$modal.msgSuccess(enabled ? '规则已启用' : '规则已禁用');
};

const handleDelete = async (row) => {
  await proxy.$modal.confirm(`确认删除预警规则「${row.alertRuleName}」？`);
  await delAlertRule(row.id);
  proxy.$modal.msgSuccess('删除成功');
  getList();
};

const handleCheckOffline = async () => {
  offlineLoading.value = true;
  try {
    const res = await checkOfflineDevices(60);
    const data = res.data || {};
    proxy.$modal.msgSuccess(`离线巡检完成：在线检测 ${data.checkedOnlineCount || 0} 台，新判定离线 ${data.newlyOfflineCount || 0} 台`);
  } finally {
    offlineLoading.value = false;
  }
};

const handleTriggerFilter = async () => {
  filterLoading.value = true;
  try {
    await triggerAlertFilter();
    proxy.$modal.msgSuccess('已完成全量 Redis 快照预警评估');
  } finally {
    filterLoading.value = false;
  }
};

onMounted(() => {
  loadDevices();
  getList();
});
</script>

<style lang="scss" scoped>
.env-alert-rule-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.rule-banner {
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

.banner-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.filter-bar {
  background: #ffffff;
  padding: 14px 16px 2px;
  border-radius: 10px;
  border: 1px solid #e2ecee;
}

.func-chip {
  font-weight: 500;
  color: #0f172a;
}

.mono-expr {
  font-family: 'JetBrains Mono', Consolas, monospace;
  font-size: 12px;
  background: #f1f5f9;
  color: #0f172a;
  padding: 2px 8px;
  border-radius: 6px;
}
</style>
