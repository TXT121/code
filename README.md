# 智境云测 · 基于物联网与 AI 的室内环境监测与云端预警系统

依据 **《室内空气质量标准》（GB/T 18883—2022）** 打造的「自制 STM32 六传感器终端 ⇄ 中国移动 OneNET 云平台 ⇄ Spring Boot 3 高并发后端 ⇄ Vue 3 大屏」端云一体化室内环境监测与云端预警系统。

---

## 系统总体架构

```text
┌─────────────────────────────────────────────────────────────────────────┐
│ 【硬件终端层】 firmware/  (STM32F103 + Keil MDK 5 / HAL 库)              │
│  6 类传感器(SHT30/PMS5003/ZE08-CH2O/MH-Z19C/MAX9814) + ST7735 彩屏       │
│  W25Q64 环形队列断网 700+ 条零丢包补传 + ESP-01S 原生 MQTT 3.1.1 协议栈    │
└──────────────────────────┬────────────────────────▲─────────────────────┘
                    MQTT 上报 6 项物模型        MQTT 下发新阈值 + set_reply 回执
                           ▼                        │
┌───────────────────────────────────────────────────┴─────────────────────┐
│ 【物联网云平台】 中国移动 OneNET Studio                                   │
│  接入硬件 MQTT 连接、托管物模型最新属性、转发远程阈值控制指令                 │
└──────────────────────────┬────────────────────────▲─────────────────────┘
         OpenAPI 增量拉取 / Webhook 推送        set-device-property 下发
                           ▼                        │
┌───────────────────────────────────────────────────┴─────────────────────┐
│ 【Java 后端服务】 backend/  (JDK 21 + Spring Boot 3.3.6 + RuoYi 3.8)     │
│  MyBatis-Plus 3.5.7 · MySQL 8.0 · Redis 7 · Quartz · WebSocket          │
│  ① OneNET 双向桥接 ② 高并发异步削峰落库 ③ 双级滑动窗预警 ④ AI 诊断降级      │
└──────────────────────────┬────────────────────────▲─────────────────────┘
          REST API + WebSocket 实时推告警       查看大屏 / 下发阈值 / AI 诊断
                           ▼                        │
┌───────────────────────────────────────────────────┴─────────────────────┐
│ 【前端大屏 & 部署】 frontend/  (Vue 3 + Element Plus + ECharts 5)        │
│  总控台大屏 + 390px 手机仿真预览抽屉 + Docker Compose / Nginx WebSocket 反代 │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## 核心特性

- **OneNET 真云端双向桥接与端云真机闭环**：
  - 后端 `OneNetCloudBridgeService` 基于 JDK 21 原生 `HttpClient` + **`HMAC-SHA1` 动态签权 Token**，独立守护调度线程增量拉取最新属性（时间戳去重保真 60s 离线检测），远程阈值下发调用 `set-device-property` 经 MQTT 实时到达硬件并接收 `set_reply` 回执；
  - 终端侧在 1MB `ESP-01S` 仅支持基础 AT TCP 固件限制下，于 STM32 端实现零 `malloc` 原生 **MQTT 3.1.1** 状态机直连 OneNET；搭配 **W25Q64 环形队列**（NOR Flash `1→0` 就地标记已补传）实现断网 700+ 条零丢包补传与阈值掉电保存。
- **高并发物联网削峰落库管道**：60s 本地 `ConcurrentHashMap` 元数据缓存（配套 `evictDeviceCache(iotId, deviceName)` 双键淘汰）+ Redis Pipeline 单次 RTT 写快照 Hash 与心跳 ZSet + 有界 `ArrayBlockingQueue(20000)` + 双隔离 `ThreadPoolExecutor`（落库池 `CallerRunsPolicy` / 预警池 `DiscardOldestPolicy`）+ MySQL `rewriteBatchedStatements=true` 200 条攒批 + 15s 在线更新节流与 `@PreDestroy` 停机排空。
- **双级阈值防误报与 60s 离线巡检**：基于 Redis ZSet 10s 滑动时间窗（`ZADD` 拼接原子序列防同值覆盖 + 正常样本即时清窗）拦截瞬时毛刺，支持一级预警沉默期内二级告警穿透升级、Quartz 30s 周期心跳超时巡检与线程安全 `WebSocketServer` 弹窗处置。
- **AI 24 小时室内环境诊断与超时降级**：聚合 Redis 快照、24h 历史统计与告警记录生成结构化报告与 ECharts 六维雷达图；基于 JDK 21 `HttpClient`（3s 建连 / 8s 超时）对接 OpenAI 兼容大模型，未配置 Key 或断网时无缝降级至 GB/T 18883 专家规则引擎。
- **免微信 AppID 双模移动端接口**：支持 `wechat.mock-login=true` 体验模式直接签发标准 JWT（`MemberInterceptor` `afterCompletion` 清理 `ThreadLocal`），并在后台内置 390px 移动端仿真预览抽屉。

---

## OneNET Studio 真机在线实测

![OneNET Studio 真机在线属性](docs/screenshots/onenet_live_online.png)

---

## 本机实测 A/B 压测对比（50 并发，300 次请求/阶段）

| 接入方案 | 吞吐量 (QPS) | 传感器记录写入速率 | 平均 RT | P95 RT | P99 RT |
| --- | ---: | ---: | ---: | ---: | ---: |
| 同步直写基线 (`/iot/onenet/notify/sync`) | 32.6 req/s | 195.8 条/s | 1496.90 ms | 5714.16 ms | 5826.76 ms |
| 异步批量链路 (`/iot/onenet/notify`) | **819.5 req/s** | **4917.2 条/s** | **50.31 ms** | **103.01 ms** | **118.34 ms** |

---

## 快速启动

### 1. 配置本地凭据（首次拉取后必做）
- **后端**：复制 `backend/zzyl-admin/src/main/resources/application-local.example.yml` 为 `application-local.yml`，填入本地 MySQL / Redis 密码以及可选的 OneNET / 大模型 API 凭据（该文件已加入 `.gitignore`）。
- **固件**：复制 `firmware/Core/Inc/app_config.example.h` 为 `firmware/Core/Inc/app_config.h`，填入 Wi-Fi 与 OneNET 设备 Token（详见 [firmware/README.md](firmware/README.md)）。

### 2. 本地开发运行
1. **初始化数据库**：依次执行 `sql/` 目录下的 4 个 SQL 脚本（创建 `ry-zzyl` 库及初始化点位与 16 条国标规则）。
2. **启动后端**：使用 JDK 21 运行 `com.zzyl.RuoYiApplication`（默认端口 `8080`，会自动加载可选的 `application-local.yml`）。
3. **启动前端**：
   ```bash
   cd frontend
   npm install
   npm run dev   # 访问 http://localhost:8001 （admin / admin123）
   ```
4. **模拟 STM32 节点上报与压测**：
   ```bash
   python -X utf8 scripts/simulate_stm32_nodes.py --mode simulate --base-url http://127.0.0.1:8080 --interval 5
   python -X utf8 scripts/simulate_stm32_nodes.py --mode benchmark --base-url http://127.0.0.1:8080 --threads 50 --requests 300
   ```

### 3. Docker Compose 全栈一键部署
```bash
cd backend && mvn -o test-compile package -DskipTests && cd ..
cp .env.example .env   # 修改其中的数据库、Redis 与 JWT 密码
docker compose up -d --build
```
访问 `http://<服务器IP>/` 即可自动初始化数据库并启动完整前后端服务。

