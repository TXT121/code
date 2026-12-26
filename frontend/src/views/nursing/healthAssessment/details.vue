<template>
  <div class="app-container env-ai-detail">
    <div class="top-bar">
      <el-button icon="ArrowLeft" @click="goBack">返回诊断列表</el-button>
      <span class="report-id">诊断报告编号 #{{ detail.id || '--' }}</span>
    </div>

    <!-- 顶部 IAQ 评分与引擎元信息 -->
    <section class="summary-grid" v-loading="loading">
      <article class="score-hero">
        <div class="hero-label">室内空气综合指数（IAQ）</div>
        <div class="hero-score-row">
          <span class="hero-score">{{ detail.healthScore || '--' }}</span>
          <span class="hero-unit">/ 100 分</span>
          <el-tag :type="riskTagType(detail.riskLevel)" size="large" effect="dark">
            {{ detail.riskLevel || '--' }}
          </el-tag>
        </div>
        <div class="hero-meta">
          <span>监测点位：<b>{{ detail.elderName || '--' }}</b></span>
          <span>设备 ID：<code>{{ detail.idCard || '--' }}</code></span>
          <span>分析窗口：{{ detail.totalCheckDate || '近 24 小时' }}</span>
          <span>评估时间：{{ detail.assessmentTime || '--' }}</span>
        </div>
        <div class="summary-box">
          {{ detail.reportSummary || '暂无诊断摘要' }}
        </div>
        <div class="engine-strip">
          <el-tag :type="metaExt.diagnosisSource === 'LLM' ? 'success' : 'info'">
            引擎：{{ detail.physicalExamInstitution || 'GB/T 18883 规则降级引擎' }}
          </el-tag>
          <span class="cost-pill">推理耗时 {{ metaExt.costMs ?? '--' }} ms</span>
          <span v-if="metaExt.fallbackReason" class="fallback-note">
            降级说明：{{ metaExt.fallbackReason }}
          </span>
        </div>
      </article>

      <!-- ECharts 6 维健康雷达图 -->
      <article class="radar-card">
        <div class="card-head">
          <h3>6 类环境参数健康评分雷达</h3>
          <span>{{ detail.nursingLevelName || '--' }}</span>
        </div>
        <div ref="radarChartRef" class="radar-box"></div>
      </article>
    </section>

    <!-- 逐项指标超标溯源与 GB/T 18883 对照表 -->
    <section class="panel-card">
      <div class="card-head">
        <h3>6 项环境指标与《室内空气质量标准》（GB/T 18883—2022）对照分析</h3>
        <span>近 {{ metaExt.hours || 24 }} 小时告警统计：一级 {{ metaExt.l1Count || 0 }} 次 · 二级 {{ metaExt.l2Count || 0 }} 次</span>
      </div>
      <el-table :data="abnormalItems" border stripe>
        <el-table-column label="监测指标" prop="functionName" min-width="150" />
        <el-table-column label="当前值" width="110" align="center">
          <template #default="{ row }">{{ row.currentValue }} {{ row.unit }}</template>
        </el-table-column>
        <el-table-column label="均值 / 峰值" width="145" align="center">
          <template #default="{ row }">{{ row.avgValue }} / {{ row.maxValue }}</template>
        </el-table-column>
        <el-table-column label="国标安全参考" prop="standardLimit" width="150" align="center" />
        <el-table-column label="单项评分" prop="score" width="95" align="center">
          <template #default="{ row }">
            <strong class="mono-num">{{ row.score }}</strong>
          </template>
        </el-table-column>
        <el-table-column label="状态判定" width="105" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'alarm' ? 'danger' : row.status === 'warn' ? 'warning' : 'success'">
              {{ row.statusText }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="诊断归因" prop="reason" min-width="230" />
        <el-table-column label="针对性处置建议" prop="advice" min-width="240" />
      </el-table>
    </section>

    <!-- 治理行动清单与国标依据 -->
    <section class="bottom-two">
      <article class="panel-card">
        <h3>分优先级环境治理建议</h3>
        <ul class="action-list">
          <li v-for="(item, idx) in actionPlan" :key="idx">
            <span class="step-idx">{{ idx + 1 }}</span>
            <span>{{ item }}</span>
          </li>
        </ul>
      </article>

      <article class="panel-card">
        <h3>标准限值参考条款（GB/T 18883—2022）</h3>
        <ul class="ref-list">
          <li v-for="(refText, idx) in gbReferences" :key="idx">{{ refText }}</li>
        </ul>
      </article>
    </section>
  </div>
</template>

<script setup name="HealthAssessmentDetails">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import * as echarts from 'echarts/core';
import { TooltipComponent } from 'echarts/components';
import { RadarChart } from 'echarts/charts';
import { CanvasRenderer } from 'echarts/renderers';
import { getHealthAssessment } from '@/api/nursing/healthAssessment';

echarts.use([TooltipComponent, RadarChart, CanvasRenderer]);

const route = useRoute();
const router = useRouter();
const loading = ref(false);
const detail = ref({});
const radarChartRef = ref(null);
let radarChart = null;

const safeJsonParse = (raw, fallback) => {
  if (!raw) return fallback;
  try {
    return typeof raw === 'string' ? JSON.parse(raw) : raw;
  } catch (e) {
    return fallback;
  }
};

const dimensionScores = computed(() => safeJsonParse(detail.value.systemScore, {}));
const abnormalItems = computed(() => safeJsonParse(detail.value.abnormalAnalysis, []));
const metaExt = computed(() => safeJsonParse(detail.value.diseaseRisk, {}));
const actionPlan = computed(() => metaExt.value.actionPlan || []);
const gbReferences = computed(() => metaExt.value.gbReferences || []);

const renderRadar = () => {
  if (!radarChartRef.value) return;
  if (!radarChart) {
    radarChart = echarts.init(radarChartRef.value);
  }
  const s = dimensionScores.value || {};
  radarChart.setOption({
    tooltip: {},
    radar: {
      indicator: [
        { name: '温度', max: 100 },
        { name: '湿度', max: 100 },
        { name: 'PM2.5', max: 100 },
        { name: '甲醛', max: 100 },
        { name: 'CO₂', max: 100 },
        { name: '噪声', max: 100 }
      ],
      radius: '66%',
      splitArea: { areaStyle: { color: ['#f8fbfb', '#ffffff'] } }
    },
    series: [
      {
        type: 'radar',
        data: [
          {
            value: [
              Number(s.temp ?? 85),
              Number(s.humi ?? 85),
              Number(s.pm25 ?? 85),
              Number(s.hcho ?? 85),
              Number(s.co2 ?? 85),
              Number(s.noise ?? 85)
            ],
            name: '六维环境健康分值',
            areaStyle: { color: 'rgba(13, 148, 136, 0.25)' },
            lineStyle: { color: '#0d9488', width: 2 },
            itemStyle: { color: '#0d9488' }
          }
        ]
      }
    ]
  });
};

const riskTagType = (risk) => {
  if (risk === '优' || risk === '良') return 'success';
  if (risk === '轻度风险') return 'warning';
  return 'danger';
};

const goBack = () => {
  router.push('/intelligence/healthAssessment');
};

const handleResize = () => {
  radarChart && radarChart.resize();
};

onMounted(async () => {
  const id = route.query.id;
  if (id) {
    loading.value = true;
    try {
      const res = await getHealthAssessment(id);
      detail.value = res.data || {};
    } finally {
      loading.value = false;
    }
  }
  await nextTick();
  renderRadar();
  window.addEventListener('resize', handleResize);
});

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize);
  radarChart && radarChart.dispose();
});
</script>

