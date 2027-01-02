package com.zzyl.nursing.ai;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zzyl.common.constant.CacheConstants;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.nursing.domain.AlertData;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.domain.DeviceData;
import com.zzyl.nursing.mapper.AlertDataMapper;
import com.zzyl.nursing.mapper.DeviceMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spring AI 环境监测 Agent 工具集（供 DeepSeek 通过 Tool Calling 自主查询真实设备、实时指标与历史告警）
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EnvAiTools
{
    private static final ZoneId CHINA_ZONE = ZoneId.of("GMT+8");
    private static final int MAX_DEVICE_COUNT = 50;
    private static final int MAX_CANDIDATE_COUNT = 10;
    private static final int MAX_ALERT_COUNT = 20;
    private static final int DEFAULT_ALERT_HOURS = 24;
    private static final int MAX_ALERT_HOURS = 168;

    private final DeviceMapper deviceMapper;
    private final AlertDataMapper alertDataMapper;
    private final RedisTemplate<String, String> redisTemplate;

    @Tool(description = "查询所有已注册的室内环境监测设备列表，返回设备 iotId、名称、安装位置及当前在线状态（ONLINE/OFFLINE）")
    public String listEnvDevices()
    {
        try
        {
            List<Device> devices = deviceMapper.selectList(
                    Wrappers.<Device>lambdaQuery()
                            .orderByAsc(Device::getId)
                            .last("LIMIT " + MAX_DEVICE_COUNT)
            );
            List<Map<String, Object>> result = new ArrayList<>();
            if (CollUtil.isNotEmpty(devices))
            {
                for (Device device : devices)
                {
                    result.add(toSanitizedDeviceMap(device, true));
                }
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("count", result.size());
            payload.put("devices", result);
            return JSONUtil.toJsonStr(payload);
        }
        catch (Exception ex)
        {
            log.warn("AI 工具 listEnvDevices 查询失败: {}", ex.getMessage());
            return JSONUtil.toJsonStr(Map.of("error", "设备数据库暂时不可用，无法查询设备列表"));
        }
    }

    @Tool(description = "根据设备 iotId、名称或位置关键词，查询该监测终端最新的六项实时环境指标（温度 temp、湿度 humi、PM2.5 pm25、甲醛 hcho、二氧化碳 co2、噪声 noise）。若匹配到多台设备，会返回 AMBIGUOUS 与候选列表，须让用户确认具体 iotId")
    public String getDeviceRealtimeMetrics(
            @ToolParam(description = "设备 iotId、设备名称或位置关键词，例如 onenet-a302-001 或 A302") String deviceKey)
    {
        if (StringUtils.isEmpty(deviceKey) || StringUtils.isEmpty(deviceKey.trim()))
        {
            return JSONUtil.toJsonStr(Map.of("error", "请提供设备 iotId、名称或位置关键词"));
        }
        String keyword = deviceKey.trim();
        try
        {
            Device device = deviceMapper.selectOne(
                    Wrappers.<Device>lambdaQuery()
                            .eq(Device::getIotId, keyword)
                            .last("LIMIT 1")
            );
            if (device == null)
            {
                // 嵌套 OR 条件，避免后续追加逻辑删除或租户过滤 AND 条件时优先级串掉
                List<Device> matches = deviceMapper.selectList(
                        Wrappers.<Device>lambdaQuery()
                                .and(w -> w.like(Device::getDeviceName, keyword)
                                        .or()
                                        .like(Device::getNickname, keyword)
                                        .or()
                                        .like(Device::getDeviceDescription, keyword))
                                .orderByAsc(Device::getId)
                                .last("LIMIT " + MAX_CANDIDATE_COUNT)
                );
                if (CollUtil.isEmpty(matches))
                {
                    return JSONUtil.toJsonStr(Map.of(
                            "matchCount", 0,
                            "message", "未找到匹配的监测终端: " + keyword
                    ));
                }
                if (matches.size() > 1)
                {
                    List<Map<String, Object>> candidates = new ArrayList<>(matches.size());
                    for (Device item : matches)
                    {
                        candidates.add(toSanitizedDeviceMap(item, false));
                    }
                    Map<String, Object> ambiguous = new LinkedHashMap<>();
                    ambiguous.put("status", "AMBIGUOUS");
                    ambiguous.put("matchCount", matches.size());
                    ambiguous.put("message", "匹配到多台相似设备，请向用户确认具体 iotId 或设备名称后再查询实时指标");
                    ambiguous.put("candidates", candidates);
                    return JSONUtil.toJsonStr(ambiguous);
                }
                device = matches.get(0);
            }

            Map<String, String> metrics = new LinkedHashMap<>();
            LocalDateTime maxAlarmTime = null;
            Object cached = redisTemplate.opsForHash().get(CacheConstants.IOT_DEVICE_LAST_DATA, device.getIotId());
            if (cached != null && StringUtils.isNotEmpty(cached.toString()))
            {
                List<DeviceData> items = JSONUtil.toList(cached.toString(), DeviceData.class);
                for (DeviceData item : items)
                {
                    if (item != null && StringUtils.isNotEmpty(item.getFunctionId())
                            && StringUtils.isNotEmpty(item.getDataValue()))
                    {
                        metrics.put(item.getFunctionId(), item.getDataValue().trim());
                        if (item.getAlarmTime() != null
                                && (maxAlarmTime == null || item.getAlarmTime().isAfter(maxAlarmTime)))
                        {
                            maxAlarmTime = item.getAlarmTime();
                        }
                    }
                }
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("matchCount", 1);
            payload.put("iotId", device.getIotId());
            payload.put("deviceName", device.getDeviceName());
            payload.put("location", device.getDeviceDescription());
            payload.put("status", device.getStatus());
            payload.put("lastOnlineTime", device.getLastOnlineTime() != null
                    ? device.getLastOnlineTime().toString() : null);
            payload.put("latestSampleTime", maxAlarmTime != null ? maxAlarmTime.toString() : null);
            payload.put("metrics", metrics);
            if (metrics.isEmpty())
            {
                payload.put("message", "Redis 中暂未查询到该设备的实时快照数据");
            }
            return JSONUtil.toJsonStr(payload);
        }
        catch (Exception ex)
        {
            log.warn("AI 工具 getDeviceRealtimeMetrics 查询失败: key={}, err={}", keyword, ex.getMessage());
            return JSONUtil.toJsonStr(Map.of("error", "实时数据服务暂时不可用，无法读取传感器快照"));
        }
    }

    @Tool(description = "查询指定设备或全部监测终端最近 N 小时内的环境超标与离线告警记录，返回级别（L1/L2）、指标值、原因与处理状态")
    public String getRecentAlerts(
            @ToolParam(description = "设备 iotId，留空则查询全部设备的最近告警", required = false) String iotId,
            @ToolParam(description = "查询最近多少小时内的告警，默认 24，范围 1 到 168", required = false) Integer hours)
    {
        int safeHours = (hours == null) ? DEFAULT_ALERT_HOURS : Math.max(1, Math.min(hours, MAX_ALERT_HOURS));
        Date startTime = Date.from(LocalDateTime.now(CHINA_ZONE)
                .minusHours(safeHours)
                .atZone(CHINA_ZONE)
                .toInstant());
        try
        {
            var query = Wrappers.<AlertData>lambdaQuery()
                    .ge(AlertData::getCreateTime, startTime)
                    .orderByDesc(AlertData::getId)
                    .last("LIMIT " + MAX_ALERT_COUNT);
            if (StringUtils.isNotEmpty(iotId) && StringUtils.isNotEmpty(iotId.trim()))
            {
                query.eq(AlertData::getIotId, iotId.trim());
            }

            List<AlertData> alerts = alertDataMapper.selectList(query);
            List<Map<String, Object>> result = new ArrayList<>();
            if (CollUtil.isNotEmpty(alerts))
            {
                for (AlertData alert : alerts)
                {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", alert.getId());
                    item.put("iotId", alert.getIotId());
                    item.put("deviceName", alert.getDeviceName());
                    item.put("location", alert.getDeviceDescription());
                    item.put("functionId", alert.getFunctionId());
                    item.put("dataValue", alert.getDataValue());
                    item.put("alertLevel", formatAlertLevel(alert.getAlertLevel()));
                    item.put("alertReason", alert.getAlertReason());
                    item.put("status", formatAlertStatus(alert.getStatus()));
                    item.put("createTime", alert.getCreateTime() != null ? alert.getCreateTime().toString() : null);
                    result.add(item);
                }
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("hours", safeHours);
            payload.put("count", result.size());
            payload.put("alerts", result);
            return JSONUtil.toJsonStr(payload);
        }
        catch (Exception ex)
        {
            log.warn("AI 工具 getRecentAlerts 查询失败: iotId={}, hours={}, err={}", iotId, safeHours, ex.getMessage());
            return JSONUtil.toJsonStr(Map.of("error", "告警数据库暂时不可用，无法查询近期告警"));
        }
    }

    /**
     * 安全脱敏映射：绝不向大模型透出 authInfo 等设备密钥字段
     */
    private Map<String, Object> toSanitizedDeviceMap(Device device, boolean includeLastOnlineTime)
    {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("iotId", device.getIotId());
        item.put("deviceName", device.getDeviceName());
        item.put("nickname", device.getNickname());
        item.put("location", device.getDeviceDescription());
        item.put("status", device.getStatus());
        if (includeLastOnlineTime)
        {
            item.put("lastOnlineTime", device.getLastOnlineTime() != null
                    ? device.getLastOnlineTime().toString() : null);
        }
        return item;
    }

    static String formatAlertLevel(Integer level)
    {
        if (level == null)
        {
            return "UNKNOWN";
        }
        return switch (level)
        {
            case 1 -> "L1";
            case 2 -> "L2";
            default -> "L" + level;
        };
    }

    static String formatAlertStatus(Integer status)
    {
        if (status == null)
        {
            return "未知";
        }
        return switch (status)
        {
            case 0 -> "待处理";
            case 1 -> "已处理";
            default -> "未知(" + status + ")";
        };
    }
}
