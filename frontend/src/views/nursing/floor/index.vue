<template>
  <div class="app-container location-page">
    <!-- 顶部楼栋切换与操作栏 -->
    <section class="building-bar">
      <div class="bar-left">
        <div class="bar-title-wrap">
          <h2>监测场所 · 楼栋与室内点位管理</h2>
          <p>按“楼栋 → 房间/点位（宿舍/机房/教室/实验室/办公室）”组织空间拓扑，供 STM32 环境节点绑定</p>
        </div>
        <div class="building-tabs">
          <button
            v-for="b in floorList"
            :key="b.id"
            type="button"
            class="building-tab"
            :class="{ active: b.id === activeFloorId }"
            @click="selectFloor(b)"
          >
            <span class="b-code">#{{ b.code ?? b.id }}</span>
            <span>{{ b.name }}</span>
          </button>
        </div>
      </div>

      <div class="bar-actions">
        <el-button type="primary" icon="Plus" @click="openFloorDialog()">新增楼栋</el-button>
        <el-button v-if="activeFloor" icon="Edit" @click="openFloorDialog(activeFloor)">编辑楼栋</el-button>
        <el-button v-if="activeFloor" type="danger" plain icon="Delete" @click="handleDeleteFloor">删除楼栋</el-button>
      </div>
    </section>

    <!-- 房间监测点位卡片与表格区 -->
    <section class="room-panel">
      <div class="room-toolbar">
        <div class="scene-filters">
          <span class="filter-label">场景筛选：</span>
          <el-radio-group v-model="sceneFilter" size="small">
            <el-radio-button label="全部" />
            <el-radio-button v-for="s in sceneTypes" :key="s" :label="s" />
          </el-radio-group>
        </div>

        <div class="toolbar-right">
          <span class="count-hint">
            当前楼栋共 <strong>{{ filteredRooms.length }}</strong> 个监测点位
          </span>
          <el-button type="primary" plain icon="Plus" :disabled="!activeFloorId" @click="openRoomDialog()">
            新增监测点位
          </el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="filteredRooms" border stripe>
        <el-table-column label="点位ID" prop="id" width="90" align="center" />
        <el-table-column label="房间 / 点位编号" prop="code" min-width="140">
          <template #default="{ row }">
            <strong class="room-code">{{ row.code }}</strong>
          </template>
        </el-table-column>
        <el-table-column label="所属楼栋" min-width="140">
          <template #default="{ row }">
            {{ row.floorName || activeFloor?.name || '--' }}
          </template>
        </el-table-column>
        <el-table-column label="场景类型" prop="typeName" width="130" align="center">
          <template #default="{ row }">
            <el-tag :type="sceneTagType(row.typeName)" effect="light">
              {{ row.typeName || '通用室内' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="已绑定监测节点" prop="deviceCount" width="140" align="center">
          <template #default="{ row }">
            <el-tag :type="(row.deviceCount || 0) > 0 ? 'success' : 'info'" effect="plain">
              {{ row.deviceCount || 0 }} 台
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="备注说明" prop="remark" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.remark || '常规室内微环境点位' }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="240" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" icon="Cpu" @click="goDevicePage(row)">查看设备</el-button>
            <el-button link type="primary" icon="Edit" @click="openRoomDialog(row)">编辑</el-button>
            <el-button link type="danger" icon="Delete" @click="handleDeleteRoom(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <!-- 新增/编辑楼栋弹窗 -->
    <el-dialog v-model="floorDialog.visible" :title="floorDialog.title" width="460px" append-to-body>
      <el-form ref="floorFormRef" :model="floorForm" :rules="floorRules" label-width="92px">
        <el-form-item label="楼栋名称" prop="name">
          <el-input v-model="floorForm.name" placeholder="如：学生公寓A栋、实训实验B栋" maxlength="30" />
        </el-form-item>
        <el-form-item label="楼栋编号" prop="code">
          <el-input-number v-model="floorForm.code" :min="1" :max="999" style="width: 100%" />
        </el-form-item>
        <el-form-item label="监测备注" prop="remark">
          <el-input v-model="floorForm.remark" type="textarea" :rows="2" placeholder="描述楼栋重点监测场景与参数" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="floorDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="submitFloor">保存</el-button>
      </template>
    </el-dialog>

    <!-- 新增/编辑监测点位（房间）弹窗 -->
    <el-dialog v-model="roomDialog.visible" :title="roomDialog.title" width="480px" append-to-body>
      <el-form ref="roomFormRef" :model="roomForm" :rules="roomRules" label-width="96px">
        <el-form-item label="所属楼栋">
          <el-input :model-value="activeFloor?.name || ''" disabled />
        </el-form-item>
        <el-form-item label="点位编号" prop="code">
          <el-input v-model="roomForm.code" placeholder="如：A302、B204、C101" maxlength="30" />
        </el-form-item>
        <el-form-item label="场景类型" prop="typeName">
          <el-select v-model="roomForm.typeName" placeholder="请选择场景类型" style="width: 100%">
            <el-option v-for="s in sceneTypes" :key="s" :label="s" :value="s" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序号" prop="sort">
          <el-input-number v-model="roomForm.sort" :min="1" :max="999" style="width: 100%" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="roomForm.remark" type="textarea" :rows="2" placeholder="如：重点监控二氧化碳或甲醛浓度" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="roomDialog.visible = false">取消</el-button>
        <el-button type="primary" @click="submitRoom">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="Floor">
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  listFloor,
  addFloor,
  updateFloor,
  delFloor,
  getRoomBedList,
  getRoomDetails,
  addRoom,
  updateRoom,
  delRoom
} from '@/api/nursing/floor'

