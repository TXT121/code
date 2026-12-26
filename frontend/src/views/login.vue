<template>
  <div class="login">
    <div class="login-grid-bg" aria-hidden="true"></div>
    <div class="login-glow login-glow-1" aria-hidden="true"></div>
    <div class="login-glow login-glow-2" aria-hidden="true"></div>

    <div class="login-shell">
      <!-- 左侧：环境监测系统介绍面板 -->
      <section class="hero-panel">
        <div class="hero-badge">
          <span class="pulse-dot"></span>
          <span>GB/T 18883—2022 室内空气质量标准</span>
        </div>

        <div class="hero-brand">
          <div class="hero-emblem" aria-hidden="true">
            <svg viewBox="0 0 40 40" width="40" height="40" fill="none" xmlns="http://www.w3.org/2000/svg">
              <rect x="2" y="2" width="36" height="36" rx="10" fill="#14B8A6" fill-opacity="0.16" stroke="#2DD4BF" stroke-width="1.5" />
              <path d="M8 22H13L16 14L20.5 27L24.5 18L27 22H32" stroke="#2DD4BF" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
              <circle cx="30.5" cy="10.5" r="2.5" fill="#38BDF8" />
            </svg>
          </div>
          <div>
            <h1 class="hero-title">室内环境监测与云端预警平台</h1>
            <p class="hero-sub">Indoor Environment Telemetry & Cloud Early-Warning System</p>
          </div>
        </div>

        <p class="hero-desc">
          面向宿舍、教室、办公室及实训机房等室内微环境，融合 STM32 多传感器采集、OneNET 物联网接入与滑动窗口分级预警算法，实现异常秒级识别与 AI 环境智能诊断。
        </p>

        <div class="sensor-pills">
          <div class="sensor-pill">
            <span class="pill-name">温度</span>
            <span class="pill-chip">SHT30 · I2C</span>
          </div>
          <div class="sensor-pill">
            <span class="pill-name">相对湿度</span>
            <span class="pill-chip">SHT30 · I2C</span>
          </div>
          <div class="sensor-pill">
            <span class="pill-name">PM2.5</span>
            <span class="pill-chip">PMS5003 · UART</span>
          </div>
          <div class="sensor-pill">
            <span class="pill-name">甲醛 HCHO</span>
            <span class="pill-chip">ZE08-CH2O · ADC</span>
          </div>
          <div class="sensor-pill">
            <span class="pill-name">二氧化碳 CO₂</span>
            <span class="pill-chip">MH-Z19C · UART</span>
          </div>
          <div class="sensor-pill">
            <span class="pill-name">环境噪声</span>
            <span class="pill-chip">MAX9814 · ADC</span>
          </div>
        </div>

        <div class="arch-tags">
          <span>STM32 + ESP8266</span>
          <span>OneNET MQTT</span>
          <span>JDK 21 + Spring Boot 3</span>
          <span>Redis 滑动窗防误报</span>
          <span>Spring AI 诊断</span>
        </div>
      </section>

      <!-- 右侧：登录表单卡片 -->
      <section class="form-panel">
        <el-form ref="loginRef" :model="loginForm" :rules="loginRules" class="login-form">
          <div class="form-header">
            <span class="form-kicker">CONSOLE ACCESS</span>
            <h3 class="title">管理员登录</h3>
            <p class="subtitle">登录控制台以查看实时监测点位、预警规则与历史趋势</p>
          </div>

          <el-form-item prop="username">
            <el-input
              v-model="loginForm.username"
              type="text"
              size="large"
              auto-complete="off"
              placeholder="请输入账号"
            >
              <template #prefix><svg-icon icon-class="user" class="el-input__icon input-icon" /></template>
            </el-input>
          </el-form-item>

          <el-form-item prop="password">
            <el-input
              v-model="loginForm.password"
              type="password"
              size="large"
              auto-complete="off"
              placeholder="请输入密码"
              show-password
              @keyup.enter="handleLogin"
            >
              <template #prefix><svg-icon icon-class="password" class="el-input__icon input-icon" /></template>
            </el-input>
          </el-form-item>

          <el-form-item prop="code" v-if="captchaEnabled">
            <div class="captcha-row">
              <el-input
                v-model="loginForm.code"
                size="large"
                auto-complete="off"
                placeholder="请输入验证码"
                class="captcha-input"
                @keyup.enter="handleLogin"
              >
                <template #prefix><svg-icon icon-class="validCode" class="el-input__icon input-icon" /></template>
              </el-input>
              <div class="login-code" title="点击刷新验证码">
                <img :src="codeUrl" @click="getCode" class="login-code-img" alt="验证码" />
              </div>
            </div>
          </el-form-item>

          <div class="form-options">
            <el-checkbox v-model="loginForm.rememberMe">记住密码</el-checkbox>
            <router-link v-if="register" class="link-type" :to="'/register'">立即注册</router-link>
          </div>

          <el-form-item style="width:100%; margin-bottom: 8px;">
            <el-button
              :loading="loading"
              size="large"
              type="primary"
              class="login-submit-btn"
              @click.prevent="handleLogin"
            >
              <span v-if="!loading">进入监测控制台</span>
              <span v-else>正在验证身份...</span>
            </el-button>
          </el-form-item>
        </el-form>
      </section>
    </div>

    <!-- 底部 -->
    <div class="el-login-footer">
      <span>室内环境监测与云端预警系统 · 基于 JDK 21 + Spring Boot 3 + Vue 3</span>
    </div>
  </div>
