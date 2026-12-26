package com.zzyl.nursing.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.zzyl.common.ai.AIModelInvoker;
import com.zzyl.common.ai.EnvDiagnosisAIProperties;
import com.zzyl.common.constant.CacheConstants;
import com.zzyl.common.exception.base.BaseException;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.nursing.constant.EnvThingModelConstants;
import com.zzyl.nursing.domain.AlertData;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.domain.DeviceData;
import com.zzyl.nursing.domain.HealthAssessment;
import com.zzyl.nursing.dto.EnvDiagnosisRequestDto;
import com.zzyl.nursing.dto.HealthAssessmentDto;
import com.zzyl.nursing.mapper.AlertDataMapper;
import com.zzyl.nursing.mapper.DeviceDataMapper;
import com.zzyl.nursing.mapper.DeviceMapper;
import com.zzyl.nursing.mapper.HealthAssessmentMapper;
import com.zzyl.nursing.service.IHealthAssessmentService;
import com.zzyl.nursing.util.IDCardUtils;
import com.zzyl.nursing.vo.health.HealthReportVo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.DoubleSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 室内环境 24 小时 AI 诊断与规则熔断降级服务实现
 */
@Slf4j
@Service
public class HealthAssessmentServiceImpl extends ServiceImpl<HealthAssessmentMapper, HealthAssessment>
        implements IHealthAssessmentService
{
    private static final ZoneId CHINA_ZONE = ZoneId.of("GMT+8");

    private static final Map<String, Double> SENSOR_WEIGHTS = Map.of(
            "temp", 0.14,
            "humi", 0.12,
            "pm25", 0.20,
            "hcho", 0.22,
            "co2", 0.22,
            "noise", 0.10
    );

    @Autowired
    private HealthAssessmentMapper healthAssessmentMapper;

    @Autowired
    private DeviceMapper deviceMapper;

    @Autowired
    private DeviceDataMapper deviceDataMapper;

    @Autowired
    private AlertDataMapper alertDataMapper;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private AIModelInvoker aiModelInvoker;

    @Autowired
    private EnvDiagnosisAIProperties aiProperties;

    @Override
    public HealthAssessment selectHealthAssessmentById(Long id)
    {
        return getById(id);
    }

    @Override
    public List<HealthAssessment> selectHealthAssessmentList(HealthAssessment healthAssessment)
    {
        return healthAssessmentMapper.selectHealthAssessmentList(healthAssessment);
    }

    @Override
    public HealthAssessment selectLatestByIotId(String iotId)
    {
        if (StringUtils.isEmpty(iotId))
        {
            return null;
        }
        return getOne(
                Wrappers.<HealthAssessment>lambdaQuery()
                        .eq(HealthAssessment::getIdCard, iotId.trim())
                        .orderByDesc(HealthAssessment::getId)
                        .last("LIMIT 1")
        );
    }

    @Override
    public HealthAssessment generateEnvDiagnosis(EnvDiagnosisRequestDto request)
    {
        if (request == null || StringUtils.isEmpty(request.getIotId()))
        {
            throw new BaseException("请选择需要诊断的监测终端 iotId");
        }
        String iotId = request.getIotId().trim();
        int hours = request.getHours() != null && request.getHours() > 0 && request.getHours() <= 720
                ? request.getHours() : 24;
        boolean forceFallback = Boolean.TRUE.equals(request.getForceFallback());

        Device device = deviceMapper.selectOne(
                Wrappers.<Device>lambdaQuery().eq(Device::getIotId, iotId)
        );
        if (device == null)
        {
            throw new BaseException("未找到对应监测终端: " + iotId);
        }

        long startMs = System.currentTimeMillis();
        LocalDateTime now = LocalDateTime.now(CHINA_ZONE);
        LocalDateTime windowStart = now.minusHours(hours);

        // 1. 聚合三大数据源：Redis 实时快照 + MySQL 历史采样 + 告警事件
        Map<String, Double> liveSnapshot = loadRedisSnapshot(iotId);
        Map<String, MetricStats> statsMap = aggregateHistoryStats(iotId, windowStart, liveSnapshot);
        List<AlertData> recentAlerts = alertDataMapper.selectList(
                Wrappers.<AlertData>lambdaQuery()
                        .eq(AlertData::getIotId, iotId)
                        .ge(AlertData::getCreateTime, Date.from(windowStart.atZone(CHINA_ZONE).toInstant()))
                        .orderByDesc(AlertData::getId)
                        .last("LIMIT 30")
        );

        int l1Count = 0;
        int l2Count = 0;
        if (CollUtil.isNotEmpty(recentAlerts))
        {
            for (AlertData alert : recentAlerts)
            {
                if (alert.getAlertLevel() != null && alert.getAlertLevel() >= 2)
                {
                    l2Count++;
                }
                else
                {
                    l1Count++;
                }
            }
        }

        // 2. 先基于 GB/T 18883-2022 规则计算确定性基线结果（可作校验兜底也可直接作降级输出）
        RuleDiagnosisResult ruleResult = buildRuleDiagnosis(device, hours, statsMap, l1Count, l2Count);

        String diagnosisSource = "RULE_FALLBACK";
        String fallbackReason;
        String institutionLabel = "GB/T 18883—2022 专家规则降级引擎";
        int finalIaqScore = ruleResult.iaqScore;
        String finalRiskLevel = ruleResult.riskLevel;
        String finalSummary = ruleResult.summary;
        Map<String, Integer> finalDimensionScores = ruleResult.dimensionScores;
        List<Map<String, Object>> finalAbnormalItems = ruleResult.abnormalItems;
        List<String> finalActionPlan = ruleResult.actionPlan;

        // 3. 若配置启用大模型且未强制走降级，尝试带超时保护调用外部大模型
        if (forceFallback)
        {
            fallbackReason = "已开启答辩演示降级模式，跳过外部大模型直接启用本地 GB/T 18883 规则引擎";
        }
        else if (!aiProperties.isEnabled() || StringUtils.isEmpty(aiProperties.getApiKey()))
        {
            fallbackReason = "未配置外部大模型 API Key（offline-ready 模式），自动无缝启用 GB/T 18883 规则引擎";
        }
        else
        {
            try
            {
                JSONObject llmJson = aiModelInvoker.invokeEnvDiagnosisJson(
                        buildSystemPrompt(),
                        buildUserPrompt(device, hours, statsMap, recentAlerts)
                );
                validateLlmSchema(llmJson);

                diagnosisSource = "LLM";
                fallbackReason = null;
                institutionLabel = "AI 大模型 (" + aiProperties.getModel() + ")";
                finalIaqScore = clampScore(llmJson.getInt("iaqScore", ruleResult.iaqScore));
                finalRiskLevel = llmJson.getStr("riskLevel", ruleResult.riskLevel);
                finalSummary = llmJson.getStr("summary", ruleResult.summary);

                JSONObject dimObj = llmJson.getJSONObject("dimensionScores");
                if (dimObj != null)
                {
                    Map<String, Integer> llmDims = new LinkedHashMap<>();
                    for (Map<String, Object> spec : EnvThingModelConstants.THING_MODELS)
                    {
                        String fid = String.valueOf(spec.get("functionId"));
                        llmDims.put(fid, clampScore(dimObj.getInt(fid, finalDimensionScores.getOrDefault(fid, 85))));
                    }
                    finalDimensionScores = llmDims;
                }

                JSONArray actionArr = llmJson.getJSONArray("actionPlan");
                if (actionArr != null && !actionArr.isEmpty())
                {
                    List<String> parsedActions = new ArrayList<>();
                    for (Object item : actionArr)
                    {
                        if (item != null && StringUtils.isNotEmpty(item.toString()))
                        {
                            parsedActions.add(item.toString());
                        }
                    }
                    if (!parsedActions.isEmpty())
                    {
                        finalActionPlan = parsedActions;
                    }
                }
            }
            catch (Exception ex)
            {
                log.warn("AI 大模型调用异常或超时，已自动熔断降级至 GB/T 18883 规则引擎: iotId={}, reason={}",
                        iotId, ex.getMessage());
                fallbackReason = "大模型超时或异常已自动熔断降级：" + ex.getMessage();
            }
        }

        long costMs = System.currentTimeMillis() - startMs;

        // 4. 组装并落库持久化到 health_assessment 表
        String locationLabel = StringUtils.isNotEmpty(device.getDeviceDescription())
                ? device.getDeviceDescription() + " (" + device.getDeviceName() + ")"
                : device.getDeviceName();

        Map<String, Object> metaExt = new LinkedHashMap<>();
        metaExt.put("diagnosisSource", diagnosisSource);
        metaExt.put("fallbackReason", fallbackReason);
        metaExt.put("provider", aiProperties.getProvider());
        metaExt.put("model", "LLM".equals(diagnosisSource) ? aiProperties.getModel() : "GB/T 18883 RuleEngine v1");
        metaExt.put("costMs", costMs);
        metaExt.put("hours", hours);
        metaExt.put("alertCount24h", recentAlerts != null ? recentAlerts.size() : 0);
        metaExt.put("l1Count", l1Count);
        metaExt.put("l2Count", l2Count);
        metaExt.put("actionPlan", finalActionPlan);
        metaExt.put("gbReferences", ruleResult.gbReferences);
        metaExt.put("metricsSnapshot", statsMap);

        HealthAssessment entity = new HealthAssessment();
        entity.setElderName(locationLabel);
        entity.setIdCard(iotId);
        entity.setHealthScore(String.valueOf(finalIaqScore));
        entity.setRiskLevel(finalRiskLevel);
        entity.setSuggestionForAdmission(finalIaqScore >= 75 ? 0 : 1);
        entity.setNursingLevelName(resolveGovernanceLevel(finalIaqScore));
        entity.setAdmissionStatus(0);
        entity.setTotalCheckDate("近 " + hours + " 小时");
        entity.setPhysicalExamInstitution(institutionLabel);
        entity.setPhysicalReportUrl(device.getProductName());
        entity.setAssessmentTime(now);
        entity.setReportSummary(finalSummary);
        entity.setSystemScore(JSONUtil.toJsonStr(finalDimensionScores));
        entity.setAbnormalAnalysis(JSONUtil.toJsonStr(finalAbnormalItems));
        entity.setDiseaseRisk(JSONUtil.toJsonStr(metaExt));
        entity.setCreateTime(new Date());
        entity.setRemark(diagnosisSource);

        save(entity);
        return entity;
    }

    private Map<String, Double> loadRedisSnapshot(String iotId)
    {
        Map<String, Double> result = new LinkedHashMap<>();
        Object cached = redisTemplate.opsForHash().get(CacheConstants.IOT_DEVICE_LAST_DATA, iotId);
        if (cached != null && StringUtils.isNotEmpty(cached.toString()))
        {
            try
            {
                List<DeviceData> items = JSONUtil.toList(cached.toString(), DeviceData.class);
                for (DeviceData item : items)
                {
                    if (StringUtils.isNotEmpty(item.getFunctionId()) && StringUtils.isNotEmpty(item.getDataValue()))
                    {
                        try
                        {
                            result.put(item.getFunctionId(), Double.parseDouble(item.getDataValue().trim()));
                        }
                        catch (NumberFormatException ignored)
                        {
                        }
                    }
                }
            }
            catch (Exception e)
            {
                log.warn("AI 诊断读取 Redis 设备快照失败: iotId={}", iotId, e);
            }
        }
        return result;
    }

    private Map<String, MetricStats> aggregateHistoryStats(String iotId, LocalDateTime windowStart, Map<String, Double> liveSnapshot)
    {
        List<DeviceData> history = deviceDataMapper.selectList(
                Wrappers.<DeviceData>lambdaQuery()
                        .eq(DeviceData::getIotId, iotId)
                        .ge(DeviceData::getAlarmTime, windowStart)
                        .orderByDesc(DeviceData::getAlarmTime, DeviceData::getId)
                        .last("LIMIT 1200")
        );

        Map<String, List<Double>> grouped = new LinkedHashMap<>();
        for (DeviceData row : history)
        {
            if (StringUtils.isEmpty(row.getFunctionId()) || StringUtils.isEmpty(row.getDataValue()))
            {
                continue;
            }
            try
            {
                double val = Double.parseDouble(row.getDataValue().trim());
                grouped.computeIfAbsent(row.getFunctionId(), k -> new ArrayList<>()).add(val);
            }
            catch (NumberFormatException ignored)
            {
            }
        }

        Map<String, MetricStats> statsMap = new LinkedHashMap<>();
        for (Map<String, Object> spec : EnvThingModelConstants.THING_MODELS)
        {
            String fid = String.valueOf(spec.get("functionId"));
            List<Double> vals = grouped.get(fid);
            Double liveVal = liveSnapshot.get(fid);
            if (liveVal == null && CollUtil.isNotEmpty(vals))
            {
                liveVal = vals.get(0);
            }
            if (liveVal == null)
            {
                liveVal = Double.parseDouble(String.valueOf(spec.get("defaultValue")));
            }

            if (CollUtil.isNotEmpty(vals))
            {
                DoubleSummaryStatistics summary = vals.stream().mapToDouble(Double::doubleValue).summaryStatistics();
                statsMap.put(fid, new MetricStats(
                        round2(liveVal),
                        round2(summary.getAverage()),
                        round2(summary.getMax()),
                        round2(summary.getMin()),
                        (int) summary.getCount()
                ));
            }
            else
            {
                statsMap.put(fid, new MetricStats(round2(liveVal), round2(liveVal), round2(liveVal), round2(liveVal), 1));
            }
        }
        return statsMap;
    }

    private RuleDiagnosisResult buildRuleDiagnosis(Device device, int hours, Map<String, MetricStats> statsMap, int l1Count, int l2Count)
    {
        Map<String, Integer> dimensionScores = new LinkedHashMap<>();
        List<Map<String, Object>> abnormalItems = new ArrayList<>();
        List<String> warnNames = new ArrayList<>();
        List<String> alarmNames = new ArrayList<>();
        List<String> actionPlan = new ArrayList<>();

        double weightedSum = 0.0;
        for (Map<String, Object> spec : EnvThingModelConstants.THING_MODELS)
        {
            String fid = String.valueOf(spec.get("functionId"));
            String fname = String.valueOf(spec.get("functionName"));
            String unit = String.valueOf(spec.get("unit"));
            MetricStats stats = statsMap.get(fid);
            double current = stats != null ? stats.current : 0.0;
            String status = EnvThingModelConstants.evaluateStatus(spec, String.valueOf(current));

            int score = computeParameterScore(spec, current, status);
            dimensionScores.put(fid, score);
            weightedSum += score * SENSOR_WEIGHTS.getOrDefault(fid, 0.16);

            String limitText = buildStandardLimitText(spec);
            String advice = buildParameterAdvice(fid, status);
            String reason = switch (status)
            {
                case "alarm" -> String.format("当前值 %s %s 已触及国标二级告警红线（%s），近%dh峰值 %s",
                        formatVal(fid, current), unit, spec.get("alarmDesc"), hours, formatVal(fid, stats != null ? stats.max : current));
                case "warn" -> String.format("当前值 %s %s 处于一级关注区间（%s），建议关注变化趋势",
                        formatVal(fid, current), unit, spec.get("warnDesc"));
                default -> String.format("运行平稳，处于 GB/T 18883 推荐区间（%s）", limitText);
            };

            if ("alarm".equals(status))
            {
                alarmNames.add(fname);
                actionPlan.add("【紧急】" + fname + "：" + advice);
            }
            else if ("warn".equals(status))
            {
                warnNames.add(fname);
                actionPlan.add("【建议】" + fname + "：" + advice);
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("functionId", fid);
            row.put("functionName", fname);
            row.put("unit", unit);
            row.put("currentValue", formatVal(fid, current));
            row.put("avgValue", formatVal(fid, stats != null ? stats.avg : current));
            row.put("maxValue", formatVal(fid, stats != null ? stats.max : current));
            row.put("sampleCount", stats != null ? stats.samples : 1);
            row.put("standardLimit", limitText);
            row.put("status", status);
            row.put("statusText", "alarm".equals(status) ? "二级超标" : "warn".equals(status) ? "一级关注" : "正常达标");
            row.put("score", score);
            row.put("reason", reason);
            row.put("advice", advice);
            abnormalItems.add(row);
        }

        // 结合近24h历史告警频率微调总分（每条二级告警 -2 分，一级 -1 分，封顶扣 12 分）
        int alertPenalty = Math.min(12, l2Count * 2 + l1Count);
        int iaqScore = clampScore((int) Math.round(weightedSum) - alertPenalty);

        String riskLevel;
        if (iaqScore >= 90 && alarmNames.isEmpty())
        {
            riskLevel = "优";
        }
        else if (iaqScore >= 78 && alarmNames.isEmpty())
        {
            riskLevel = "良";
        }
        else if (iaqScore >= 65 && alarmNames.size() <= 1)
        {
            riskLevel = "轻度风险";
        }
        else if (iaqScore >= 50)
        {
            riskLevel = "较重风险";
        }
        else
        {
            riskLevel = "严重告警";
        }

        if (actionPlan.isEmpty())
        {
            actionPlan.add("当前 6 类环境指标全部满足《室内空气质量标准》（GB/T 18883—2022），保持日常定时自然通风与传感器巡检即可。");
        }
        else
        {
            actionPlan.add("建议开启持续通风 15~30 分钟后，在「设备详情」核验指标回落趋势并记录报警处置闭环。");
        }

        String locationDesc = StringUtils.isNotEmpty(device.getDeviceDescription())
                ? device.getDeviceDescription() : device.getDeviceName();
        String summary;
        if (alarmNames.isEmpty() && warnNames.isEmpty())
        {
            summary = String.format("点位「%s」近 %d 小时综合 IAQ 评分 %d 分（等级：%s），6 项监测指标均符合 GB/T 18883—2022 舒适标准，未发生有效超标告警。",
                    locationDesc, hours, iaqScore, riskLevel);
        }
        else
        {
            summary = String.format("点位「%s」近 %d 小时综合 IAQ 评分 %d 分（等级：%s）。%s%s 近 %dh 累计记录告警 %d 条（一级 %d / 二级 %d），建议优先落实新风通风与源头排查。",
                    locationDesc,
                    hours,
                    iaqScore,
                    riskLevel,
                    alarmNames.isEmpty() ? "" : "二级超标项：" + String.join("、", alarmNames) + "；",
                    warnNames.isEmpty() ? "" : "一级关注项：" + String.join("、", warnNames) + "。",
                    hours,
                    l1Count + l2Count,
                    l1Count,
                    l2Count);
        }

        List<String> gbRefs = List.of(
                "GB/T 18883—2022 温度建议区间 16~28℃（二级警戒 <12℃ 或 >32℃）",
                "GB/T 18883—2022 相对湿度建议区间 30%~70%RH",
                "GB/T 18883—2022 PM2.5 一级关注 >50 μg/m³，24h 限值参考 75 μg/m³",
                "GB/T 18883—2022 甲醛 HCHO 1h 均值标准 ≤0.08 mg/m³（本系统设 >0.06 一级预警）",
                "GB/T 18883—2022 二氧化碳 CO₂ 1h 均值标准 ≤1000 ppm（>1500 ppm 判定严重通风不足）"
        );

        return new RuleDiagnosisResult(iaqScore, riskLevel, summary, dimensionScores, abnormalItems, actionPlan, gbRefs);
    }

    private int computeParameterScore(Map<String, Object> spec, double val, String status)
    {
        if ("alarm".equals(status))
        {
            Double alarmMax = (Double) spec.get("alarmMax");
            Double alarmMin = (Double) spec.get("alarmMin");
            double ratio = 1.0;
            if (alarmMax != null && val > alarmMax && alarmMax > 0)
            {
                ratio = Math.min(2.0, val / alarmMax);
            }
            else if (alarmMin != null && val < alarmMin && alarmMin > 0)
            {
                ratio = Math.min(2.0, alarmMin / Math.max(0.1, val));
            }
            return clampScore((int) Math.round(64 - (ratio - 1.0) * 24));
        }
        if ("warn".equals(status))
        {
            return 78;
        }
        Double warnMax = (Double) spec.get("warnMax");
        Double warnMin = (Double) spec.get("warnMin");
        if (warnMin != null && warnMax != null)
        {
            double mid = (warnMin + warnMax) / 2.0;
            double halfSpan = Math.max(1.0, (warnMax - warnMin) / 2.0);
            double dist = Math.min(1.0, Math.abs(val - mid) / halfSpan);
            return clampScore((int) Math.round(100 - dist * 10));
        }
        if (warnMax != null && warnMax > 0)
        {
            double util = Math.min(1.0, Math.max(0.0, val / warnMax));
            return clampScore((int) Math.round(100 - util * 12));
        }
        return 94;
    }

    private String buildStandardLimitText(Map<String, Object> spec)
    {
        Double warnMin = (Double) spec.get("warnMin");
        Double warnMax = (Double) spec.get("warnMax");
        String unit = String.valueOf(spec.get("unit"));
        if (warnMin != null && warnMax != null)
        {
            return trimZero(warnMin) + "~" + trimZero(warnMax) + " " + unit;
        }
        if (warnMax != null)
        {
            return "≤ " + trimZero(warnMax) + " " + unit;
        }
        return "--";
    }

    private String buildParameterAdvice(String fid, String status)
    {
        if ("normal".equals(status))
        {
            return "指标处于安全舒适区间，维持常态通风监测";
        }
        return switch (fid)
        {
            case "temp" -> "检查空调新风设定与设备散热负载，避免室温过高或过低影响人体热舒适及仪器精度";
            case "humi" -> "偏高时建议开启除湿/排风防霉，偏低干燥时建议适度加湿至 40%~60%RH";
            case "pm25" -> "开启空气净化器高风档或关闭污染侧门窗，排查是否有扬尘/施工微粒扩散";
            case "hcho" -> "重点开窗加强对流通风，排查新装修板材或实验试剂挥发源，降低停留时长";
            case "co2" -> "立即打开门窗或新风机组加大换气次数，降低人员密集区缺氧与头晕风险";
            case "noise" -> "排查周边机械振动与空调风口异响，降低室内混响与高分贝持续干扰";
            default -> "建议现场核查对应传感器状态并实施通风干预";
        };
    }

    private String resolveGovernanceLevel(int iaqScore)
    {
        if (iaqScore >= 85)
        {
            return "舒适达标 · 常态巡检";
        }
        if (iaqScore >= 70)
        {
            return "一级关注 · 加强通风";
        }
        return "二级治理 · 立即干预";
    }

    private String buildSystemPrompt()
    {
        return "你是一名精通《室内空气质量标准》（GB/T 18883—2022）的环境工程与物联网诊断专家。"
                + "请严格基于输入的近N小时传感器统计数据和告警事实进行分析，禁止捏造未出现的传感器数值。"
                + "必须严格输出合法 JSON，包含字段：iaqScore(0-100整数), riskLevel(优/良/轻度风险/较重风险/严重告警), "
                + "summary(120字以内中文摘要), dimensionScores(包含temp/humi/pm25/hcho/co2/noise的0-100整数), actionPlan(3条以内可落地治理建议字符串数组)。";
    }

    private String buildUserPrompt(Device device, int hours, Map<String, MetricStats> statsMap, List<AlertData> recentAlerts)
    {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("location", device.getDeviceDescription());
        payload.put("deviceName", device.getDeviceName());
        payload.put("windowHours", hours);
        payload.put("metricsStats", statsMap);
        payload.put("recentAlertCount", recentAlerts != null ? recentAlerts.size() : 0);
        return "请结合 GB/T 18883—2022 限值诊断以下监测点位数据并返回严格 JSON：\n" + JSONUtil.toJsonStr(payload);
    }

    private void validateLlmSchema(JSONObject json)
    {
        if (json == null || json.get("iaqScore") == null || StringUtils.isEmpty(json.getStr("summary")))
        {
            throw new IllegalStateException("大模型返回 JSON 缺少 iaqScore 或 summary 字段");
        }
    }

    private int clampScore(int val)
    {
        return Math.max(35, Math.min(100, val));
    }

    private double round2(double v)
    {
        return Math.round(v * 100.0) / 100.0;
    }

    private String trimZero(double v)
    {
        if (Math.abs(v - Math.rint(v)) < 1e-6)
        {
            return String.valueOf((long) Math.rint(v));
        }
        return String.valueOf(v);
    }

    private String formatVal(String fid, double v)
    {
        if ("hcho".equals(fid))
        {
            return String.format("%.3f", v);
        }
        if ("pm25".equals(fid) || "co2".equals(fid))
        {
            return String.valueOf(Math.round(v));
        }
        return String.format("%.1f", v);
    }

    // -------------------------------------------------------------------------
    // 以下保留原有基础 CRUD 方法兼容旧接口签名
    // -------------------------------------------------------------------------

    @Override
    public Long insertHealthAssessment(HealthAssessmentDto healthAssessmentDto)
    {
        try
        {
            String prompt = getPrompt(healthAssessmentDto);
            String result = aiModelInvoker.qianfanInvoker(prompt);
            HealthReportVo healthReportVo = JSONUtil.toBean(result, HealthReportVo.class);
            return saveHealthAssessment(healthReportVo, healthAssessmentDto);
        }
        catch (Exception e)
        {
            throw new BaseException("AI分析失败");
        }
    }

    private Long saveHealthAssessment(HealthReportVo healthReportVo, HealthAssessmentDto healthAssessmentDto)
    {
        HealthAssessment healthAssessment = new HealthAssessment();
        healthAssessment.setAbnormalAnalysis(JSONUtil.toJsonStr(healthReportVo.getAbnormalData()));
        healthAssessment.setAdmissionStatus(1);
        String idCard = healthAssessmentDto.getIdCard();
        healthAssessment.setIdCard(idCard);
        healthAssessment.setAge(IDCardUtils.getAgeByIdCard(idCard));
        healthAssessment.setGender(IDCardUtils.getGenderFromIdCard(idCard));
        healthAssessment.setBirthDate(IDCardUtils.getBirthDateByIdCard(idCard));
        healthAssessment.setAssessmentTime(LocalDateTime.now());
        healthAssessment.setDiseaseRisk(JSONUtil.toJsonStr(healthReportVo.getRiskDistribution()));
        healthAssessment.setElderName(healthAssessmentDto.getElderName());
        double healthScore = healthReportVo.getHealthAssessment().getHealthIndex();
        healthAssessment.setHealthScore(String.valueOf(healthScore));
        healthAssessment.setNursingLevelName(healthScore >= 75 ? "舒适达标" : "需干预");
        healthAssessment.setPhysicalExamInstitution(healthAssessmentDto.getPhysicalExamInstitution());
        healthAssessment.setPhysicalReportUrl(healthAssessmentDto.getPhysicalReportUrl());
        healthAssessment.setReportSummary(healthReportVo.getSummarize());
        healthAssessment.setRiskLevel(healthReportVo.getHealthAssessment().getRiskLevel());
        healthAssessment.setSuggestionForAdmission(healthScore >= 60 ? 0 : 1);
        healthAssessment.setSystemScore(JSONUtil.toJsonStr(healthReportVo.getSystemScore()));
        healthAssessment.setTotalCheckDate(healthReportVo.getTotalCheckDate());
        save(healthAssessment);
        return healthAssessment.getId();
    }

    private String getPrompt(HealthAssessmentDto healthAssessmentDto)
    {
        String content = (String) redisTemplate.opsForHash().get("healthReport", healthAssessmentDto.getIdCard());
        if (StringUtils.isEmpty(content))
        {
            throw new BaseException("文件内容不存在，请重新上传");
        }
        return content;
    }

    @Override
    public int updateHealthAssessment(HealthAssessment healthAssessment)
    {
        return updateById(healthAssessment) ? 1 : 0;
    }

    @Override
    public int deleteHealthAssessmentByIds(Long[] ids)
    {
        return removeByIds(Arrays.asList(ids)) ? 1 : 0;
    }

    @Override
    public int deleteHealthAssessmentById(Long id)
    {
        return removeById(id) ? 1 : 0;
    }

    /**
     * 单指标时间窗统计对象（使用标准 JavaBean getter 以兼容 Hutool JSONUtil.toJsonStr 序列化；
     * 避免 JDK record 无 getXxx() 方法导致序列化为空对象 {}）
     */
    public static final class MetricStats
    {
        private final double current;
        private final double avg;
        private final double max;
        private final double min;
        private final int samples;

        public MetricStats(double current, double avg, double max, double min, int samples)
        {
            this.current = current;
            this.avg = avg;
            this.max = max;
            this.min = min;
            this.samples = samples;
        }

        public double getCurrent()
        {
            return current;
        }

        public double getAvg()
        {
            return avg;
        }

        public double getMax()
        {
            return max;
        }

        public double getMin()
        {
            return min;
        }

        public int getSamples()
        {
            return samples;
        }
    }

    private record RuleDiagnosisResult(
            int iaqScore,
            String riskLevel,
            String summary,
            Map<String, Integer> dimensionScores,
            List<Map<String, Object>> abnormalItems,
            List<String> actionPlan,
            List<String> gbReferences
    ) {}
}
