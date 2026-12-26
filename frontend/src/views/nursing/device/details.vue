<template>
  <div class="app-container detail-page">
    <!-- 顶部设备摘要卡片 -->
    <section class="summary-card">
      <div class="summary-head">
        <div>
          <div class="title-line">
            <h2>{{ baseData.nickname || baseData.deviceName || '环境监测设备' }}</h2>
            <el-tag :type="baseData.status === 'ONLINE' ? 'success' : 'danger'" effect="light">
              {{ baseData.status === 'ONLINE' ? '在线' : baseData.status || '在线' }}
            </el-tag>
            <el-tag effect="plain">{{ baseData.protocol || 'MQTT' }} · {{ baseData.reportInterval || 5 }}s</el-tag>
          </div>
          <p class="sub-line">
            设备名称：<span class="mono">{{ baseData.deviceName }}</span> ·
            IoT ID：<span class="mono">{{ baseData.iotId }}</span> ·
            接入点位：{{ baseData.deviceDescription || '--' }}
          </p>
        </div>
        <el-button icon="Back" @click="goBack">返回设备台账</el-button>
      </div>

      <el-descriptions :column="3" border size="small">
        <el-descriptions-item label="OneNET 产品">{{ baseData.productName || '--' }}</el-descriptions-item>
        <el-descriptions-item label="ProductKey">
          <span class="mono">{{ baseData.productKey || '--' }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="鉴权 Token">
          <span class="mono">{{ baseData.authInfo || '--' }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="上行 MQTT Topic" :span="2">
          <code class="topic-code">$sys/{{ baseData.productKey }}/{{ baseData.deviceName }}/thing/property/post</code>
        </el-descriptions-item>
        <el-descriptions-item label="最后在线心跳">{{ baseData.lastOnlineTime || '--' }}</el-descriptions-item>
      </el-descriptions>
    </section>

    <!-- 多标签页：6类物模型状态 / 历史数据 -->
    <section class="tabs-card">
      <el-tabs v-model="activeTab">
        <el-tab-pane label="6类环境物模型与实时状态" name="status">
          <div class="tab-toolbar">
            <span class="hint">依据 GB/T 18883—2022 展示设备最近上报的 6 项指标及双级预警阈</span>
            <el-button type="primary" plain size="small" icon="Refresh" @click="loadPropertyStatus">刷新状态</el-button>
          </div>

          <div class="prop-grid">
            <article
              v-for="item in propertyStatusList"
              :key="item.functionId"
              class="prop-card"
              :class="'st-' + item.status"
            >
              <div class="prop-head">
                <div>
                  <div class="prop-name">{{ item.functionName }}</div>
                  <div class="prop-meta">{{ item.sensorChip }} · {{ item.interfaceType }} · {{ item.samplePeriod }}</div>
                </div>
                <el-tag :type="tagTypeByStatus(item.status)" size="small">
                  {{ labelByStatus(item.status) }}
                </el-tag>
              </div>
              <div class="prop-val">
                <span class="val-num">{{ item.value ?? '--' }}</span>
                <span class="val-unit">{{ item.unit }}</span>
              </div>
              <div class="prop-limits">
                <span>一级：{{ item.warnDesc }}</span>
                <span>二级：{{ item.alarmDesc }}</span>
              </div>
              <div class="prop-foot">
                <span>更新时间：{{ item.alarmTime || '--' }}</span>
              </div>
            </article>
          </div>

          <h4 class="section-sub">物模型协议定义（6 项标准属性）</h4>
          <el-table :data="thingModelList" border size="small">
            <el-table-column label="标识" prop="functionId" width="100" />
            <el-table-column label="参数名称" prop="functionName" width="130" />
            <el-table-column label="传感芯片" prop="sensorChip" width="120" />
            <el-table-column label="总线接口" prop="interfaceType" width="90" align="center" />
            <el-table-column label="采样周期" prop="samplePeriod" width="90" align="center" />
            <el-table-column label="量程与精度" prop="rangeText" min-width="180" />
            <el-table-column label="一级预警" prop="warnDesc" width="150" />
            <el-table-column label="二级告警" prop="alarmDesc" width="150" />
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="历史采集记录" name="history">
          <div class="tab-toolbar">
            <el-select
              v-model="historyQuery.functionId"
              placeholder="筛选传感器指标（全部）"
              clearable
              style="width: 220px"
              @change="loadHistory"
            >
              <el-option
                v-for="item in thingModelList"
                :key="item.functionId"
                :label="`${item.functionName} (${item.functionId})`"
                :value="item.functionId"
              />
            </el-select>
            <el-button type="primary" plain size="small" icon="Refresh" @click="loadHistory">刷新记录</el-button>
          </div>

          <el-table v-loading="historyLoading" :data="historyRows" border stripe>
            <el-table-column label="参数标识" prop="functionId" width="120" />
            <el-table-column label="采集数值" prop="dataValue" width="140">
              <template #default="{ row }">
                <strong class="mono">{{ row.dataValue }}</strong>
              </template>
            </el-table-column>
            <el-table-column label="接入位置" prop="accessLocation" min-width="180" />
            <el-table-column label="数据上报时间" prop="alarmTime" width="180" />
            <el-table-column label="入库时间" prop="createTime" width="180" />
          </el-table>

          <pagination
            v-show="historyTotal > 0"
            :total="historyTotal"
            v-model:page="historyQuery.pageNum"
            v-model:limit="historyQuery.pageSize"
            @pagination="loadHistory"
          />
        </el-tab-pane>
      </el-tabs>
    </section>
  </div>
</template>

<script setup name="DeviceDetails">
import { ref, reactive, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  getDevice,
  getPublishedList,
  getPropertyStatusList,
  getDataList
} from '@/api/nursing/device'

const route = useRoute()
const router = useRouter()

const iotId = ref(route.query.iotId || '')
const productKey = ref(route.query.productKey || '')
const activeTab = ref('status')

const baseData = ref({})
const propertyStatusList = ref([])
const thingModelList = ref([])

const historyLoading = ref(false)
const historyRows = ref([])
const historyTotal = ref(0)
const historyQuery = reactive({
  pageNum: 1,
  pageSize: 10,
  iotId: iotId.value,
  functionId: undefined
})

const labelByStatus = (s) => (s === 'alarm' ? '二级告警' : s === 'warn' ? '一级预警' : '正常')
const tagTypeByStatus = (s) => (s === 'alarm' ? 'danger' : s === 'warn' ? 'warning' : 'success')

const loadDetail = async () => {
  if (!iotId.value) return
  const res = await getDevice({ iotId: iotId.value, productKey: productKey.value })
  baseData.value = res.data || {}
}

const loadThingModel = async () => {
  const res = await getPublishedList({ productKey: productKey.value })
  thingModelList.value = res.data || []
}

const loadPropertyStatus = async () => {
  if (!iotId.value) return
  const res = await getPropertyStatusList({ iotId: iotId.value })
  propertyStatusList.value = res.data || []
}

const loadHistory = async () => {
  if (!iotId.value) return
  historyLoading.value = true
  try {
    historyQuery.iotId = iotId.value
    const res = await getDataList(historyQuery)
    historyRows.value = res.rows || []
    historyTotal.value = res.total || 0
  } finally {
    historyLoading.value = false
  }
}

const goBack = () => {
  router.push('/intelligence/device')
}

onMounted(async () => {
  await Promise.all([loadDetail(), loadThingModel(), loadPropertyStatus(), loadHistory()])
})
</script>

<style lang="scss" scoped>
.detail-page {
  background: #f2f6f7;
  min-height: calc(100vh - 84px);
}

.summary-card,
.tabs-card {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 18px 20px;
  margin-bottom: 16px;
}

.summary-head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 14px;

  .title-line {
    display: flex;
    align-items: center;
    gap: 10px;
    h2 {
      margin: 0;
      font-size: 18px;
      font-weight: 700;
      color: #0f172a;
    }
  }

  .sub-line {
    margin: 6px 0 0;
    font-size: 12px;
    color: #64748b;
  }
}

.mono {
  font-family: Consolas, Monaco, monospace;
}

.topic-code {
  font-size: 12px;
  color: #0f766e;
  background: #f0fdfa;
  padding: 2px 6px;
  border-radius: 4px;
}

.tab-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 14px;
  .hint {
    font-size: 12px;
    color: #64748b;
  }
}

.prop-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 20px;
}

.prop-card {
  border: 1px solid #e2ecee;
  border-radius: 10px;
  padding: 14px;
  background: #fbfdfe;

  &.st-warn {
    border-color: #fde68a;
    background: #fffdf5;
  }
  &.st-alarm {
    border-color: #fecaca;
    background: #fefafa;
  }
}

.prop-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 8px;
  .prop-name { font-size: 14px; font-weight: 700; color: #0f172a; }
  .prop-meta { font-size: 11px; color: #64748b; margin-top: 2px; font-family: Consolas, Monaco, monospace; }
}

.prop-val {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin-bottom: 8px;
  .val-num { font-size: 24px; font-weight: 700; color: #0f172a; font-family: Consolas, Monaco, monospace; }
  .val-unit { font-size: 12px; color: #64748b; }
}

.prop-limits,
.prop-foot {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: #64748b;
}

.prop-foot {
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px dashed #e2ecee;
}

.section-sub {
  margin: 0 0 10px;
  font-size: 14px;
  font-weight: 700;
  color: #0f172a;
}

@media (max-width: 960px) {
  .prop-grid {
    grid-template-columns: 1fr;
  }
}
</style>