</template>

<script setup>
import { getCodeImg } from "@/api/login";
import Cookies from "js-cookie";
import { encrypt, decrypt } from "@/utils/jsencrypt";
import useUserStore from '@/store/modules/user'

const userStore = useUserStore()
const route = useRoute();
const router = useRouter();
const { proxy } = getCurrentInstance();

const loginForm = ref({
  username: "admin",
  password: "admin123",
  rememberMe: false,
  code: "",
  uuid: ""
});

const loginRules = {
  username: [{ required: true, trigger: "blur", message: "请输入您的账号" }],
  password: [{ required: true, trigger: "blur", message: "请输入您的密码" }],
  code: [{ required: true, trigger: "change", message: "请输入验证码" }]
};

const codeUrl = ref("");
const loading = ref(false);
// 验证码开关
const captchaEnabled = ref(true);
// 注册开关
const register = ref(false);
const redirect = ref(undefined);

watch(route, (newRoute) => {
  redirect.value = newRoute.query && newRoute.query.redirect;
}, { immediate: true });

function handleLogin() {
  proxy.$refs.loginRef.validate(valid => {
    if (valid) {
      loading.value = true;
      if (loginForm.value.rememberMe) {
        Cookies.set("username", loginForm.value.username, { expires: 30 });
        Cookies.set("password", encrypt(loginForm.value.password), { expires: 30 });
        Cookies.set("rememberMe", loginForm.value.rememberMe, { expires: 30 });
      } else {
        Cookies.remove("username");
        Cookies.remove("password");
        Cookies.remove("rememberMe");
      }
      userStore.login(loginForm.value).then(() => {
        const query = route.query;
        const otherQueryParams = Object.keys(query).reduce((acc, cur) => {
          if (cur !== "redirect") {
            acc[cur] = query[cur];
          }
          return acc;
        }, {});
        router.push({ path: redirect.value || "/", query: otherQueryParams });
      }).catch(() => {
        loading.value = false;
        if (captchaEnabled.value) {
          getCode();
        }
      });
    }
  });
}

function getCode() {
  getCodeImg().then(res => {
    captchaEnabled.value = res.captchaEnabled === undefined ? true : res.captchaEnabled;
    if (captchaEnabled.value) {
      codeUrl.value = "data:image/gif;base64," + res.img;
      loginForm.value.uuid = res.uuid;
    }
  });
}

function getCookie() {
  const username = Cookies.get("username");
  const password = Cookies.get("password");
  const rememberMe = Cookies.get("rememberMe");
  loginForm.value = {
    username: username === undefined ? loginForm.value.username : username,
    password: password === undefined ? loginForm.value.password : decrypt(password),
    rememberMe: rememberMe === undefined ? false : Boolean(rememberMe)
  };
}

getCode();
getCookie();
</script>

<style lang='scss' scoped>
.login {
  position: relative;
  display: flex;
  justify-content: center;
  align-items: center;
  min-height: 100%;
  padding: 32px 24px 56px;
  overflow: hidden;
  background: linear-gradient(135deg, #061518 0%, #0b262c 48%, #091d24 100%);
}

.login-grid-bg {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(45, 212, 191, 0.05) 1px, transparent 1px),
    linear-gradient(90deg, rgba(45, 212, 191, 0.05) 1px, transparent 1px);
  background-size: 36px 36px;
  pointer-events: none;
}

.login-glow {
  position: absolute;
  border-radius: 50%;
  filter: blur(80px);
  pointer-events: none;
}

.login-glow-1 {
  width: 420px;
  height: 420px;
  top: -120px;
  left: -80px;
  background: rgba(13, 148, 136, 0.28);
}

.login-glow-2 {
  width: 360px;
  height: 360px;
  right: -80px;
  bottom: -100px;
  background: rgba(56, 189, 248, 0.16);
}

.login-shell {
  position: relative;
  z-index: 2;
  display: grid;
  grid-template-columns: 1.15fr 410px;
  gap: 44px;
  align-items: center;
  width: 100%;
  max-width: 1080px;
}

