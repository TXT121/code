<template>
  <div class="env-dashboard">
    <!-- 顶部总控台横幅 -->
    <header class="cmd-banner">
      <div class="cmd-left">
        <div class="cmd-status-row">
          <span class="live-indicator">
            <span class="pulse-ring"></span>
            <span class="live-dot"></span>
            实时监测在线
          </span>
          <span class="std-pill">GB/T 18883—2022</span>
          <span class="clock-pill">{{ nowTime }}</span>
        </div>
        <h1 class="cmd-title">室内环境监测与云端预警总控台</h1>
        <p class="cmd-subtitle">
          覆盖温度、相对湿度、PM2.5、甲醛（HCHO）、二氧化碳（CO₂）与环境噪声 6 类参数 · 双级阈值防误报预警 · AI 环境诊断
        </p>
      </div>

      <div class="cmd-actions">
        <button
          v-for="item in quickLinks"
          :key="item.path"
          type="button"
          class="quick-pill"
          @click="goPage(item.path)"
        >
          <span class="pill-label">{{ item.label }}</span>
          <span class="pill-arrow">→</span>
        </button>
      </div>
    </header>

    <!-- 核心 KPI 四宫格 -->
    <section class="kpi-grid">
      <article class="kpi-card" style="--delay: 0ms">
        <div class="kpi-head">
          <span class="kpi-label">监测楼栋 / 区域</span>
          <span class="kpi-badge" :class="floorLoaded ? 'badge-real' : 'badge-sample'">
            {{ floorLoaded ? '实时库表' : '默认基线' }}
          </span>
        </div>
        <div class="kpi-value">
          <span class="mono-num">{{ kpiStats.floorCount }}</span>
          <span class="kpi-unit">栋 · {{ roomSnapshots.length }} 个重点点位</span>
        </div>
        <div class="kpi-foot">覆盖宿舍 / 实训机房 / 阶梯教室 / 实验室</div>
      </article>

      <article class="kpi-card" style="--delay: 60ms">
        <div class="kpi-head">
          <span class="kpi-label">接入环境节点</span>
          <span class="kpi-badge" :class="deviceCountReal > 0 ? 'badge-real' : 'badge-sample'">
            {{ deviceCountReal > 0 ? '已接入台账' : '待阶段 2 接入' }}
          </span>
        </div>
        <div class="kpi-value">
          <span class="mono-num">{{ kpiStats.deviceCount }}</span>
          <span class="kpi-unit">台 STM32 + ESP8266</span>
        </div>
        <div class="kpi-foot">心跳保活 30s · 离线判定阈值 ≤ 60s</div>
      </article>

      <article class="kpi-card" style="--delay: 120ms">
        <div class="kpi-head">
          <span class="kpi-label">云端预警记录</span>
          <span class="kpi-badge" :class="alertListReal.length > 0 ? 'badge-real' : 'badge-sample'">
            {{ alertListReal.length > 0 ? '实时告警流' : '示例态势' }}
          </span>
        </div>
        <div class="kpi-value">
          <span class="mono-num" :class="{ 'text-warn': kpiStats.pendingAlertCount > 0 }">
            {{ kpiStats.alertTotal }}
          </span>
          <span class="kpi-unit">条（待处理 {{ kpiStats.pendingAlertCount }}）</span>
        </div>
        <div class="kpi-foot">10s 滑动窗防误报 · 一级预警 / 二级告警</div>
      </article>

      <article class="kpi-card kpi-iaq" style="--delay: 180ms">
        <div class="kpi-head">
          <span class="kpi-label">当前点位空气指数（IAQ）</span>
          <span class="iaq-level-tag" :class="iaqSummary.levelClass">{{ iaqSummary.label }}</span>
        </div>
        <div class="kpi-value">
          <span class="mono-num">{{ iaqSummary.score }}</span>
          <span class="kpi-unit">/ 100 分</span>
        </div>
        <div class="kpi-foot">{{ activeRoom.name }} · {{ activeRoom.scene }}</div>
      </article>
    </section>

    <!-- 6 类环境传感器实时遥测矩阵 -->
    <section class="panel-card">
      <div class="panel-header">
        <div>
          <div class="panel-title-row">
            <h2>6 类环境传感器实时监测矩阵</h2>
            <span class="demo-tag">
              {{
                liveSnapshotLoaded
                  ? `OneNET 实时遥测 · Redis 快照（累计 ${ingestMetrics.receivedPackets} 帧 · 已批量落库 ${ingestMetrics.flushedRecords} 条 · 队列 ${ingestMetrics.queueSize}）`
                  : '基线遥测数据（等待节点上报刷新 Redis 快照）'
              }}
            </span>
          </div>
          <p class="panel-desc">
            依据《室内空气质量标准》（GB/T 18883—2022）实时判定状态；点击任意指标卡片可联动切换下方 24 小时趋势曲线
          </p>
        </div>

        <div class="room-tabs" role="tablist" aria-label="监测点位切换">
          <button
            v-for="room in roomSnapshots"
            :key="room.id"
            type="button"
            class="room-tab"
            :class="{ active: room.id === activeRoomId }"
            @click="selectRoom(room.id)"
          >
            <span class="room-dot" :class="'dot-' + getRoomStatus(room)"></span>
            <span>{{ room.name }}</span>
          </button>
        </div>
      </div>

      <div class="sensor-grid">
        <article
          v-for="metric in currentMetrics"
          :key="metric.key"
          class="sensor-card"
          :class="[
            'status-' + metric.status,
            { 'is-selected': metric.key === activeMetricKey }
          ]"
          @click="selectMetric(metric.key)"
        >
          <div class="sensor-top">
            <div>
              <div class="sensor-name">{{ metric.name }}</div>
              <div class="sensor-chip">{{ metric.chip }}</div>
            </div>
            <span class="sensor-status-pill" :class="'pill-' + metric.status">
              {{ metric.statusText }}
            </span>
          </div>

          <div class="sensor-reading">
            <span class="reading-val mono-num">{{ metric.formattedValue }}</span>
            <span class="reading-unit">{{ metric.unit }}</span>
          </div>

          <div class="range-bar">
            <div class="range-fill" :style="{ width: metric.ratio + '%' }"></div>
          </div>

          <div class="sensor-thresholds">
            <span>一级预警：{{ metric.warnRule }}</span>
            <span>二级告警：{{ metric.alarmRule }}</span>
          </div>
        </article>
      </div>
    </section>

    <!-- 中部：24小时趋势曲线 + 告警分级健康分布 -->
    <section class="charts-grid">
      <article class="panel-card chart-main">
        <div class="panel-header compact">
          <div>
            <h3>{{ activeRoom.name }} · {{ activeMetric.name }} 24 小时变化趋势</h3>
            <p class="panel-desc">
              采样器件：{{ activeMetric.chip }} · 采样周期 {{ activeMetric.samplePeriod }} · 虚线为国标一级预警 / 二级告警限值
            </p>
          </div>
          <div class="threshold-legend">
            <span class="legend-item warn"><i></i>一级预警</span>
            <span class="legend-item alarm"><i></i>二级告警</span>
          </div>
        </div>
        <div ref="trendChartRef" class="echart-box trend-box"></div>
      </article>

      <article class="panel-card chart-side">
        <div class="panel-header compact">
          <div>
            <h3>全区传感器健康状态分布</h3>
            <p class="panel-desc">共 {{ allSensorItemsCount }} 路传感通道运行评估</p>
          </div>
        </div>
        <div ref="pieChartRef" class="echart-box pie-box"></div>
        <div class="sla-strip">
          <div class="sla-item">
            <span class="sla-k">上报周期</span>
            <span class="sla-v mono-num">5 s</span>
          </div>
          <div class="sla-item">
            <span class="sla-k">防误报持续窗</span>
            <span class="sla-v mono-num">10 s</span>
          </div>
          <div class="sla-item">
            <span class="sla-k">本地/云端响应</span>
            <span class="sla-v mono-num">≤1s / ≤5s</span>
          </div>
          <div class="sla-item">
            <span class="sla-k">断网本地缓存</span>
            <span class="sla-v mono-num">≥2000 条</span>
          </div>
        </div>
      </article>
    </section>

    <!-- 底部：近期预警事件流 + 值班管理员与演进路线 -->
    <section class="bottom-grid">
      <article class="panel-card alert-feed-card">
        <div class="panel-header compact">
          <div>
            <div class="panel-title-row">
              <h3>近期环境预警事件流</h3>
              <span v-if="alertListReal.length === 0" class="demo-tag">示例数据</span>
            </div>
            <p class="panel-desc">越限持续超窗或心跳超时触发告警后自动归档并推送 WebSocket 弹窗</p>
          </div>
          <el-button text type="primary" @click="goPage('/intelligence/alertData')">
            查看全部 →
          </el-button>
        </div>

        <div class="alert-list">
          <div
            v-for="item in displayAlerts"
            :key="item.id"
            class="alert-row"
          >
            <div class="alert-level-bar" :class="item.level === 2 ? 'bar-alarm' : 'bar-warn'"></div>
            <div class="alert-body">
              <div class="alert-top-line">
                <span class="alert-device">{{ item.deviceName }}</span>
                <span class="alert-tag" :class="item.level === 2 ? 'tag-alarm' : 'tag-warn'">
                  {{ item.level === 2 ? '二级告警' : '一级预警' }}
                </span>
                <span class="alert-status" :class="item.status === 1 ? 'done' : 'pending'">
                  {{ item.status === 1 ? '已处理' : '待处理' }}
                </span>
              </div>
              <div class="alert-reason">{{ item.alertReason }}</div>
              <div class="alert-meta">
                <span>监测数值：<strong class="mono-num">{{ item.dataValue }}</strong></span>
                <span>触发时间：{{ item.alarmTime }}</span>
              </div>
            </div>
          </div>
        </div>
      </article>

      <aside class="side-stack">
        <!-- 值班管理员卡片 -->
        <article class="panel-card admin-card">
          <div class="admin-head">
            <div class="admin-avatar">{{ userInitial }}</div>
            <div class="admin-info">
              <div class="admin-name">{{ profile.nickName || profile.userName || '系统管理员' }}</div>
              <div class="admin-role">{{ roleGroup || '超级管理员' }} · {{ deptName }}</div>
            </div>
          </div>
          <div class="admin-meta-list">
            <div class="meta-row">
              <span class="meta-k">登录账号</span>
              <span class="meta-v mono-num">{{ profile.userName || 'admin' }}</span>
            </div>
            <div class="meta-row">
              <span class="meta-k">联系邮箱</span>
              <span class="meta-v">{{ profile.email || '未绑定邮箱' }}</span>
            </div>
            <div class="meta-row">
              <span class="meta-k">后端运行基座</span>
              <span class="meta-v">JDK 21 + Spring Boot 3.3.6</span>
            </div>
          </div>
        </article>

        <!-- 毕设改造阶段进度卡 -->
        <article class="panel-card roadmap-card">
          <div class="roadmap-head">
            <h3>平台演进进度</h3>
            <span class="stage-chip">全 6 阶段已竣工</span>
          </div>
          <ul class="roadmap-list">
            <li class="is-done"><span>✓</span>阶段 1：JDK 21 + SB3 升级与历史业务裁剪</li>
            <li class="is-done"><span>✓</span>阶段 2：监测点位与 6 类设备台账改造</li>
            <li class="is-done"><span>✓</span>阶段 3：高并发数据上报 + Redis 异步批量落库</li>
            <li class="is-done"><span>✓</span>阶段 4：双级预警 + Redis ZSet 滑动窗防误报</li>
            <li class="is-done"><span>✓</span>阶段 5：免微信移动端联调 + AI 24h 环境诊断</li>
            <li class="is-done"><span>✓</span>阶段 6：Docker Compose 全栈部署与交付上线</li>
          </ul>
        </article>
      </aside>
    </section>
  </div>
