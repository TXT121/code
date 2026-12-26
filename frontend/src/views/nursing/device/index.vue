<template>
  <div class="app-container device-page">
    <!-- 搜索区 -->
    <el-form :model="queryParams" ref="queryRef" :inline="true" class="search-card">
      <el-form-item label="设备名称" prop="deviceName">
        <el-input
          v-model="queryParams.deviceName"
          placeholder="请输入设备名称"
          clearable
          style="width: 180px"
          @keyup.enter="handleQuery"
        />
      </el-form-item>
      <el-form-item label="OneNET产品" prop="productKey">
        <el-select v-model="queryParams.productKey" placeholder="全部产品" clearable style="width: 220px">
          <el-option
            v-for="item in productOptions"
            :key="item.productKey"
            :label="item.productName"
            :value="item.productKey"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="在线状态" prop="status">
        <el-select v-model="queryParams.status" placeholder="全部状态" clearable style="width: 130px">
          <el-option label="在线" value="ONLINE" />
          <el-option label="离线" value="OFFLINE" />
          <el-option label="未激活" value="UNACTIVE" />
        </el-select>
      </el-form-item>
      <el-form-item label="通信协议" prop="protocol">
        <el-select v-model="queryParams.protocol" placeholder="全部协议" clearable style="width: 120px">
          <el-option label="MQTT" value="MQTT" />
          <el-option label="HTTP" value="HTTP" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <!-- 工具栏 & 表格 -->
    <section class="table-card">
      <div class="table-toolbar">
        <div>
          <h2>OneNET 环境监测设备台账</h2>
          <p>预置 6 类环境物模型（temp / humi / pm25 / hcho / co2 / noise），支持绑定楼栋房间点位与远程阈值指令下发</p>
        </div>
        <div class="toolbar-btns">
          <el-button type="primary" plain icon="RefreshRight" @click="handleSyncProducts">同步产品物模型</el-button>
          <el-button type="primary" icon="Plus" @click="openRegisterDialog()">注册环境终端</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="deviceList" border stripe>
        <el-table-column label="设备名称" prop="deviceName" min-width="150">
          <template #default="{ row }">
            <span class="mono-text">{{ row.deviceName }}</span>
          </template>
        </el-table-column>
        <el-table-column label="备注名称" prop="nickname" min-width="150" show-overflow-tooltip />
        <el-table-column label="IoT ID" prop="iotId" min-width="145">
          <template #default="{ row }">
            <span class="mono-muted">{{ row.iotId }}</span>
          </template>
        </el-table-column>
        <el-table-column label="所属产品" prop="productName" min-width="190" show-overflow-tooltip />
        <el-table-column label="绑定点位" prop="deviceDescription" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.deviceDescription || row.remark || '--' }}
          </template>
        </el-table-column>
        <el-table-column label="协议 / 周期" width="120" align="center">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.protocol || 'MQTT' }}</el-tag>
            <span class="period-text">{{ row.reportInterval || 5 }}s</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" prop="status" width="95" align="center">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" effect="light">
              {{ statusLabel(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="280" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" icon="ZoomIn" @click="handleDetails(row)">遥测详情</el-button>
            <el-button link type="warning" icon="Setting" @click="openThresholdDrawer(row)">阈值下发</el-button>
            <el-button link type="primary" icon="Edit" @click="openEditDialog(row)">编辑</el-button>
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
    </section>

    <!-- 注册 / 编辑设备对话框 -->
    <el-dialog v-model="dialog.visible" :title="dialog.title" width="540px" append-to-body>
      <el-form ref="deviceFormRef" :model="form" :rules="rules" label-width="112px">
        <el-form-item label="设备名称" prop="deviceName">
          <el-input v-model="form.deviceName" :disabled="Boolean(form.id)" placeholder="如：ENV-STM32-A306" maxlength="40" />
        </el-form-item>
        <el-form-item label="备注名称" prop="nickname">
          <el-input v-model="form.nickname" placeholder="如：A306宿舍环境监测终端" maxlength="40" />
        </el-form-item>
        <el-form-item label="OneNET 产品" prop="productKey">
          <el-select v-model="form.productKey" :disabled="Boolean(form.id)" placeholder="请选择所属产品" style="width: 100%">
            <el-option
              v-for="item in productOptions"
              :key="item.productKey"
              :label="item.productName"
              :value="item.productKey"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="绑定楼栋/点位" prop="locationPair">
          <el-cascader
            v-model="form.locationPair"
            :options="locationTree"
            :props="{ value: 'value', label: 'label', children: 'children' }"
            placeholder="请选择楼栋 → 监测房间"
            style="width: 100%"
            @change="onLocationChange"
          />
        </el-form-item>
        <el-form-item label="通信协议" prop="protocol">
          <el-radio-group v-model="form.protocol">
            <el-radio label="MQTT">MQTT (OneNET)</el-radio>
            <el-radio label="HTTP">HTTP 推送</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="上报周期(秒)" prop="reportInterval">
          <el-input-number v-model="form.reportInterval" :min="1" :max="3600" style="width: 180px" />
        </el-form-item>
        <el-form-item label="鉴权密钥" prop="authInfo">
          <el-input v-model="form.authInfo" placeholder="留空则自动生成 OneNET 鉴权 Token" />
        </el-form-item>
        <el-form-item label="备注说明" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="2" placeholder="硬件节点备注（如 STM32F103C8T6 + ESP8266）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" @click="submitForm">确定保存</el-button>
      </template>
    </el-dialog>

    <!-- 远程阈值下发抽屉（阶段 2 占位接口 -> 阶段 3/4 接入真实 MQTT） -->
    <el-drawer v-model="cmdDrawer.visible" :title="`远程阈值下发 · ${cmdDrawer.device?.deviceName || ''}`" size="520px">
      <div class="cmd-wrap">
        <el-alert
          title="指令通道说明：当前保存阈值配置至 Redis 并生成标准 OneNET MQTT 下行报文（Topic: $sys/{productId}/{deviceName}/cmd/request/{cmdId}），硬件接入后可直接下发。"
          type="info"
          :closable="false"
          show-icon
          style="margin-bottom: 16px"
        />

        <el-form ref="cmdFormRef" :model="cmdForm" label-width="116px">
          <el-form-item label="环境参数">
            <el-select v-model="cmdForm.functionId" style="width: 100%" @change="onSelectThresholdParam">
              <el-option
                v-for="item in thresholdList"
                :key="item.functionId"
                :label="`${item.functionName} (${item.functionId}) · ${item.unit}`"
                :value="item.functionId"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="showMinField" label="一级预警下限">
            <el-input-number v-model="cmdForm.warnMin" :precision="2" :step="1" style="width: 100%" />
          </el-form-item>
          <el-form-item label="一级预警上限">
            <el-input-number v-model="cmdForm.warnMax" :precision="3" :step="stepByParam" style="width: 100%" />
          </el-form-item>
          <el-form-item v-if="showMinField" label="二级告警下限">
            <el-input-number v-model="cmdForm.alarmMin" :precision="2" :step="1" style="width: 100%" />
          </el-form-item>
          <el-form-item label="二级告警上限">
            <el-input-number v-model="cmdForm.alarmMax" :precision="3" :step="stepByParam" style="width: 100%" />
          </el-form-item>
          <el-form-item label="防误报窗(秒)">
            <el-input-number v-model="cmdForm.durationSeconds" :min="1" :max="120" style="width: 100%" />
          </el-form-item>
          <el-form-item label="联动声光报警">
            <el-switch v-model="cmdForm.buzzerEnabled" active-text="开启蜂鸣器与LED" inactive-text="静默" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="cmdSending" @click="submitThresholdCmd">下发阈值指令</el-button>
          </el-form-item>
        </el-form>

        <div v-if="cmdReceipt" class="receipt-box">
          <div class="receipt-head">
            <span>下行指令回执</span>
            <el-tag size="small" type="success">{{ cmdReceipt.dispatchStatus }}</el-tag>
          </div>
          <div class="receipt-row"><strong>Topic：</strong><code>{{ cmdReceipt.topic }}</code></div>
          <pre class="receipt-json">{{ JSON.stringify(cmdReceipt.payload, null, 2) }}</pre>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<script setup name="Device">
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listDevice,
  allProduct,
  syncProductList,
  addDevice,
  updateDevice,
  delDevice,
  sendThresholdCommand,
  getDeviceThresholds
} from '@/api/nursing/device'
import { getFloorRoomTree } from '@/api/nursing/floor'

const router = useRouter()
const route = useRoute()

const loading = ref(false)
const deviceList = ref([])
const total = ref(0)
const productOptions = ref([])
const locationTree = ref([])

const queryParams = reactive({
  pageNum: 1,
  pageSize: 10,
  deviceName: undefined,
  productKey: undefined,
  status: undefined,
  protocol: undefined,
  bindingLocation: route.query.bindingLocation || undefined
})

const statusLabel = (status) => {
  if (status === 'ONLINE') return '在线'
  if (status === 'OFFLINE') return '离线'
  if (status === 'UNACTIVE') return '未激活'
  return status || '在线'
}

const statusTagType = (status) => {
  if (status === 'ONLINE') return 'success'
  if (status === 'OFFLINE') return 'danger'
  return 'info'
}

const getList = async () => {
  loading.value = true
  try {
    const res = await listDevice(queryParams)
    deviceList.value = res.rows || []
    total.value = res.total || 0
  } finally {
    loading.value = false
  }
}

const loadMeta = async () => {
  const [prodRes, treeRes] = await Promise.all([allProduct(), getFloorRoomTree()])
  productOptions.value = prodRes.data || []
  locationTree.value = treeRes.data || []
}

const handleQuery = () => {
  queryParams.pageNum = 1
  getList()
}

const resetQuery = () => {
  Object.assign(queryParams, {
    pageNum: 1,
    deviceName: undefined,
    productKey: undefined,
    status: undefined,
    protocol: undefined,
    bindingLocation: undefined
  })
  getList()
}

const handleSyncProducts = async () => {
  await syncProductList()
  await loadMeta()
  ElMessage.success('已同步 OneNET 产品与 6 类环境物模型')
}

// 注册/编辑设备
const deviceFormRef = ref(null)
const dialog = reactive({ visible: false, title: '注册环境监测终端' })
const form = reactive({
  id: undefined,
  iotId: undefined,
  deviceName: '',
  nickname: '',
  productKey: 'ONENET_ENV_STM32_V1',
  locationPair: [],
  bindingLocation: undefined,
  deviceDescription: '',
  locationType: 1,
  physicalLocationType: 1,
  protocol: 'MQTT',
  reportInterval: 5,
  authInfo: '',
  remark: ''
})

const rules = {
  deviceName: [{ required: true, message: '请输入设备名称', trigger: 'blur' }],
  nickname: [{ required: true, message: '请输入备注名称', trigger: 'blur' }],
  productKey: [{ required: true, message: '请选择 OneNET 产品', trigger: 'change' }]
}

const findLocationPairByRoomId = (roomIdStr) => {
  if (!roomIdStr) return []
  const rid = Number(roomIdStr)
  for (const f of locationTree.value) {
    for (const r of f.children || []) {
      if (r.value === rid) {
        return [f.value, r.value]
      }
    }
  }
  return []
}

const onLocationChange = (vals) => {
  if (!vals || vals.length === 0) {
    form.bindingLocation = undefined
    form.deviceDescription = ''
    return
  }
  const floorNode = locationTree.value.find((f) => f.value === vals[0])
  if (vals.length === 1 && floorNode) {
    form.bindingLocation = floorNode.value
    form.physicalLocationType = 0
    form.deviceDescription = floorNode.label
  } else if (vals.length >= 2 && floorNode) {
    const roomNode = (floorNode.children || []).find((r) => r.value === vals[1])
    form.bindingLocation = roomNode ? roomNode.value : vals[1]
    form.physicalLocationType = 1
    form.deviceDescription = roomNode ? `${floorNode.label} / ${roomNode.code || roomNode.label}` : floorNode.label
  }
}

const openRegisterDialog = () => {
  dialog.title = '注册环境监测终端'
  Object.assign(form, {
    id: undefined,
    iotId: undefined,
    deviceName: '',
    nickname: '',
    productKey: productOptions.value[0]?.productKey || 'ONENET_ENV_STM32_V1',
    locationPair: [],
    bindingLocation: undefined,
    deviceDescription: '',
    locationType: 1,
    physicalLocationType: 1,
    protocol: 'MQTT',
    reportInterval: 5,
    authInfo: '',
    remark: ''
  })
  dialog.visible = true
}

const openEditDialog = (row) => {
  dialog.title = '编辑设备台账'
  Object.assign(form, {
    id: row.id,
    iotId: row.iotId,
    deviceName: row.deviceName,
    nickname: row.nickname,
    productKey: row.productKey,
    locationPair: findLocationPairByRoomId(row.bindingLocation),
    bindingLocation: row.bindingLocation ? Number(row.bindingLocation) : undefined,
    deviceDescription: row.deviceDescription || '',
    locationType: row.locationType ?? 1,
    physicalLocationType: row.physicalLocationType ?? 1,
    protocol: row.protocol || 'MQTT',
    reportInterval: row.reportInterval || 5,
    authInfo: row.authInfo || '',
    remark: row.remark || ''
  })
  dialog.visible = true
}

const submitForm = async () => {
  await deviceFormRef.value.validate()
  const prod = productOptions.value.find((p) => p.productKey === form.productKey)
  const payload = {
    ...form,
    productName: prod ? prod.productName : undefined,
    bindingLocation: form.bindingLocation ? String(form.bindingLocation) : undefined
  }
  if (form.id) {
    await updateDevice(payload)
    ElMessage.success('设备更新成功')
  } else {
    await addDevice({ ...payload, bindingLocation: form.bindingLocation })
    ElMessage.success('设备注册成功')
  }
  dialog.visible = false
  await getList()
}

const handleDelete = async (row) => {
  await ElMessageBox.confirm(`确认删除设备「${row.deviceName}」吗？`, '提示', { type: 'warning' })
  await delDevice({ iotId: row.iotId, id: row.id })
  ElMessage.success('设备已删除')
  await getList()
}

const handleDetails = (row) => {
  router.push({
    path: '/intelligence/details',
    query: { iotId: row.iotId, productKey: row.productKey }
  })
}

// 远程阈值下发抽屉
const cmdDrawer = reactive({ visible: false, device: null })
const thresholdList = ref([])
const cmdSending = ref(false)
const cmdReceipt = ref(null)
const cmdForm = reactive({
  iotId: '',
  deviceName: '',
  functionId: 'co2',
  warnMin: null,
  warnMax: 1000,
  alarmMin: null,
  alarmMax: 1500,
  durationSeconds: 10,
  buzzerEnabled: true
})

const showMinField = computed(() => cmdForm.functionId === 'temp' || cmdForm.functionId === 'humi')
const stepByParam = computed(() => (cmdForm.functionId === 'hcho' ? 0.01 : cmdForm.functionId === 'co2' ? 50 : 1))

const onSelectThresholdParam = (funcId) => {
  const item = thresholdList.value.find((t) => t.functionId === funcId)
  if (!item) return
  Object.assign(cmdForm, {
    functionId: item.functionId,
    warnMin: item.warnMin ?? null,
    warnMax: item.warnMax ?? null,
    alarmMin: item.alarmMin ?? null,
    alarmMax: item.alarmMax ?? null,
    durationSeconds: item.durationSeconds ?? 10,
    buzzerEnabled: item.buzzerEnabled !== false
  })
}

const openThresholdDrawer = async (row) => {
  cmdDrawer.device = row
  cmdReceipt.value = null
  const res = await getDeviceThresholds(row.iotId)
  thresholdList.value = res.data || []
  cmdForm.iotId = row.iotId
  cmdForm.deviceName = row.deviceName
  onSelectThresholdParam('co2')
  cmdDrawer.visible = true
}

const submitThresholdCmd = async () => {
  cmdSending.value = true
  try {
    const res = await sendThresholdCommand({ ...cmdForm })
    cmdReceipt.value = res.data
    ElMessage.success('阈值指令已生成并缓存至 Redis')
  } finally {
    cmdSending.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadMeta(), getList()])
})
</script>

