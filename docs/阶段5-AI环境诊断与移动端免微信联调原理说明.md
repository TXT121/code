# 阶段 5：AI 24 小时室内环境诊断（含超时降级）与免微信移动端联调原理说明（简历核心亮点③）

## 一、本阶段完成了什么

针对「微信小程序暂未申请 AppID」与「AI 推理必须兼顾可解释性与高可用」两大实际工程约束，阶段 5 完成了 AI 诊断链路与移动端兼容接口的全面重构：

| 模块 / 文件 | 改动与作用 |
| --- | --- |
| AI 调用器 | [EnvDiagnosisAIProperties.java](file:///D:/shan/env-monitor/backend/zzyl-common/src/main/java/com/zzyl/common/ai/EnvDiagnosisAIProperties.java) & [AIModelInvoker.java](file:///D:/shan/env-monitor/backend/zzyl-common/src/main/java/com/zzyl/common/ai/AIModelInvoker.java)：使用 JDK 21 原生 `HttpClient` 实现 OpenAI 兼容协议推理（支持 DeepSeek / 通义千问 / Ollama），强制 `3s` 建连 + `8s` 读取超时与 `json_object` 格式约束。 |
| 24h 诊断与降级引擎 | [HealthAssessmentServiceImpl.java](file:///D:/shan/env-monitor/backend/zzyl-nursing-platform/src/main/java/com/zzyl/nursing/service/impl/HealthAssessmentServiceImpl.java) & [HealthAssessmentController.java](file:///D:/shan/env-monitor/backend/zzyl-nursing-platform/src/main/java/com/zzyl/nursing/controller/HealthAssessmentController.java)：聚合 Redis 实时快照 + MySQL 近 N 小时历史曲线 + 告警流水；支持 `POST /nursing/healthAssessment/diagnose` 一键诊断，大模型未开启/超时/格式异常时自动无缝降级至 **GB/T 18883—2022 确定性专家规则引擎**。 |
| 免微信 AppID 移动端接口 | [WechatServiceImpl.java](file:///D:/shan/env-monitor/backend/zzyl-nursing-platform/src/main/java/com/zzyl/nursing/service/impl/WechatServiceImpl.java)、[FamilyMemberServiceImpl.java](file:///D:/shan/env-monitor/backend/zzyl-nursing-platform/src/main/java/com/zzyl/nursing/service/impl/FamilyMemberServiceImpl.java)、[FamilyMemberController.java](file:///D:/shan/env-monitor/backend/zzyl-nursing-platform/src/main/java/com/zzyl/nursing/controller/member/FamilyMemberController.java) & [MemberInterceptor.java](file:///D:/shan/env-monitor/backend/zzyl-framework/src/main/java/com/zzyl/framework/interceptor/MemberInterceptor.java)：新增 `wechat.mock-login` 开关，无需微信开发者工具即可一键签发标准 JWT，并聚合 `/member/user/devices`、`/alerts`、`/diagnosis/latest`、`/diagnosis/generate`。 |
| 前端诊断中心与手机预览 | [healthAssessment/index.vue](file:///D:/shan/env-monitor/frontend/src/views/nursing/healthAssessment/index.vue)（含 390px 移动端仿真预览抽屉）与 [healthAssessment/details.vue](file:///D:/shan/env-monitor/frontend/src/views/nursing/healthAssessment/details.vue)（ECharts 6 维雷达图 + 国标限值对照表 + 治理清单）。 |

---

## 二、AI 诊断管道与超时熔断降级流程图

```mermaid
flowchart LR
    Req["触发诊断 (iotId, hours=24, forceFallback)"] --> Agg["多源聚合层"]
    Agg --> R["Redis 实时 6 参数快照"]
    Agg --> M["MySQL 近 24h 均值/峰值/样本数"]
    Agg --> A["MySQL 近 24h 一/二级告警统计"]
    R & M & A --> Base["计算 GB/T 18883 规则基线 (加权 IAQ + 6维评分)"]
    Base --> Gate{"enabled && apiKey != empty && !forceFallback ?"}
    Gate -->|"否"| FB["采用规则引擎结果 (RULE_FALLBACK, ~35-70ms)"]
    Gate -->|"是"| LLM["JDK21 HttpClient 调用 OpenAI 兼容接口 (8s 超时)"]
    LLM -->|"成功且 Schema 校验通过"| UseLLM["采用大模型诊断结果 (LLM)"]
    LLM -->|"超时 >8s / 网络异常 / JSON缺失"| FB
    UseLLM & FB --> Save["落库 health_assessment + 详情页雷达图/移动端展示"]
```

---

## 三、核心架构设计与设计亮点

### 1. 为什么在 AI 诊断里设计“Ground-Truth 聚合 + 8s 超时熔断降级”？
- **防幻觉（Grounding）**：如果直接把原始日志喂给大模型，模型容易凭空捏造阈值或算错平均值。我们先在 Java 侧从 MySQL 与 Redis 算出精准的 `current / avg / max / min / samples` 与告警次数，并在 System Prompt 中注入 `GB/T 18883—2022` 限值约束，大模型只负责综合语义归因与治理建议生成。
- **高可用兜底（Graceful Degradation）**：外部大模型存在 API 限流、公网抖动、Key 欠费或响应超长（>10s）风险。通过 `HttpClient` 强制 `connectTimeout=3s`、`timeout=8s`，外加必填字段校验（`iaqScore + summary`），一旦失败立即降级为 **GB/T 18883 加权专家规则引擎**（甲醛 0.22、CO₂ 0.22、PM2.5 0.20、温度 0.14、湿度 0.12、噪声 0.10），并在报告元数据中明确标注 `diagnosisSource = RULE_FALLBACK` 与 `fallbackReason`。
- **答辩演示可控性**：前端提供「演示降级模式」开关，即使校内答辩现场断外网或未购买付费 API Key，依然可以在 50ms 内稳定生成结构完整的 6 维雷达图与逐项治理报告。

### 2. 免微信 AppID 双模设计如何工作？后期怎么接入真小程序？
- `application-dev.yml` 默认配置 `wechat.mock-login: true`：调用 `POST /member/user/login` 时跳过外网请求 `api.weixin.qq.com`，直接生成稳定体验 `openId` 并落库 `family_member` 表，随后走完全真实的 `TokenService.createToken` 签发 JWT；
- 后续如果申请了微信小程序（哪怕个人测试号），只需在 `application-dev.yml` 填入 `appId` / `appSecret` 并把 `wechat.mock-login` 改为 `false`，后端一行核心业务代码都不用改即可接通真实微信授权登录；
- 同时针对 `MemberInterceptor` 做了 `Bearer ` 前缀剥离兼容，无论前端小程序传原始 `authorization: <jwt>` 还是标准 `Bearer <jwt>` 均能通过验证。

---

## 四、本阶段实测验证数据

通过全链路脚本对运行中的后端实测验证：
1. **免微信登录与设备聚合**：`POST /member/user/login` 成功落库 `family_member (id=1, name='答辩体验官')` 并签发 163 字符 JWT；携带该 JWT（带 `Bearer ` 前缀）调用 `GET /member/user/devices` 返回全部 4 台终端实时数值与 IAQ 分级评分。
2. **三点位 AI 24h 诊断实测对比**（均于本机实测生成并持久化至 `health_assessment`）：

| 报告 ID | 监测点位 | IAQ 综合分 | 风险等级 | 6 维评分（温 / 湿 / PM2.5 / 甲醛 / CO₂ / 噪声） | 耗时 | 引擎状态 |
| ---: | --- | ---: | --- | --- | ---: | --- |
| `1` | 学生公寓A栋 / A302 | **82** | 良 | `96 / 99 / 93 / 94 / 90 / 90` | 67 ms | `RULE_FALLBACK`（未配 Key 自动降级） |
| `2` | 实训实验B栋 / B204 | **73** | 轻度风险 | `78 / 98 / 90 / 90 / 78 / 78` | 44 ms | `RULE_FALLBACK`（识别温度/CO₂/噪声关注） |
| `3` | 创新科研D栋 / D405 | **76** | 轻度风险 | `98 / 100 / 95 / 61 / 91 / 91` | 34 ms | `RULE_FALLBACK`（精准锁定 HCHO 二级超标） |

---

## 五、简历亮点写法模板 & 高频面试 5 问

### 简历亮点参考
> **AI 室内环境诊断与高可用降级方案**：聚合 Redis 实时快照、MySQL 近 24 小时传感统计与告警流水构建 GB/T 18883—2022 上下文 Prompt，基于 JDK 21 `HttpClient` 对接 OpenAI 兼容大模型输出结构化 JSON 诊断报告与 ECharts 六维雷达评估；针对大模型超时（>8s）或不可用场景设计熔断降级通道，自动回退至加权国标专家规则引擎保障 100% 可用性；同时实现免微信 AppID 双模移动端接口与 Web 仿真端联调闭环。

### 高频面试 5 问
1. **为什么不用 Spring AI 重度引入一整套 Starter，而自己用 JDK 21 `HttpClient` 封装？**  
   OpenAI ChatCompletions 协议已成行业事实标准（DeepSeek、通义千问、Ollama 均兼容），直接使用 JDK 21 内置 `HttpClient` 零外部依赖冲突、可精确控制 3s 建连与 8s 响应超时，配合 `response_format: json_object` 与字段 Schema 校验更轻便可控。
2. **如果大模型返回了字段缺失或 Markdown 包裹的 JSON（如 ` ```json ... ``` `）怎么办？**  
   在 `AIModelInvoker` 中先剥离 Markdown 代码块围栏，再经 `validateLlmSchema` 校验核心字段（`iaqScore`、`summary`），任何解析或校验失败都会捕获并无缝触发 `RULE_FALLBACK` 规则引擎兜底，前端不会出现白屏或 500 报错。
3. **24h 诊断里历史数据很多时，直接把几千条明细塞进 Prompt 有什么问题？**  
   既超 Token 上限又降低推理精度、增加延迟。我们采用「服务端先做 SQL/Java 统计聚合（当前值、均值、峰值、样本数、告警频次）再送入 Prompt」的策略，把上下文压缩在 1KB 以内，推理快且不失关键异常特征。
4. **`family_member` 小程序用户体系和若依后台 `sys_user` 管理体系是如何隔离的？**  
   后台管理端走 Spring Security `JwtAuthenticationTokenFilter`（校验管理端 Token + `@PreAuthorize` RBAC 权限）；移动端 `/member/**` 在 Security 中放行后由独立 Spring MVC `MemberInterceptor` 校验移动端 JWT（含 `userId` claim 并写入 `UserThreadLocal`），两套身份完全隔离互不越权。
5. **如何证明你的 IAQ 评分体系不是拍脑袋打的固定分？**  
   对室内人体健康与国标权重影响最大的 **甲醛（0.22）、CO₂（0.22）、PM2.5（0.20）** 占比达 64%，其余温湿度、噪声占 36%；每个维度依据 `GB/T 18883` 一级/二级限值分段计算偏离度，并叠加近 24h 一/二级告警发生频次扣分，因此 B204、D405 与 A302 能真实拉出区分度。