</template>

<script setup name="Dashboard">
import { ref, reactive, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import dayjs from 'dayjs'
import * as echarts from 'echarts/core'
import { TooltipComponent, LegendComponent, GridComponent, MarkLineComponent } from 'echarts/components'
import { LineChart, PieChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'
import { getUserProfile } from '@/api/system/user'
import { listFloor } from '@/api/nursing/floor'
import { listDevice, getIngestMetrics, getLiveSnapshots } from '@/api/nursing/device'
import { listAlertData } from '@/api/nursing/alertData'

echarts.use([
  TooltipComponent,
  LegendComponent,
  GridComponent,
  MarkLineComponent,
  LineChart,
  PieChart,
  CanvasRenderer
])

const router = useRouter()

const quickLinks = [
  { label: '监测场所', path: '/liveIn/floor' },
  { label: '设备管理', path: '/intelligence/device' },
  { label: '报警规则', path: '/intelligence/alertRule' },
  { label: '报警数据', path: '/intelligence/alertData' },
  { label: 'AI环境诊断', path: '/intelligence/healthAssessment' }
]

const goPage = (path) => {
  router.push(path)
}

// 实时时钟
const nowTime = ref(dayjs().format('YYYY-MM-DD HH:mm:ss'))
let clockTimer = null
let liveRefreshTimer = null

// 后端实时基础信息
const profile = reactive({
  userName: '',
  nickName: '',
  email: '',
  dept: null
})
const roleGroup = ref('')
const floorLoaded = ref(false)
const floorCountReal = ref(0)
const deviceCountReal = ref(0)
const alertListReal = ref([])
const alertTotalReal = ref(0)
const liveSnapshotLoaded = ref(false)
const ingestMetrics = reactive({
  receivedPackets: 0,
  flushedRecords: 0,
  queueSize: 0,
  activeHeartbeatDevices: 0
})

const userInitial = computed(() => {
  const name = profile.nickName || profile.userName || 'A'
  return name.slice(0, 1).toUpperCase()
})

const deptName = computed(() => {
  return (profile.dept && profile.dept.deptName) || '环境监测运维中心'
})

// 6 类环境传感器元数据（严格对应开题报告表 1 与 GB/T 18883—2022）
const SENSOR_DEFS = [
  {
    key: 'temp',
    name: '环境温度',
    chip: 'SHT30 · I2C',
    unit: '℃',
    samplePeriod: '2 s',
    min: -10,
    max: 60,
    decimals: 1,
    warnRule: '<16 或 >28℃',
    alarmRule: '<12 或 >32℃',
    warnHigh: 28,
    alarmHigh: 32,
    warnLow: 16,
    alarmLow: 12,
    evaluate: (v) => (v < 12 || v > 32 ? 'alarm' : v < 16 || v > 28 ? 'warn' : 'normal')
  },
  {
    key: 'humi',
    name: '相对湿度',
    chip: 'SHT30 · I2C',
    unit: '%RH',
    samplePeriod: '2 s',
    min: 10,
    max: 95,
    decimals: 1,
    warnRule: '<30 或 >70%',
    alarmRule: '<20 或 >80%',
    warnHigh: 70,
    alarmHigh: 80,
    warnLow: 30,
    alarmLow: 20,
    evaluate: (v) => (v < 20 || v > 80 ? 'alarm' : v < 30 || v > 70 ? 'warn' : 'normal')
  },
  {
    key: 'pm25',
    name: '细颗粒物 PM2.5',
    chip: 'PMS5003 · UART',
    unit: 'μg/m³',
    samplePeriod: '2 s',
    min: 0,
    max: 150,
    decimals: 0,
    warnRule: '>50 μg/m³',
    alarmRule: '>75 μg/m³',
    warnHigh: 50,
    alarmHigh: 75,
    evaluate: (v) => (v > 75 ? 'alarm' : v > 50 ? 'warn' : 'normal')
  },
  {
    key: 'hcho',
    name: '甲醛 HCHO',
    chip: 'ZE08-CH2O · ADC',
    unit: 'mg/m³',
    samplePeriod: '2 s',
    min: 0,
    max: 0.15,
    decimals: 3,
    warnRule: '>0.06 mg/m³',
    alarmRule: '>0.08 mg/m³',
    warnHigh: 0.06,
    alarmHigh: 0.08,
    evaluate: (v) => (v > 0.08 ? 'alarm' : v > 0.06 ? 'warn' : 'normal')
  },
  {
    key: 'co2',
    name: '二氧化碳 CO₂',
    chip: 'MH-Z19C · UART',
    unit: 'ppm',
    samplePeriod: '5 s',
    min: 400,
    max: 2200,
    decimals: 0,
    warnRule: '>1000 ppm',
    alarmRule: '>1500 ppm',
    warnHigh: 1000,
    alarmHigh: 1500,
    evaluate: (v) => (v > 1500 ? 'alarm' : v > 1000 ? 'warn' : 'normal')
  },
  {
    key: 'noise',
    name: '环境噪声',
    chip: 'MAX9814 · ADC',
    unit: 'dB(A)',
    samplePeriod: '1 s',
    min: 30,
    max: 100,
    decimals: 1,
    warnRule: '>55 dB(A)',
    alarmRule: '>70 dB(A)',
    warnHigh: 55,
    alarmHigh: 70,
    evaluate: (v) => (v > 70 ? 'alarm' : v > 55 ? 'warn' : 'normal')
  }
]

const roomSnapshots = reactive([
  {
    id: 'dorm-a302',
    iotId: 'onenet-a302-001',
    name: '宿舍 A302',
    scene: '学生公寓 · 4人间',
    values: { temp: 24.3, humi: 52.4, pm25: 28, hcho: 0.034, co2: 860, noise: 44.5 },
    series: {
      temp: [22.1, 21.8, 21.5, 22.0, 22.8, 23.6, 24.1, 24.6, 24.8, 24.5, 24.4, 24.3],
      humi: [56, 57, 58, 56, 54, 52, 50, 49, 51, 52, 53, 52.4],
      pm25: [22, 20, 19, 21, 24, 29, 32, 30, 27, 26, 29, 28],
      hcho: [0.029, 0.030, 0.031, 0.032, 0.033, 0.035, 0.036, 0.035, 0.034, 0.033, 0.034, 0.034],
      co2: [680, 740, 820, 910, 880, 760, 720, 790, 830, 850, 870, 860],
      noise: [36, 34, 33, 38, 46, 49, 51, 47, 44, 46, 45, 44.5]
    }
  },
  {
    id: 'lab-b204',
    iotId: 'onenet-b204-002',
    name: '实训机房 B204',
    scene: '嵌入式实训室 · 45工位',
    values: { temp: 28.8, humi: 44.2, pm25: 41, hcho: 0.048, co2: 1240, noise: 57.6 },
    series: {
      temp: [24.0, 23.8, 24.5, 25.9, 26.8, 27.6, 28.4, 29.1, 29.3, 29.0, 28.9, 28.8],
      humi: [48, 47, 47, 46, 45, 44, 43, 43, 44, 44, 44, 44.2],
      pm25: [25, 26, 28, 34, 39, 43, 46, 44, 42, 40, 41, 41],
      hcho: [0.042, 0.043, 0.045, 0.047, 0.049, 0.051, 0.052, 0.050, 0.049, 0.048, 0.048, 0.048],
      co2: [520, 560, 680, 890, 1040, 1180, 1290, 1340, 1280, 1210, 1250, 1240],
      noise: [39, 38, 42, 51, 56, 58, 60, 59, 56, 55, 58, 57.6]
    }
  },
  {
    id: 'room-c101',
    iotId: 'onenet-c101-003',
    name: '阶梯教室 C101',
    scene: '公共教学区 · 120座',
    values: { temp: 25.6, humi: 58.0, pm25: 54, hcho: 0.065, co2: 1580, noise: 62.4 },
    series: {
      temp: [22.4, 22.2, 22.8, 23.9, 24.8, 25.4, 25.9, 26.2, 26.0, 25.8, 25.7, 25.6],
      humi: [53, 54, 55, 56, 58, 59, 60, 59, 58, 58, 58, 58.0],
      pm25: [31, 30, 33, 41, 48, 52, 57, 58, 55, 53, 54, 54],
      hcho: [0.048, 0.050, 0.053, 0.058, 0.062, 0.066, 0.068, 0.067, 0.065, 0.064, 0.065, 0.065],
      co2: [480, 520, 760, 1080, 1320, 1490, 1620, 1660, 1590, 1540, 1570, 1580],
      noise: [38, 40, 52, 63, 66, 64, 65, 63, 61, 60, 62, 62.4]
    }
  },
  {
    id: 'lab-d405',
    iotId: 'onenet-d405-004',
    name: '创新实验室 D405',
    scene: '新装修实验室 · 重点甲醛监控',
    values: { temp: 23.1, humi: 49.8, pm25: 22, hcho: 0.086, co2: 720, noise: 41.2 },
    series: {
      temp: [21.6, 21.4, 21.7, 22.1, 22.6, 23.0, 23.3, 23.5, 23.4, 23.2, 23.1, 23.1],
      humi: [51, 51, 50, 50, 49, 49, 49, 50, 50, 50, 50, 49.8],
      pm25: [18, 18, 19, 20, 22, 23, 24, 23, 22, 21, 22, 22],
      hcho: [0.068, 0.071, 0.074, 0.078, 0.082, 0.085, 0.089, 0.090, 0.088, 0.086, 0.087, 0.086],
      co2: [490, 510, 560, 620, 680, 710, 740, 750, 730, 720, 725, 720],
      noise: [35, 35, 37, 40, 42, 43, 44, 42, 41, 41, 41, 41.2]
    }
  }
])

const activeRoomId = ref(roomSnapshots[0].id)
const activeMetricKey = ref('co2')

const activeRoom = computed(() => {
  return roomSnapshots.find((r) => r.id === activeRoomId.value) || roomSnapshots[0]
})

const statusLabelMap = {
  normal: '正常',
  warn: '一级预警',
  alarm: '二级告警'
}

const currentMetrics = computed(() => {
  const room = activeRoom.value
  return SENSOR_DEFS.map((def) => {
    const val = room.values[def.key]
    const status = def.evaluate(val)
    const pct = Math.max(4, Math.min(100, ((val - def.min) / (def.max - def.min)) * 100))
    return {
      ...def,
      value: val,
      formattedValue: Number(val).toFixed(def.decimals),
      status,
      statusText: statusLabelMap[status],
      ratio: pct.toFixed(1)
    }
  })
})

const activeMetric = computed(() => {
  return currentMetrics.value.find((m) => m.key === activeMetricKey.value) || currentMetrics.value[0]
})

const getRoomStatus = (room) => {
  let hasWarn = false
  for (const def of SENSOR_DEFS) {
    const st = def.evaluate(room.values[def.key])
    if (st === 'alarm') return 'alarm'
    if (st === 'warn') hasWarn = true
  }
  return hasWarn ? 'warn' : 'normal'
}

const iaqSummary = computed(() => {
  let penalty = 0
  currentMetrics.value.forEach((m) => {
    if (m.status === 'alarm') penalty += 22
    else if (m.status === 'warn') penalty += 9
  })
  const score = Math.max(45, 98 - penalty)
  if (score >= 90) return { score, label: '优 · 舒适达标', levelClass: 'iaq-good' }
  if (score >= 75) return { score, label: '良 · 一级关注', levelClass: 'iaq-warn' }
  return { score, label: '差 · 需通风治理', levelClass: 'iaq-alarm' }
})

const allSensorItemsCount = computed(() => roomSnapshots.length * SENSOR_DEFS.length)

const sensorStatusCounts = computed(() => {
  let normal = 0
  let warn = 0
  let alarm = 0
  roomSnapshots.forEach((room) => {
    SENSOR_DEFS.forEach((def) => {
      const st = def.evaluate(room.values[def.key])
      if (st === 'alarm') alarm++
      else if (st === 'warn') warn++
      else normal++
    })
  })
  return { normal, warn, alarm }
})

const demoAlerts = [
  {
    id: 'demo-1',
    deviceName: 'D405-STM32节点#04',
    level: 2,
    status: 0,
    alertReason: '甲醛(HCHO) 连续 10s > 0.08 mg/m³（二级告警）',
    dataValue: '0.086 mg/m³',
    alarmTime: dayjs().subtract(6, 'minute').format('MM-DD HH:mm:ss')
  },
  {
    id: 'demo-2',
    deviceName: 'C101-STM32节点#03',
    level: 2,
    status: 0,
    alertReason: '二氧化碳(CO₂) 连续 10s > 1500 ppm（二级告警）',
    dataValue: '1580 ppm',
    alarmTime: dayjs().subtract(18, 'minute').format('MM-DD HH:mm:ss')
  },
  {
    id: 'demo-3',
    deviceName: 'B204-STM32节点#02',
    level: 1,
    status: 1,
    alertReason: '二氧化碳(CO₂) 连续 10s > 1000 ppm（一级预警）',
    dataValue: '1240 ppm',
    alarmTime: dayjs().subtract(42, 'minute').format('MM-DD HH:mm:ss')
  },
  {
    id: 'demo-4',
    deviceName: 'B204-STM32节点#02',
    level: 1,
    status: 1,
    alertReason: '环境噪声 连续 10s > 55 dB(A)（一级预警）',
    dataValue: '57.6 dB(A)',
    alarmTime: dayjs().subtract(75, 'minute').format('MM-DD HH:mm:ss')
  }
]

const displayAlerts = computed(() => {
  if (alertListReal.value.length > 0) {
    return alertListReal.value.slice(0, 4).map((a, idx) => ({
      id: a.id || idx,
      deviceName: a.deviceName || a.iotId || '环境监测终端',
      level: a.alertLevel || (a.type === 2 || a.type === 3 ? 2 : 1),
      status: a.status ?? 0,
      alertReason: a.alertReason || '触发环境阈值告警规则',
      dataValue: a.dataValue ?? '-',
      alarmTime: a.createTime || a.alarmTime || '-'
    }))
  }
  return demoAlerts
})

const kpiStats = computed(() => ({
  floorCount: floorLoaded.value && floorCountReal.value > 0 ? floorCountReal.value : 4,
  deviceCount: deviceCountReal.value > 0 ? deviceCountReal.value : roomSnapshots.length,
  alertTotal: alertTotalReal.value > 0 ? alertTotalReal.value : demoAlerts.length,
  pendingAlertCount:
    alertListReal.value.length > 0
      ? alertListReal.value.filter((a) => a.status === 0).length
      : demoAlerts.filter((a) => a.status === 0).length
}))

// ECharts 实例
const trendChartRef = ref(null)
const pieChartRef = ref(null)
let trendChart = null
let pieChart = null

const timeSlots = ['00:00', '02:00', '04:00', '06:00', '08:00', '10:00', '12:00', '14:00', '16:00', '18:00', '20:00', '22:00']

const renderTrendChart = () => {
  if (!trendChartRef.value) return
  if (!trendChart) {
    trendChart = echarts.init(trendChartRef.value)
  }
  const metric = activeMetric.value
  const data = activeRoom.value.series[metric.key] || []
  const markLines = []
  if (metric.warnHigh !== undefined) {
    markLines.push({
      yAxis: metric.warnHigh,
      name: '一级预警',
      lineStyle: { color: '#D97706', type: 'dashed', width: 1.5 },
      label: { formatter: `一级 ${metric.warnHigh}`, color: '#B45309', position: 'insideEndTop' }
    })
  }
  if (metric.alarmHigh !== undefined) {
    markLines.push({
      yAxis: metric.alarmHigh,
      name: '二级告警',
      lineStyle: { color: '#DC2626', type: 'dashed', width: 1.5 },
      label: { formatter: `二级 ${metric.alarmHigh}`, color: '#B91C1C', position: 'insideEndTop' }
    })
  }

  trendChart.setOption({
    tooltip: {
      trigger: 'axis',
      backgroundColor: 'rgba(11, 34, 40, 0.92)',
      borderWidth: 0,
      textStyle: { color: '#F0FDFA', fontSize: 12 },
      valueFormatter: (val) => `${val} ${metric.unit}`
    },
    grid: { top: 28, right: 24, bottom: 26, left: 48 },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: timeSlots,
      axisLine: { lineStyle: { color: '#DCE7E9' } },
      axisLabel: { color: '#64748B', fontSize: 11 }
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#EEF4F5', type: 'dashed' } },
      axisLabel: { color: '#64748B', fontSize: 11 }
    },
    series: [
      {
        name: metric.name,
        type: 'line',
        smooth: true,
        symbol: 'circle',
        symbolSize: 6,
        data,
        itemStyle: { color: '#0D9488' },
        lineStyle: { width: 2.5, color: '#0D9488' },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(13, 148, 136, 0.24)' },
            { offset: 1, color: 'rgba(13, 148, 136, 0.02)' }
          ])
        },
        markLine: {
          silent: true,
          symbol: 'none',
          data: markLines
        }
      }
    ]
  }, true)
}