<style lang="scss" scoped>
.device-page {
  background: #f2f6f7;
  min-height: calc(100vh - 84px);
}

.search-card {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 18px 18px 2px;
  margin-bottom: 16px;
}

.table-card {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 18px 20px;
}

.table-toolbar {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;

  h2 {
    margin: 0;
    font-size: 16px;
    font-weight: 700;
    color: #0f172a;
  }
  p {
    margin: 4px 0 0;
    font-size: 12px;
    color: #64748b;
  }
}

.mono-text {
  font-family: Consolas, Monaco, monospace;
  font-weight: 600;
  color: #0f172a;
}

.mono-muted {
  font-family: Consolas, Monaco, monospace;
  font-size: 12px;
  color: #475569;
}

.period-text {
  margin-left: 6px;
  font-size: 12px;
  color: #64748b;
  font-family: Consolas, Monaco, monospace;
}

.cmd-wrap {
  padding: 0 4px;
}

.receipt-box {
  margin-top: 16px;
  border: 1px solid #ccfbf1;
  background: #f0fdfa;
  border-radius: 10px;
  padding: 12px 14px;

  .receipt-head {
    display: flex;
    justify-content: space-between;
    align-items: center;
    font-weight: 700;
    color: #0f766e;
    margin-bottom: 8px;
  }

  .receipt-row {
    font-size: 12px;
    color: #334155;
    margin-bottom: 8px;
    word-break: break-all;
  }

  .receipt-json {
    margin: 0;
    padding: 10px;
    border-radius: 8px;
    background: #0f2a2e;
    color: #e2f2f0;
    font-size: 12px;
    overflow-x: auto;
  }
}
</style>