.hero-panel {
  color: #e6f4f1;
  padding: 12px 8px;
}

.hero-badge {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 14px;
  border-radius: 999px;
  font-size: 12px;
  letter-spacing: 0.4px;
  color: #5eead4;
  background: rgba(13, 148, 136, 0.16);
  border: 1px solid rgba(45, 212, 191, 0.3);
  margin-bottom: 22px;
}

.pulse-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #2dd4bf;
  box-shadow: 0 0 0 0 rgba(45, 212, 191, 0.7);
  animation: pulseRing 2s infinite;
}

@keyframes pulseRing {
  0% { box-shadow: 0 0 0 0 rgba(45, 212, 191, 0.7); }
  70% { box-shadow: 0 0 0 8px rgba(45, 212, 191, 0); }
  100% { box-shadow: 0 0 0 0 rgba(45, 212, 191, 0); }
}

.hero-brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 16px;
}

.hero-emblem {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
}

.hero-title {
  margin: 0;
  font-size: 28px;
  font-weight: 700;
  line-height: 1.25;
  letter-spacing: 0.4px;
  color: #ffffff;
}

.hero-sub {
  margin: 4px 0 0;
  font-size: 12px;
  letter-spacing: 1px;
  text-transform: uppercase;
  color: #7dd3fc;
  font-family: Consolas, Monaco, monospace;
}

.hero-desc {
  margin: 0 0 24px;
  font-size: 14px;
  line-height: 1.75;
  color: rgba(226, 242, 240, 0.78);
  max-width: 540px;
}

.sensor-pills {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 22px;
}

.sensor-pill {
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.045);
  border: 1px solid rgba(94, 234, 212, 0.16);
  display: flex;
  flex-direction: column;
  gap: 3px;

  .pill-name {
    font-size: 13px;
    font-weight: 600;
    color: #f0fdfa;
  }

  .pill-chip {
    font-size: 11px;
    color: #94a3b8;
    font-family: Consolas, Monaco, monospace;
  }
}

.arch-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;

  span {
    font-size: 12px;
    padding: 4px 10px;
    border-radius: 6px;
    color: #cbd5e1;
    background: rgba(15, 23, 42, 0.55);
    border: 1px solid rgba(148, 163, 184, 0.2);
  }
}

.form-panel {
  width: 100%;
}

.login-form {
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.98);
  padding: 32px 28px 24px;
  box-shadow: 0 24px 60px rgba(2, 12, 16, 0.45);
  border: 1px solid rgba(226, 236, 238, 0.9);

  .el-input {
    height: 42px;
    :deep(.el-input__wrapper) {
      border-radius: 8px;
      box-shadow: 0 0 0 1px #dce7e9 inset;
    }
    :deep(.el-input__wrapper.is-focus) {
      box-shadow: 0 0 0 1px #0d9488 inset;
    }
  }

  .input-icon {
    height: 39px;
    width: 14px;
    margin-left: 0;
    color: #64748b;
  }
}

.form-header {
  margin-bottom: 22px;

  .form-kicker {
    display: inline-block;
    font-size: 11px;
    font-weight: 700;
    letter-spacing: 1.4px;
    color: #0d9488;
    font-family: Consolas, Monaco, monospace;
    margin-bottom: 4px;
  }

  .title {
    margin: 0;
    font-size: 22px;
    font-weight: 700;
    color: #0f172a;
  }

  .subtitle {
    margin: 6px 0 0;
    font-size: 13px;
    color: #64748b;
  }
}

.captcha-row {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;

  .captcha-input {
    flex: 1;
  }
}

.login-code {
  width: 120px;
  height: 42px;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid #dce7e9;
  flex-shrink: 0;
  background: #f8fafc;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    cursor: pointer;
    display: block;
  }
}

.form-options {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 0 0 20px;

  .link-type {
    font-size: 13px;
    color: #0d9488;
  }
}

.login-submit-btn {
  width: 100%;
  height: 44px;
  border-radius: 8px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.5px;
  background: linear-gradient(135deg, #0d9488 0%, #0f766e 100%);
  border: none;

  &:hover,
  &:focus {
    background: linear-gradient(135deg, #14b8a6 0%, #0d9488 100%);
  }
}

.el-login-footer {
  position: fixed;
  bottom: 0;
  left: 0;
  width: 100%;
  height: 40px;
  line-height: 40px;
  text-align: center;
  color: rgba(226, 242, 240, 0.55);
  font-size: 12px;
  letter-spacing: 0.4px;
  z-index: 2;
}

@media (max-width: 920px) {
  .login-shell {
    grid-template-columns: 1fr;
    max-width: 420px;
  }

  .hero-panel {
    display: none;
  }
}
</style>