const renderPieChart = () => {
  if (!pieChartRef.value) return
  if (!pieChart) {
    pieChart = echarts.init(pieChartRef.value)
  }
  const counts = sensorStatusCounts.value
  pieChart.setOption({
    tooltip: {
      trigger: 'item',
      backgroundColor: 'rgba(11, 34, 40, 0.92)',
      borderWidth: 0,
      textStyle: { color: '#F0FDFA', fontSize: 12 },
      formatter: '{b}: {c} 路 ({d}%)'
    },
    legend: {
      bottom: 4,
      icon: 'circle',
      itemWidth: 8,
      itemHeight: 8,
      textStyle: { color: '#475569', fontSize: 12 }
    },
    series: [
      {
        name: '通道状态',
        type: 'pie',
        radius: ['52%', '74%'],
        center: ['50%', '43%'],
        avoidLabelOverlap: true,
        itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
        label: { show: false },
        data: [
          { value: counts.normal, name: '正常达标', itemStyle: { color: '#10B981' } },
          { value: counts.warn, name: '一级预警', itemStyle: { color: '#F59E0B' } },
          { value: counts.alarm, name: '二级告警', itemStyle: { color: '#EF4444' } }
        ]
      }
    ]
  })
}

const selectRoom = (roomId) => {
  activeRoomId.value = roomId
  renderTrendChart()
}