<style lang="scss" scoped>
.env-ai-detail {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.top-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.report-id {
  font-size: 13px;
  color: #64748b;
  font-family: 'JetBrains Mono', Consolas, monospace;
}

.summary-grid {
  display: grid;
  grid-template-columns: 1.45fr 1fr;
  gap: 14px;

  @media (max-width: 1024px) {
    grid-template-columns: 1fr;
  }
}

.score-hero,
.radar-card,
.panel-card {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 18px 20px;
}

.hero-label {
  font-size: 13px;
  color: #64748b;
  font-weight: 600;
}

.hero-score-row {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin: 8px 0 12px;
}

.hero-score {
  font-size: 42px;
  font-weight: 800;
  color: #0d9488;
  font-family: 'JetBrains Mono', Consolas, monospace;
  line-height: 1;
}

.hero-unit {
  font-size: 14px;
  color: #64748b;
}

.hero-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  font-size: 12px;
  color: #475569;
  margin-bottom: 12px;
}

.summary-box {
  background: #f4f9f9;
  border-left: 3px solid #0d9488;
  padding: 10px 14px;
  border-radius: 6px;
  font-size: 13px;
  line-height: 1.6;
  color: #0f172a;
  margin-bottom: 12px;
}

.engine-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: #64748b;
}

.cost-pill {
  font-family: 'JetBrains Mono', Consolas, monospace;
  background: #f1f5f9;
  padding: 2px 8px;
  border-radius: 6px;
}

.card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;

  h3 {
    margin: 0;
    font-size: 15px;
    color: #0f172a;
  }

  span {
    font-size: 12px;
    color: #64748b;
  }
}

.radar-box {
  width: 100%;
  height: 245px;
}

.bottom-two {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;

  @media (max-width: 960px) {
    grid-template-columns: 1fr;
  }
}

.action-list,
.ref-list {
  margin: 10px 0 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 13px;
  color: #334155;
}

.action-list li {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.step-idx {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #0d9488;
  color: #ffffff;
  font-size: 11px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.ref-list li {
  padding-left: 10px;
  border-left: 2px solid #cbd5e1;
}

.mono-num {
  font-family: 'JetBrains Mono', Consolas, monospace;
}
</style>