const router = useRouter()
const sceneTypes = ['宿舍', '机房', '教室', '实验室', '办公室']

const loading = ref(false)
const floorList = ref([])
const activeFloorId = ref(null)
const roomList = ref([])
const sceneFilter = ref('全部')

const activeFloor = computed(() => floorList.value.find((f) => f.id === activeFloorId.value) || null)

const filteredRooms = computed(() => {
  if (sceneFilter.value === '全部') return roomList.value
  return roomList.value.filter((r) => r.typeName === sceneFilter.value)
})

const sceneTagType = (typeName) => {
  const map = {
    宿舍: 'success',
    机房: 'warning',
    教室: 'primary',
    实验室: 'danger',
    办公室: 'info'
  }
  return map[typeName] || ''
}

const loadFloors = async (preferFloorId = null) => {
  const res = await listFloor()
  floorList.value = res.data || []
  if (floorList.value.length === 0) {
    activeFloorId.value = null
    roomList.value = []
    return
  }
  const target = preferFloorId && floorList.value.some((f) => f.id === preferFloorId)
    ? preferFloorId
    : activeFloorId.value && floorList.value.some((f) => f.id === activeFloorId.value)
      ? activeFloorId.value
      : floorList.value[0].id
  activeFloorId.value = target
  await loadRooms(target)
}

const loadRooms = async (floorId) => {
  if (!floorId) return
  loading.value = true
  try {
    const res = await getRoomBedList(floorId)
    roomList.value = res.data || []
  } finally {
    loading.value = false
  }
}

const selectFloor = async (floor) => {
  activeFloorId.value = floor.id
  await loadRooms(floor.id)
}

// 楼栋增删改
const floorFormRef = ref(null)
const floorDialog = reactive({ visible: false, title: '新增楼栋' })
const floorForm = reactive({ id: undefined, name: '', code: 1, remark: '' })
const floorRules = {
  name: [{ required: true, message: '请输入楼栋名称', trigger: 'blur' }],
  code: [{ required: true, message: '请输入楼栋编号', trigger: 'blur' }]
}

const openFloorDialog = (row = null) => {
  if (row) {
    floorDialog.title = '编辑楼栋'
    Object.assign(floorForm, { id: row.id, name: row.name, code: row.code || 1, remark: row.remark || '' })
  } else {
    floorDialog.title = '新增楼栋'
    Object.assign(floorForm, { id: undefined, name: '', code: floorList.value.length + 1, remark: '' })
  }
  floorDialog.visible = true
}

const submitFloor = async () => {
  await floorFormRef.value.validate()
  if (floorForm.id) {
    await updateFloor({ ...floorForm })
    ElMessage.success('楼栋更新成功')
  } else {
    await addFloor({ ...floorForm })
    ElMessage.success('楼栋新增成功')
  }
  floorDialog.visible = false
  await loadFloors(floorForm.id)
}