const selectMetric = (metricKey) => {
  activeMetricKey.value = metricKey
  renderTrendChart()
}

const handleResize = () => {
  trendChart && trendChart.resize()
  pieChart && pieChart.resize()
}

const applyLiveSnapshots = (snapshotData) => {
  const devices = snapshotData?.devices
  if (!Array.isArray(devices) || devices.length === 0) return
  let hitAny = false
  devices.forEach((dev) => {
    const room = roomSnapshots.find((r) => r.iotId === dev.iotId)
    if (!room || !dev.values) return
    hitAny = true
    SENSOR_DEFS.forEach((def) => {
      const rawVal = dev.values[def.key]
      if (rawVal !== undefined && rawVal !== null && !Number.isNaN(Number(rawVal))) {
        const num = Number(rawVal)
        room.values[def.key] = num
        const arr = room.series[def.key]
        if (Array.isArray(arr) && arr.length > 0) {
          arr[arr.length - 1] = num
        }
      }
    })
  })
  if (hitAny) {
    liveSnapshotLoaded.value = true
    renderTrendChart()
    renderPieChart()
  }
}

const loadLiveTelemetryOnly = async () => {
  const [snapRes, metricsRes] = await Promise.allSettled([
    getLiveSnapshots(),
    getIngestMetrics()
  ])
  if (snapRes.status === 'fulfilled' && snapRes.value?.data) {
    applyLiveSnapshots(snapRes.value.data)
  }
  if (metricsRes.status === 'fulfilled' && metricsRes.value?.data) {
    Object.assign(ingestMetrics, metricsRes.value.data)
  }
}

