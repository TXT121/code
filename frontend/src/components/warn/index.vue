<template>
  <div class="deleteDialog baseDialog warnDialog">
    <el-dialog
      v-model="dialogVisible"
      width="560"
      :close-on-click-modal="false"
      @close="handleClose"
    >
      <template #header>
        <div class="warn-header">
          <span class="warn-level-tag" :class="isLevel2 ? 'lvl-2' : 'lvl-1'">
            {{ levelText }}
          </span>
          <span class="warn-title">室内环境云端实时预警</span>
        </div>
      </template>

      <div class="warnBox">
        <div class="warn-reason-banner" :class="isLevel2 ? 'banner-2' : 'banner-1'">
          {{ data.alertReason || '触发环境监测阈值告警，请及时通风排查' }}
        </div>
        <ul>
          <li><label>监测设备：</label>{{ data.deviceName || data.iotId || '--' }}</li>
          <li><label>接入点位：</label>{{ data.accessLocation || data.deviceDescription || '--' }}</li>
          <li><label>监测参数：</label>{{ data.functionName || '--' }}</li>
          <li>
            <label>当前数值：</label>
            <strong :class="isLevel2 ? 'val-2' : 'val-1'">{{ data.dataValue || '--' }}</strong>
          </li>
          <li><label>触发时间：</label>{{ data.alarmTime || '--' }}</li>
        </ul>
        <div class="time">{{ time }} 秒后弹窗自动关闭</div>
      </div>

      <template #footer>
        <div class="dialog-footer">
          <el-button class="bt-grey" @click="handleClose">稍后处理</el-button>
          <el-button type="primary" @click="handleSubmit">前往报警中心</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';

const props = defineProps({
  visible: {
    type: Boolean,
    default: false,
  },
  data: {
    type: Object,
    default: () => ({}),
  },
});

const emit = defineEmits(['handleClose', 'handleSubmit']);
const dialogVisible = ref(false);
const timer = ref(null);
const time = ref(12);

const isLevel2 = computed(
  () => Number(props.data?.alertLevel) >= 2 || Number(props.data?.alertDataType) === 3
);

const levelText = computed(() => {
  if (Number(props.data?.alertDataType) === 3) return '设备离线告警';
  return isLevel2.value ? '二级告警' : '一级预警';
});

const clearCountdown = () => {
  if (timer.value) {
    clearInterval(timer.value);
    timer.value = null;
  }
};

watch(
  () => props.visible,
  (newVal) => {
    dialogVisible.value = newVal;
    clearCountdown();
    if (newVal) {
      time.value = 12;
      timer.value = setInterval(() => {
        if (time.value > 1) {
          time.value -= 1;
        } else {
          clearCountdown();
          emit('handleClose');
        }
      }, 1000);
    }
  }
);

onMounted(() => {
  dialogVisible.value = props.visible;
});

onBeforeUnmount(() => {
  clearCountdown();
});

const handleClose = () => {
  clearCountdown();
  emit('handleClose');
};

const handleSubmit = () => {
  clearCountdown();
  emit('handleSubmit');
};
</script>

<style lang="scss" scoped>
.warn-header {
  display: flex;
  align-items: center;
  gap: 10px;
}

.warn-title {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
}

.warn-level-tag {
  font-size: 12px;
  font-weight: 700;
  padding: 2px 10px;
  border-radius: 999px;

  &.lvl-1 {
    background: #fffbeb;
    color: #b45309;
    border: 1px solid #fde68a;
  }

  &.lvl-2 {
    background: #fef2f2;
    color: #b91c1c;
    border: 1px solid #fecaca;
  }
}

.warn-reason-banner {
  padding: 10px 14px;
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.5;
  margin-bottom: 14px;

  &.banner-1 {
    background: #fffbeb;
    color: #92400e;
    border-left: 3px solid #f59e0b;
  }

  &.banner-2 {
    background: #fef2f2;
    color: #991b1b;
    border-left: 3px solid #ef4444;
  }
}

.warnBox {
  ul {
    list-style: none;
    padding: 0;
    margin: 0 0 12px;
    display: grid;
    gap: 8px;
    font-size: 13px;
    color: #334155;

    label {
      color: #64748b;
      display: inline-block;
      width: 78px;
    }
  }

  .val-1 {
    color: #d97706;
    font-family: 'JetBrains Mono', Consolas, monospace;
  }

  .val-2 {
    color: #dc2626;
    font-family: 'JetBrains Mono', Consolas, monospace;
  }

  .time {
    font-size: 12px;
    color: #94a3b8;
    text-align: right;
  }
}
</style>