const handleDeleteFloor = async () => {
  if (!activeFloor.value) return
  if (roomList.value.length > 0) {
    ElMessage.warning('该楼栋下仍有监测点位，请先删除或迁移点位')
    return
  }
  await ElMessageBox.confirm(`确认删除楼栋「${activeFloor.value.name}」吗？`, '提示', { type: 'warning' })
  await delFloor(activeFloor.value.id)
  ElMessage.success('删除成功')
  activeFloorId.value = null
  await loadFloors()
}

// 房间点位增删改
const roomFormRef = ref(null)
const roomDialog = reactive({ visible: false, title: '新增监测点位' })
const roomForm = reactive({ id: undefined, code: '', typeName: '宿舍', sort: 1, floorId: null, remark: '' })
const roomRules = {
  code: [{ required: true, message: '请输入点位编号', trigger: 'blur' }],
  typeName: [{ required: true, message: '请选择场景类型', trigger: 'change' }]
}

const openRoomDialog = async (row = null) => {
  if (row) {
    roomDialog.title = '编辑监测点位'
    const res = await getRoomDetails(row.id)
    const detail = res.data || row
    Object.assign(roomForm, {
      id: detail.id,
      code: detail.code,
      typeName: detail.typeName || '宿舍',
      sort: detail.sort || 1,
      floorId: detail.floorId || activeFloorId.value,
      remark: detail.remark || ''
    })
  } else {
    roomDialog.title = '新增监测点位'
    Object.assign(roomForm, {
      id: undefined,
      code: '',
      typeName: '宿舍',
      sort: roomList.value.length + 1,
      floorId: activeFloorId.value,
      remark: ''
    })
  }
  roomDialog.visible = true
}

const submitRoom = async () => {
  await roomFormRef.value.validate()
  const payload = { ...roomForm, floorId: activeFloorId.value }
  if (payload.id) {
    await updateRoom(payload)
    ElMessage.success('点位修改成功')
  } else {
    await addRoom(payload)
    ElMessage.success('点位新增成功')
  }
  roomDialog.visible = false
  await loadRooms(activeFloorId.value)
}

const handleDeleteRoom = async (row) => {
  if ((row.deviceCount || 0) > 0) {
    ElMessage.warning('该点位已绑定监测终端，请先在设备管理解绑或删除设备')
    return
  }
  await ElMessageBox.confirm(`确认删除监测点位「${row.code}」吗？`, '提示', { type: 'warning' })
  await delRoom(row.id)
  ElMessage.success('点位已删除')
  await loadRooms(activeFloorId.value)
}

const goDevicePage = (row) => {
  router.push({ path: '/intelligence/device', query: { bindingLocation: row.id } })
}

onMounted(() => {
  loadFloors()
})
</script>

<style lang="scss" scoped>
.location-page {
  background: #f2f6f7;
  min-height: calc(100vh - 84px);
}

.building-bar {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 18px 20px;
  margin-bottom: 16px;
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
}

.bar-title-wrap {
  margin-bottom: 12px;
  h2 {
    margin: 0;
    font-size: 17px;
    font-weight: 700;
    color: #0f172a;
  }
  p {
    margin: 4px 0 0;
    font-size: 12px;
    color: #64748b;
  }
}

.building-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.building-tab {
  appearance: none;
  border: 1px solid #dce7e9;
  background: #f8fbfb;
  color: #334155;
  padding: 8px 14px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: all 0.16s ease;

  .b-code {
    font-size: 11px;
    color: #64748b;
    font-family: Consolas, Monaco, monospace;
  }

  &:hover {
    border-color: #14b8a6;
    color: #0f766e;
  }

  &.active {
    background: #0f2a2e;
    border-color: #0f2a2e;
    color: #ffffff;
    .b-code {
      color: #5eead4;
    }
  }
}

.room-panel {
  background: #ffffff;
  border: 1px solid #e2ecee;
  border-radius: 12px;
  padding: 18px 20px;
}

.room-toolbar {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.scene-filters {
  display: flex;
  align-items: center;
  gap: 8px;
  .filter-label {
    font-size: 13px;
    color: #475569;
    font-weight: 500;
  }
}

.toolbar-right {
  display: flex;
  align-items: center;
  gap: 12px;
  .count-hint {
    font-size: 13px;
    color: #64748b;
    strong {
      color: #0f766e;
    }
  }
}

.room-code {
  font-family: Consolas, Monaco, monospace;
  color: #0f172a;
}
</style>