const loadBackendData = async () => {
  const [profileRes, floorRes, deviceRes, alertRes, snapRes, metricsRes] = await Promise.allSettled([
    getUserProfile(),
    listFloor(),
    listDevice({ pageNum: 1, pageSize: 100 }),
    listAlertData({ pageNum: 1, pageSize: 10 }),
    getLiveSnapshots(),
    getIngestMetrics()
  ])

  if (profileRes.status === 'fulfilled' && profileRes.value?.data) {
    Object.assign(profile, profileRes.value.data)
    roleGroup.value = profileRes.value.roleGroup || ''
  }
  if (floorRes.status === 'fulfilled' && Array.isArray(floorRes.value?.data)) {
    floorLoaded.value = true
    floorCountReal.value = floorRes.value.data.length
  }
  if (deviceRes.status === 'fulfilled') {
    const total = deviceRes.value?.total
    const rows = deviceRes.value?.rows
    deviceCountReal.value = typeof total === 'number' ? total : Array.isArray(rows) ? rows.length : 0
  }
  if (alertRes.status === 'fulfilled') {
    const rows = alertRes.value?.rows || []
    alertListReal.value = rows
    alertTotalReal.value = alertRes.value?.total ?? rows.length
  }
  if (metricsRes.status === 'fulfilled' && metricsRes.value?.data) {
    Object.assign(ingestMetrics, metricsRes.value.data)
  }
  if (snapRes.status === 'fulfilled' && snapRes.value?.data) {
    applyLiveSnapshots(snapRes.value.data)
  }
}

