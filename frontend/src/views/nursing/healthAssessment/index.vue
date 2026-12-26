<template>
  <div class="app-container env-ai-page">
    <!-- 顶部控制台：生成 24h AI 诊断 + 移动端预览入口 -->
    <section class="ai-hero-card">
      <div class="hero-copy">
        <div class="hero-badges">
          <span class="badge-chip">GB/T 18883—2022 专家基准</span>
          <span class="badge-chip">8s 超时熔断 + 规则引擎无缝降级</span>
          <span class="badge-chip">免微信 AppID 移动端联调就绪</span>
        </div>
        <h2>AI 24 小时室内环境诊断与移动端联调中心</h2>
        <p>
          聚合 Redis 实时快照、近 24h 传感器历史采样与云端双级告警流水，支持 OpenAI 兼容大模型（DeepSeek / 通义千问）与本地确定性规则引擎双通道诊断。
        </p>
      </div>

      <div class="hero-actions">
        <el-button type="info" plain icon="Iphone" @click="openMobilePreview">
          打开移动端 / 小程序仿真预览
        </el-button>
      </div>
    </section>

    <!-- 一键生成诊断工具条 -->
    <section class="diagnose-panel">
      <div class="diagnose-form">
        <div class="field-item">
          <label>监测点位终端</label>
          <el-select v-model="diagnoseForm.iotId" placeholder="请选择监测终端" style="width: 260px">
            <el-option
              v-for="dev in deviceList"
              :key="dev.iotId"
              :label="`${dev.deviceDescription || dev.deviceName} (${dev.iotId})`"
              :value="dev.iotId"
            />
          </el-select>
        </div>

        <div class="field-item">
          <label>分析时间窗</label>
          <el-select v-model="diagnoseForm.hours" style="width: 130px">
            <el-option label="近 24 小时" :value="24" />
            <el-option label="近 72 小时" :value="72" />
            <el-option label="近 7 天 (168h)" :value="168" />
          </el-select>
        </div>

        <div class="field-item switch-item">
          <el-switch
            v-model="diagnoseForm.forceFallback"
            active-text="演示降级模式（跳过外网大模型）"
            inactive-text="优先大模型（超时自动降级）"
          />
        </div>

        <el-button type="primary" icon="MagicStick" :loading="diagnosing" @click="handleDiagnose">
          一键生成 AI 环境诊断报告
        </el-button>
      </div>
    </section>

    <!-- 检索栏 -->
    <el-form :model="queryParams" :inline="true" class="filter-bar">
      <el-form-item label="监测点位">
        <el-input
          v-model="queryParams.elderName"
          placeholder="如 A302 / B204"
          clearable
          style="width: 180px"
          @keyup.enter="handleQuery"
        />
      </el-form-item>
      <el-form-item label="设备 ID">
        <el-input
          v-model="queryParams.idCard"
          placeholder="如 onenet-b204-002"
          clearable
          style="width: 190px"
          @keyup.enter="handleQuery"
        />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="RefreshLeft" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <!-- 历史诊断报告列表 -->
    <el-table v-loading="loading" :data="assessmentList" border stripe>
      <el-table-column label="编号" prop="id" width="70" align="center" />
      <el-table-column label="监测点位与终端" prop="elderName" min-width="210" show-overflow-tooltip />
      <el-table-column label="设备 ID" prop="idCard" min-width="150" />
      <el-table-column label="IAQ 评分" width="145" align="center">
        <template #default="{ row }">
          <div class="score-cell">
            <span class="mono-num score-val">{{ row.healthScore }}</span>
            <el-progress
              :percentage="Number(row.healthScore) || 0"
              :show-text="false"
              :stroke-width="6"
              :color="scoreColor(row.healthScore)"
              style="width: 66px"
            />
          </div>
        </template>
      </el-table-column>
      <el-table-column label="风险分级" prop="riskLevel" width="110" align="center">
        <template #default="{ row }">
          <el-tag :type="riskTagType(row.riskLevel)" effect="light">{{ row.riskLevel || '--' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="诊断引擎" prop="physicalExamInstitution" min-width="180" show-overflow-tooltip>
        <template #default="{ row }">
          <el-tag :type="row.remark === 'LLM' ? 'success' : 'info'" size="small">
            {{ row.physicalExamInstitution || 'GB/T 18883 规则降级引擎' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="治理建议" prop="nursingLevelName" width="150" align="center" />
      <el-table-column label="分析周期" prop="totalCheckDate" width="100" align="center" />
      <el-table-column label="诊断时间" prop="assessmentTime" width="165" align="center" />
      <el-table-column label="操作" fixed="right" width="140" align="center">
        <template #default="{ row }">
          <el-button link type="primary" icon="ZoomIn" @click="goDetail(row)">诊断详情</el-button>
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

    <!-- 移动端 / 小程序免微信联调仿真抽屉 -->
    <el-drawer
      v-model="mobileDrawerOpen"
      title="移动端 / 小程序仿真联调视图（免微信 AppID 演示模式）"
      size="450px"
    >
      <div class="phone-shell">
        <div class="phone-notch">
          <span>智境云测 · 移动巡检端</span>
          <span class="mock-pill">{{ memberSession.token ? 'JWT 已签发' : '未登录' }}</span>
        </div>

        <!-- 模拟登录卡 -->
        <div class="phone-auth-card">
          <div v-if="!memberSession.token" class="auth-row">
            <div>
              <div class="auth-title">免微信一键登录联调</div>
              <div class="auth-desc">调用 POST /member/user/login 签发真实 JWT</div>
            </div>
            <el-button type="primary" size="small" :loading="memberLoading" @click="handleMockLogin">
              一键体验登录
            </el-button>
          </div>
          <div v-else class="auth-row">
            <div>
              <div class="auth-title">已登录：{{ memberSession.nickName }}</div>
              <div class="auth-desc mono-num">Token: {{ memberSession.token.slice(0, 22) }}...</div>
            </div>
            <el-button size="small" icon="Refresh" @click="refreshMobileData">刷新</el-button>
          </div>
        </div>

        <!-- 移动端 Tab 切换 -->
        <div class="phone-tabs">
          <button
            v-for="t in [
              { key: 'devices', label: '实时监测' },
              { key: 'alerts', label: '预警消息' },
              { key: 'ai', label: 'AI 报告' }
            ]"
            :key="t.key"
            type="button"
            class="p-tab"
            :class="{ active: mobileTab === t.key }"
            @click="switchMobileTab(t.key)"
          >
            {{ t.label }}
          </button>
        </div>

        <!-- Tab 1: 实时监测卡片 -->
        <div v-if="mobileTab === 'devices'" class="phone-body">
          <div v-for="card in memberDevices" :key="card.iotId" class="m-card">
            <div class="m-card-head">
              <div>
                <div class="m-title">{{ card.location || card.deviceName }}</div>
                <div class="m-sub">{{ card.iotId }} · {{ card.alarmTime }}</div>
              </div>
              <el-tag :type="card.envStatus === 'alarm' ? 'danger' : card.envStatus === 'warn' ? 'warning' : 'success'" size="small">
                IAQ {{ card.iaqScore }}
              </el-tag>
            </div>
            <div class="m-metrics-grid">
              <span>温度 <b>{{ card.values?.temp ?? '--' }}℃</b></span>
              <span>湿度 <b>{{ card.values?.humi ?? '--' }}%</b></span>
              <span>PM2.5 <b>{{ card.values?.pm25 ?? '--' }}</b></span>
              <span>甲醛 <b>{{ card.values?.hcho ?? '--' }}</b></span>
              <span>CO₂ <b>{{ card.values?.co2 ?? '--' }}</b></span>
              <span>噪声 <b>{{ card.values?.noise ?? '--' }}dB</b></span>
            </div>
          </div>
        </div>

        <!-- Tab 2: 预警消息 -->
        <div v-if="mobileTab === 'alerts'" class="phone-body">
          <el-empty v-if="memberAlerts.length === 0" description="暂无环境预警记录" />
          <div v-for="al in memberAlerts" :key="al.id" class="m-alert-item">
            <div class="m-alert-top">
              <el-tag :type="al.alertLevel >= 2 ? 'danger' : 'warning'" size="small">
                {{ al.type === 3 ? '离线告警' : al.alertLevel >= 2 ? '二级告警' : '一级预警' }}
              </el-tag>
              <span class="m-time">{{ al.createTime }}</span>
            </div>
            <div class="m-alert-reason">{{ al.alertReason }}</div>
          </div>
        </div>

        <!-- Tab 3: AI 报告 -->
        <div v-if="mobileTab === 'ai'" class="phone-body">
          <div class="m-ai-toolbar">
            <el-select v-model="mobileAiIotId" size="small" style="width: 180px" @change="loadMobileLatestAi">
              <el-option v-for="d in memberDevices" :key="d.iotId" :label="d.location || d.iotId" :value="d.iotId" />
            </el-select>
            <el-button type="primary" size="small" :loading="mobileAiLoading" @click="generateMobileAi">
              生成新诊断
            </el-button>
          </div>
          <div v-if="mobileLatestAi" class="m-ai-card">
            <div class="m-ai-score">
              <span class="big-score">{{ mobileLatestAi.healthScore }}</span>
              <div>
                <div>等级：<b>{{ mobileLatestAi.riskLevel }}</b></div>
                <div class="m-sub">{{ mobileLatestAi.physicalExamInstitution }}</div>
              </div>
            </div>
            <p class="m-ai-summary">{{ mobileLatestAi.reportSummary }}</p>
            <el-button type="primary" link @click="goDetail(mobileLatestAi)">在主界面打开雷达图详情 →</el-button>
          </div>
          <el-empty v-else description="该终端暂无诊断报告，点击右上角即可生成" />
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="HealthAssessment">
import { getCurrentInstance, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import {
  listHealthAssessment,
  diagnoseEnv,
  delHealthAssessment,
  memberDemoLogin,
  getMemberDevices,
  getMemberAlerts,
  getMemberLatestDiagnosis,
  generateMemberDiagnosis
} from '@/api/nursing/healthAssessment';
import { listDevice } from '@/api/nursing/device';

const { proxy } = getCurrentInstance();
const router = useRouter();

const loading = ref(false);
const diagnosing = ref(false);
const assessmentList = ref([]);
const deviceList = ref([]);
const total = ref(0);

const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  elderName: undefined,
  idCard: undefined
});

const diagnoseForm = reactive({
  iotId: '',
  hours: 24,
  forceFallback: false
});

// 移动端联调预览状态
const mobileDrawerOpen = ref(false);
const mobileTab = ref('devices');
const memberLoading = ref(false);
const memberSession = reactive({ token: '', nickName: '' });
const memberDevices = ref([]);
const memberAlerts = ref([]);
const mobileAiIotId = ref('');
const mobileAiLoading = ref(false);
const mobileLatestAi = ref(null);

const getList = async () => {
  loading.value = true;
  try {
    const res = await listHealthAssessment(queryParams);
    assessmentList.value = res.rows || [];
    total.value = res.total || 0;
  } finally {
    loading.value = false;
  }
};

const loadDevices = async () => {
  const res = await listDevice({ pageNum: 1, pageSize: 100 });
  deviceList.value = res.rows || [];
  if (!diagnoseForm.iotId && deviceList.value.length > 0) {
    diagnoseForm.iotId = deviceList.value[0].iotId;
  }
};

const handleDiagnose = async () => {
  if (!diagnoseForm.iotId) {
    proxy.$modal.msgWarning('请先选择需要诊断的监测终端');
    return;
  }
  diagnosing.value = true;
  try {
    const res = await diagnoseEnv({ ...diagnoseForm });
    const created = res.data;
    proxy.$modal.msgSuccess(`诊断完成（IAQ ${created?.healthScore ?? '--'} 分），已生成报告`);
    getList();
  } finally {
    diagnosing.value = false;
  }
};

const handleQuery = () => {
  queryParams.pageNum = 1;
  getList();
};

const resetQuery = () => {
  queryParams.elderName = undefined;
  queryParams.idCard = undefined;
  handleQuery();
};

const goDetail = (row) => {
  mobileDrawerOpen.value = false;
  router.push({
    path: '/intelligence/healthDetails',
    query: { id: row.id }
  });
};

const handleDelete = async (row) => {
  await proxy.$modal.confirm(`确认删除监测点位「${row.elderName}」的诊断报告 #${row.id}？`);
  await delHealthAssessment(row.id);
  proxy.$modal.msgSuccess('删除成功');
  getList();
};

const scoreColor = (score) => {
  const n = Number(score) || 0;
  if (n >= 85) return '#10B981';
  if (n >= 70) return '#F59E0B';
  return '#EF4444';
};

const riskTagType = (risk) => {
  if (risk === '优' || risk === '良') return 'success';
  if (risk === '轻度风险') return 'warning';
  return 'danger';
};

const openMobilePreview = async () => {
  mobileDrawerOpen.value = true;
  if (!memberSession.token) {
    await handleMockLogin();
  } else {
    await refreshMobileData();
  }
};

const handleMockLogin = async () => {
  memberLoading.value = true;
  try {
    const res = await memberDemoLogin({
      code: 'mock_demo_01',
      phone: '13800138000',
      nickName: '智境移动端体验官'
    });
    const data = res.data || {};
    memberSession.token = data.token || '';
    memberSession.nickName = data.nickName || '智境移动端体验官';
    proxy.$modal.msgSuccess('免微信体验登录成功，JWT 已签发');
    await refreshMobileData();
  } finally {
    memberLoading.value = false;
  }
};

const refreshMobileData = async () => {
  if (!memberSession.token) return;
  const [devRes, alertRes] = await Promise.all([
    getMemberDevices(memberSession.token),
    getMemberAlerts({ limit: 15 }, memberSession.token)
  ]);
  memberDevices.value = devRes.data || [];
  memberAlerts.value = alertRes.data || [];
  if (!mobileAiIotId.value && memberDevices.value.length > 0) {
    mobileAiIotId.value = memberDevices.value[0].iotId;
  }
  if (mobileTab.value === 'ai' && mobileAiIotId.value) {
    await loadMobileLatestAi();
  }
};

const switchMobileTab = async (key) => {
  mobileTab.value = key;
  if (key === 'ai' && mobileAiIotId.value) {
    await loadMobileLatestAi();
  }
};

const loadMobileLatestAi = async () => {
  if (!mobileAiIotId.value || !memberSession.token) return;
  const res = await getMemberLatestDiagnosis(mobileAiIotId.value, memberSession.token);
  mobileLatestAi.value = res.data || null;
};

const generateMobileAi = async () => {
  if (!mobileAiIotId.value || !memberSession.token) return;
  mobileAiLoading.value = true;
  try {
    const res = await generateMemberDiagnosis({ iotId: mobileAiIotId.value, hours: 24 }, memberSession.token);
    mobileLatestAi.value = res.data || null;
    proxy.$modal.msgSuccess('移动端已生成最新 AI 报告');
    getList();
  } finally {
    mobileAiLoading.value = false;
  }
};

onMounted(() => {
  loadDevices();
  getList();
});
</script>

<style lang="scss" scoped>
.env-ai-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ai-hero-card {
  background: linear-gradient(125deg, #092025 0%, #0f363e 65%, #124852 100%);
  color: #f0fdfa;
  border-radius: 12px;
  padding: 20px 24px;
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 16px;

  h2 {
    margin: 6px 0;
    font-size: 19px;
  }

  p {
    margin: 0;
    font-size: 13px;
    color: #cbd5e1;
    max-width: 760px;
  }
}

.hero-badges {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.badge-chip {
  font-size: 11px;
  padding: 2px 10px;
  border-radius: 999px;
  background: rgba(45, 212, 191, 0.16);
  color: #5eead4;
  border: 1px solid rgba(45, 212, 191, 0.35);
}

.diagnose-panel {
  background: #ffffff;
  border: 1px solid #d5e6e8;
  border-radius: 10px;
  padding: 16px 20px;
}

.diagnose-form {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16px;
}

.field-item {
  display: flex;
  align-items: center;
  gap: 8px;

  label {
    font-size: 13px;
    font-weight: 600;
    color: #334155;
  }
}

.filter-bar {
  background: #ffffff;
  padding: 14px 16px 2px;
  border-radius: 10px;
  border: 1px solid #e2ecee;
}

.score-cell {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

.score-val {
  font-weight: 700;
  color: #0f172a;
}

.mono-num {
  font-family: 'JetBrains Mono', Consolas, monospace;
}

/* 390px 手机端预览壳 */
.phone-shell {
  width: 390px;
  margin: 0 auto;
  border: 6px solid #0f2a2e;
  border-radius: 26px;
  background: #f4f8f9;
  overflow: hidden;
  box-shadow: 0 14px 36px rgba(15, 42, 46, 0.16);
}

.phone-notch {
  background: #0f2a2e;
  color: #f0fdfa;
  padding: 12px 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 13px;
  font-weight: 600;
}

.mock-pill {
  font-size: 11px;
  background: rgba(45, 212, 191, 0.22);
  color: #5eead4;
  padding: 2px 8px;
  border-radius: 999px;
}

.phone-auth-card {
  margin: 12px;
  padding: 12px;
  background: #ffffff;
  border-radius: 12px;
  border: 1px solid #e2ecee;
}

.auth-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.auth-title {
  font-size: 13px;
  font-weight: 700;
  color: #0f172a;
}

.auth-desc {
  font-size: 11px;
  color: #64748b;
  margin-top: 2px;
}

.phone-tabs {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  padding: 0 12px 10px;
}

.p-tab {
  appearance: none;
  border: 1px solid #dce7e9;
  background: #ffffff;
  border-radius: 8px;
  padding: 7px 0;
  font-size: 12px;
  font-weight: 600;
  color: #475569;
  cursor: pointer;

  &.active {
    background: #0d9488;
    border-color: #0d9488;
    color: #ffffff;
  }
}

.phone-body {
  padding: 0 12px 14px;
  max-height: 520px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.m-card,
.m-alert-item,
.m-ai-card {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 12px;
}

.m-card-head,
.m-alert-top,
.m-ai-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.m-title {
  font-size: 13px;
  font-weight: 700;
  color: #0f172a;
}

.m-sub,
.m-time {
  font-size: 11px;
  color: #64748b;
}

.m-metrics-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  margin-top: 10px;
  font-size: 11px;
  color: #475569;

  b {
    color: #0f172a;
  }
}

.m-alert-reason {
  margin-top: 6px;
  font-size: 12px;
  color: #334155;
  line-height: 1.45;
}

.m-ai-score {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
}

.big-score {
  font-size: 32px;
  font-weight: 800;
  color: #0d9488;
  font-family: 'JetBrains Mono', Consolas, monospace;
}

.m-ai-summary {
  margin: 0 0 8px;
  font-size: 12px;
  line-height: 1.55;
  color: #334155;
}
</style>
