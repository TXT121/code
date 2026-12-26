<template>
  <div
    :class="classObj"
    class="app-wrapper"
    :style="{ '--current-color': theme }"
  >
    <div
      v-if="device === 'mobile' && sidebar.opened"
      class="drawer-bg"
      @click="handleClickOutside"
    />
    <sidebar v-if="!sidebar.hide" class="sidebar-container" />
    <div
      :class="{ hasTagsView: needTagsView, sidebarHide: sidebar.hide }"
      class="main-container"
    >
      <div :class="{ 'fixed-header': fixedHeader }">
        <navbar @setLayout="setLayout" />
        <tags-view v-if="needTagsView" />
      </div>
      <app-main />
      <settings ref="settingRef" />
    </div>
  </div>
  <!-- 实时双级预警弹窗 -->
  <Warn
    :visible="visibleWarn"
    :data="warnData"
    @handleSubmit="handleSubmit"
    @handleClose="handleWarnClose"
  ></Warn>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch, watchEffect } from 'vue';
import { useRouter } from 'vue-router';
import { useWindowSize } from '@vueuse/core';
import { ElNotification } from 'element-plus';
import Sidebar from './components/Sidebar/index.vue';
import Warn from '@/components/warn/index.vue';
import { AppMain, Navbar, Settings, TagsView } from './components';

import useAppStore from '@/store/modules/app';
import useSettingsStore from '@/store/modules/settings';
import useUserStore from '@/store/modules/user';

const router = useRouter();
const settingsStore = useSettingsStore();
const userStore = useUserStore();
const theme = computed(() => settingsStore.theme);
const sidebar = computed(() => useAppStore().sidebar);
const device = computed(() => useAppStore().device);
const needTagsView = computed(() => settingsStore.tagsView);
const fixedHeader = computed(() => settingsStore.fixedHeader);

const classObj = computed(() => ({
  hideSidebar: !sidebar.value.opened,
  openSidebar: sidebar.value.opened,
  withoutAnimation: sidebar.value.withoutAnimation,
  mobile: device.value === 'mobile',
}));

const { width } = useWindowSize();
const WIDTH = 992;
const visibleWarn = ref(false);

watchEffect(() => {
  if (device.value === 'mobile' && sidebar.value.opened) {
    useAppStore().closeSideBar({ withoutAnimation: false });
  }
  if (width.value - 1 < WIDTH) {
    useAppStore().toggleDevice('mobile');
    useAppStore().closeSideBar({ withoutAnimation: true });
  } else {
    useAppStore().toggleDevice('desktop');
  }
});

function handleClickOutside() {
  useAppStore().closeSideBar({ withoutAnimation: false });
}

const settingRef = ref(null);
function setLayout() {
  settingRef.value.openSetting();
}

const socket = ref(null);
const warnData = ref({});
let reconnectTimer = null;
let manualClosing = false;

const buildSocketUrl = (uid) => {
  const configured = import.meta.env.VITE_APP_SOCKET_URL;
  if (configured && configured.trim()) {
    return `${configured.replace(/\/$/, '')}/ws/${uid}`;
  }
  const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${proto}//${window.location.host}/ws/${uid}`;
};

const connectWebSocket = (uid) => {
  if (!uid) return;
  if (socket.value && (socket.value.readyState === WebSocket.OPEN || socket.value.readyState === WebSocket.CONNECTING)) {
    return;
  }
  const url = buildSocketUrl(uid);
  try {
    const ws = new WebSocket(url);
    socket.value = ws;

    ws.onmessage = (event) => {
      try {
        const res = JSON.parse(event.data);
        warnData.value = res;
        if (res.notifyType === 1) {
          const isLevel2 = Number(res.alertLevel) >= 2 || Number(res.alertDataType) === 3;
          ElNotification({
            title: isLevel2 ? '二级严重告警' : '一级关注预警',
            message: res.alertReason || `${res.deviceName || res.iotId} · ${res.functionName}: ${res.dataValue}`,
            type: isLevel2 ? 'error' : 'warning',
            duration: 8000,
            onClick: () => {
              router.push('/intelligence/alertData');
            }
          });
          visibleWarn.value = true;
        }
      } catch (e) {
        console.warn('解析 WebSocket 告警消息失败', e);
      }
    };

    ws.onclose = () => {
      socket.value = null;
      if (!manualClosing && userStore.id) {
        if (reconnectTimer) clearTimeout(reconnectTimer);
        reconnectTimer = setTimeout(() => {
          connectWebSocket(userStore.id);
        }, 5000);
      }
    };

    ws.onerror = () => {
      ws.close();
    };
  } catch (e) {
    console.warn('WebSocket 初始化失败', e);
  }
};

watch(
  () => userStore.id,
  (uid) => {
    if (uid) {
      connectWebSocket(uid);
    }
  },
  { immediate: true }
);

onBeforeUnmount(() => {
  manualClosing = true;
  if (reconnectTimer) clearTimeout(reconnectTimer);
  if (socket.value) {
    socket.value.close();
    socket.value = null;
  }
});

const handleWarnClose = () => {
  visibleWarn.value = false;
};

const handleSubmit = () => {
  visibleWarn.value = false;
  router.push('/intelligence/alertData');
};
</script>

<style lang="scss" scoped>
@import '@/assets/styles/mixin.scss';
@import '@/assets/styles/variables.module.scss';

.app-wrapper {
  @include clearfix;
  position: relative;
  height: 100%;
  width: 100%;

  &.mobile.openSidebar {
    position: fixed;
    top: 0;
  }
}

.drawer-bg {
  background: #000;
  opacity: 0.3;
  width: 100%;
  top: 0;
  height: 100%;
  position: absolute;
  z-index: 999;
}

.fixed-header {
  position: fixed;
  top: 0;
  right: 0;
  z-index: 9;
  width: calc(100% - #{$base-sidebar-width});
  transition: width 0.28s;
}

.hideSidebar .fixed-header {
  width: calc(100% - 54px);
}

.sidebarHide .fixed-header {
  width: 100%;
}

.mobile .fixed-header {
  width: 100%;
}
</style>