onMounted(async () => {
  clockTimer = setInterval(() => {
    nowTime.value = dayjs().format('YYYY-MM-DD HH:mm:ss')
  }, 1000)

  await nextTick()
  renderTrendChart()
  renderPieChart()
  window.addEventListener('resize', handleResize)

  await loadBackendData()
  liveRefreshTimer = setInterval(loadLiveTelemetryOnly, 10000)
})

onBeforeUnmount(() => {
  if (clockTimer) clearInterval(clockTimer)
  if (liveRefreshTimer) clearInterval(liveRefreshTimer)
  window.removeEventListener('resize', handleResize)
  trendChart && trendChart.dispose()
  pieChart && pieChart.dispose()
})
</script>

<style lang="scss" scoped>
.env-dashboard {
  padding: 20px;
  background: #f2f6f7;
  min-height: calc(100vh - 84px);
  color: #0f172a;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.mono-num {
  font-family: 'JetBrains Mono', Consolas, Monaco, monospace;
  font-variant-numeric: tabular-nums;
}

/* 顶部深青遥测横幅 */
.cmd-banner {
  background: linear-gradient(125deg, #092025 0%, #0f333a 58%, #124049 100%);
  border-radius: 14px;
  padding: 22px 24px;
  color: #f0fdfa;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  border: 1px solid rgba(45, 212, 191, 0.2);
  box-shadow: 0 12px 28px rgba(9, 32, 37, 0.14);
}

.cmd-status-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.live-indicator {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  color: #5eead4;
  background: rgba(20, 184, 166, 0.16);
  border: 1px solid rgba(45, 212, 191, 0.32);
  position: relative;
}

.live-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2dd4bf;
}