---

## 工程文档导航
- [阶段 1：架构升级与业务裁剪原理说明](docs/阶段1-架构升级与业务裁剪原理说明.md)
- [阶段 2：点位模型与设备管理原理说明](docs/阶段2-点位模型与设备管理原理说明.md)
- [阶段 3：高并发数据接入与异步批量落库原理说明](docs/阶段3-高并发数据接入与异步批量落库原理说明.md)
- [阶段 4：双级预警与滑动窗防误报原理说明](docs/阶段4-双级预警与滑动窗防误报原理说明.md)
- [阶段 5：AI 环境诊断与移动端免微信联调原理说明](docs/阶段5-AI环境诊断与移动端免微信联调原理说明.md)
- [阶段 6：Docker 全栈部署与毕设简历交付总览](docs/阶段6-Docker全栈部署与毕设简历交付总览.md)
- [STM32 与 OneNET 硬件接入协议规范](docs/STM32与OneNET硬件接入协议规范.md)
- [硬件端设计 BOM 引脚与联调计划](docs/硬件端设计BOM引脚与联调计划.md)
- [STM32 固件工程说明](firmware/README.md)

---

## 关于包名说明
本项目基于开源若依（RuoYi 3.8）多模块脚手架进行深度架构升级与业务重构（含 JDK 21 / Spring Boot 3 迁移、旧业务裁剪、端云双向桥接与高并发接入引擎），为保持既有模块依赖与数据库映射稳定，底层包名沿用脚手架前缀 `com.zzyl`。