.pulse-ring {
  position: absolute;
  left: 10px;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2dd4bf;
  animation: beacon 2s infinite;
}

@keyframes beacon {
  0% { transform: scale(1); opacity: 0.85; }
  75% { transform: scale(2.4); opacity: 0; }
  100% { transform: scale(2.4); opacity: 0; }
}

.std-pill,
.clock-pill {
  font-size: 12px;
  padding: 3px 10px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.08);
  color: #cbd5e1;
  font-family: Consolas, Monaco, monospace;
}

.cmd-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  letter-spacing: 0.4px;
  color: #ffffff;
}

.cmd-subtitle {
  margin: 6px 0 0;
  font-size: 13px;
  color: rgba(226, 242, 240, 0.78);
}

.cmd-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.quick-pill {
  appearance: none;
  border: 1px solid rgba(94, 234, 212, 0.28);
  background: rgba(255, 255, 255, 0.07);
  color: #f0fdfa;
  padding: 8px 13px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: all 0.18s ease;

  &:hover {
    background: #0d9488;
    border-color: #2dd4bf;
    transform: translateY(-1px);
  }
}

/* KPI 四宫格 */
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.kpi-card {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 16px 18px;
  animation: fadeSlideUp 0.45s ease both;
  animation-delay: var(--delay);
  transition: box-shadow 0.2s ease, border-color 0.2s ease;

  &:hover {
    border-color: #b7d7d9;
    box-shadow: 0 8px 22px rgba(15, 23, 42, 0.05);
  }
}

@keyframes fadeSlideUp {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}

.kpi-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.kpi-label {
  font-size: 13px;
  font-weight: 600;
  color: #475569;
}

.kpi-badge,
.iaq-level-tag {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  font-weight: 600;
}

.badge-real {
  background: #ecfdf5;
  color: #059669;
}

.badge-sample {
  background: #f1f5f9;
  color: #64748b;
}

.iaq-good {
  background: #ecfdf5;
  color: #059669;
}
.iaq-warn {
  background: #fffbeb;
  color: #d97706;
}
.iaq-alarm {
  background: #fef2f2;
  color: #dc2626;
}

.kpi-value {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin-bottom: 6px;

  .mono-num {
    font-size: 28px;
    font-weight: 700;
    color: #0f172a;
    line-height: 1.1;
  }

  .text-warn {
    color: #d97706;
  }

  .kpi-unit {
    font-size: 12px;
    color: #64748b;
  }
}

.kpi-foot {
  font-size: 12px;
  color: #64748b;
}

/* 通用面板卡片 */
.panel-card {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 18px 20px;
}

.panel-header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;

  &.compact {
    margin-bottom: 10px;
  }

  h2,
  h3 {
    margin: 0;
    font-size: 16px;
    font-weight: 700;
    color: #0f172a;
  }
}

.panel-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.demo-tag {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 6px;
  background: #f0fdfa;
  color: #0f766e;
  border: 1px solid #ccfbf1;
}

.panel-desc {
  margin: 4px 0 0;
  font-size: 12px;
  color: #64748b;
}

/* 房间点位切换 */
.room-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.room-tab {
  appearance: none;
  border: 1px solid #dce7e9;
  background: #f8fbfb;
  color: #334155;
  padding: 7px 12px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: all 0.16s ease;

  &:hover {
    border-color: #14b8a6;
    color: #0f766e;
  }

  &.active {
    background: #0f2a2e;
    border-color: #0f2a2e;
    color: #ffffff;
  }
}

.room-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  &.dot-normal { background: #10b981; }
  &.dot-warn { background: #f59e0b; }
  &.dot-alarm { background: #ef4444; }
}

/* 6 类传感器矩阵 */
.sensor-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.sensor-card {
  border: 1px solid #e2ecee;
  border-radius: 10px;
  padding: 14px 16px;
  background: #fbfdfe;
  cursor: pointer;
  transition: all 0.18s ease;
  position: relative;

  &:hover {
    transform: translateY(-2px);
    border-color: #99d5d2;
    box-shadow: 0 8px 18px rgba(13, 148, 136, 0.08);
  }

  &.is-selected {
    border-color: #0d9488;
    background: #f3fbfa;
    box-shadow: 0 0 0 1px #0d9488;
  }

  &.status-warn .range-fill {
    background: linear-gradient(90deg, #fbbf24, #d97706);
  }
  &.status-alarm .range-fill {
    background: linear-gradient(90deg, #f87171, #dc2626);
  }
}

.sensor-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 10px;
}

.sensor-name {
  font-size: 14px;
  font-weight: 700;
  color: #0f172a;
}

.sensor-chip {
  font-size: 11px;
  color: #64748b;
  font-family: Consolas, Monaco, monospace;
  margin-top: 2px;
}

.sensor-status-pill {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;

  &.pill-normal { background: #ecfdf5; color: #059669; }
  &.pill-warn { background: #fffbeb; color: #d97706; }
  &.pill-alarm { background: #fef2f2; color: #dc2626; }
}

.sensor-reading {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin-bottom: 10px;

  .reading-val {
    font-size: 26px;
    font-weight: 700;
    color: #0f172a;
  }

  .reading-unit {
    font-size: 12px;
    color: #64748b;
  }
}

.range-bar {
  height: 5px;
  border-radius: 999px;
  background: #e2ecee;
  overflow: hidden;
  margin-bottom: 10px;
}

.range-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #2dd4bf, #0d9488);
  transition: width 0.35s ease;
}

.sensor-thresholds {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  font-size: 11px;
  color: #64748b;
}

/* 图表行 */
.charts-grid {
  display: grid;
  grid-template-columns: 1.85fr 1fr;
  gap: 16px;
}

.threshold-legend {
  display: flex;
  gap: 12px;
  font-size: 12px;
  color: #475569;

  .legend-item {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    i {
      width: 12px;
      height: 0;
      border-top: 2px dashed #d97706;
      display: inline-block;
    }
    &.alarm i {
      border-top-color: #dc2626;
    }
  }
}

.echart-box {
  width: 100%;
}
.trend-box {
  height: 290px;
}
.pie-box {
  height: 215px;
}

.sla-strip {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  margin-top: 6px;
}

.sla-item {
  background: #f8fbfb;
  border: 1px solid #e6eff0;
  border-radius: 8px;
  padding: 8px 10px;
  display: flex;
  justify-content: space-between;
  align-items: center;

  .sla-k { font-size: 11px; color: #64748b; }
  .sla-v { font-size: 12px; font-weight: 700; color: #0f766e; }
}

/* 底部行 */
.bottom-grid {
  display: grid;
  grid-template-columns: 1.5fr 1fr;
  gap: 16px;
  align-items: start;
}

.alert-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.alert-row {
  display: flex;
  border: 1px solid #e6eff0;
  border-radius: 10px;
  background: #fbfdfe;
  overflow: hidden;
}

.alert-level-bar {
  width: 4px;
  flex-shrink: 0;
  &.bar-warn { background: #f59e0b; }
  &.bar-alarm { background: #ef4444; }
}

.alert-body {
  padding: 11px 14px;
  flex: 1;
}

.alert-top-line {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}

.alert-device {
  font-size: 13px;
  font-weight: 700;
  color: #0f172a;
}

.alert-tag {
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 4px;
  font-weight: 600;
  &.tag-warn { background: #fffbeb; color: #d97706; }
  &.tag-alarm { background: #fef2f2; color: #dc2626; }
}

.alert-status {
  margin-left: auto;
  font-size: 11px;
  font-weight: 600;
  &.pending { color: #d97706; }
  &.done { color: #059669; }
}

.alert-reason {
  font-size: 13px;
  color: #334155;
  margin-bottom: 4px;
}

.alert-meta {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: #64748b;
}

.side-stack {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.admin-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.admin-avatar {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  background: linear-gradient(135deg, #0d9488, #0f766e);
  color: #ffffff;
  font-size: 18px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.admin-name {
  font-size: 15px;
  font-weight: 700;
  color: #0f172a;
}

.admin-role {
  font-size: 12px;
  color: #64748b;
  margin-top: 2px;
}

.admin-meta-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-top: 10px;
  border-top: 1px dashed #e2ecee;
}

.meta-row {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  .meta-k { color: #64748b; }
  .meta-v { color: #0f172a; font-weight: 500; }
}

.roadmap-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;

  h3 {
    margin: 0;
    font-size: 15px;
    font-weight: 700;
  }

  .stage-chip {
    font-size: 11px;
    padding: 2px 8px;
    border-radius: 999px;
    background: #ecfdf5;
    color: #059669;
    font-weight: 600;
  }
}

.roadmap-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;

  li {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 12px;
    color: #64748b;

    span {
      width: 18px;
      height: 18px;
      border-radius: 50%;
      background: #f1f5f9;
      color: #64748b;
      font-size: 11px;
      font-weight: 700;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      flex-shrink: 0;
    }

    &.is-done {
      color: #0f172a;
      font-weight: 500;
      span {
        background: #10b981;
        color: #ffffff;
      }
    }

    &.is-next {
      color: #0f766e;
      font-weight: 600;
      span {
        background: #ccfbf1;
        color: #0f766e;
      }
    }
  }
}

@media (max-width: 1200px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .sensor-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .charts-grid,
  .bottom-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 680px) {
  .kpi-grid,
  .sensor-grid {
    grid-template-columns: 1fr;
  }
}
</style>
