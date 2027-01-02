package com.zzyl.nursing.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.zzyl.common.constant.CacheConstants;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.nursing.config.WebSocketServer;
import com.zzyl.nursing.constant.EnvThingModelConstants;
import com.zzyl.nursing.domain.AlertData;
import com.zzyl.nursing.domain.AlertRule;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.domain.DeviceData;
import com.zzyl.nursing.mapper.AlertRuleMapper;
import com.zzyl.nursing.mapper.DeviceMapper;
import com.zzyl.nursing.service.IAlertDataService;
import com.zzyl.nursing.service.IAlertRuleService;
import com.zzyl.nursing.vo.AlertNotifyVo;
import com.zzyl.system.mapper.SysUserRoleMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * 报警规则与双级预警引擎 Service 实现（Redis ZSet 10s 滑动窗防误报 + 60s 心跳离线巡检）
 */
@Service
@Slf4j
public class AlertRuleServiceImpl extends ServiceImpl<AlertRuleMapper, AlertRule> implements IAlertRuleService
{
    private static final ZoneId CHINA_ZONE = ZoneId.of("GMT+8");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final long RULE_CACHE_TTL_MS = 15_000L;
    private static final long DEFAULT_WINDOW_SEC = 10L;
    private static final int DEFAULT_MIN_DURATION = 2;
    private static final int DEFAULT_SILENT_MIN = 5;
    private static final long OFFLINE_SILENT_MIN = 10L;

    /**
     * 原子化滑动时间窗 Lua 脚本：一次 RTT 内完成 ZADD + 裁剪过期样本 + 续期 + ZCARD 统计，消除并发竞态
     */
    private static final DefaultRedisScript<Long> SLIDING_WINDOW_SCRIPT = new DefaultRedisScript<>(
            "redis.call('ZADD', KEYS[1], tonumber(ARGV[1]), ARGV[2]); "
                    + "redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', tonumber(ARGV[3])); "
                    + "redis.call('EXPIRE', KEYS[1], tonumber(ARGV[4])); "
                    + "return redis.call('ZCARD', KEYS[1]);",
            Long.class
    );

    private final AtomicLong sampleSeq = new AtomicLong(0);

    private volatile List<AlertRule> cachedEnabledRules = Collections.emptyList();
    private volatile long rulesCachedAtMs = 0L;

    @Autowired
    private AlertRuleMapper alertRuleMapper;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private DeviceMapper deviceMapper;

    @Autowired
    private SysUserRoleMapper sysUserRoleMapper;

    @Autowired
    private WebSocketServer webSocketServer;

    @Autowired
    private IAlertDataService alertDataService;

    @Override
    public AlertRule selectAlertRuleById(Long id)
    {
        return getById(id);
    }

    @Override
    public List<AlertRule> selectAlertRuleList(AlertRule alertRule)
    {
        return alertRuleMapper.selectAlertRuleList(alertRule);
    }

    @Override
    public int insertAlertRule(AlertRule alertRule)
    {
        if (alertRule.getAlertLevel() == null)
        {
            alertRule.setAlertLevel(1);
        }
        if (alertRule.getWindowSeconds() == null || alertRule.getWindowSeconds() <= 0)
        {
            alertRule.setWindowSeconds((int) DEFAULT_WINDOW_SEC);
        }
        if (alertRule.getDuration() == null || alertRule.getDuration() <= 0)
        {
            alertRule.setDuration(DEFAULT_MIN_DURATION);
        }
        if (alertRule.getAlertSilentPeriod() == null || alertRule.getAlertSilentPeriod() <= 0)
        {
            alertRule.setAlertSilentPeriod(DEFAULT_SILENT_MIN);
        }
        if (alertRule.getAlertDataType() == null)
        {
            alertRule.setAlertDataType(1);
        }
        if (alertRule.getStatus() == null)
        {
            alertRule.setStatus(1);
        }
        if (StringUtils.isEmpty(alertRule.getAlertEffectivePeriod()))
        {
            alertRule.setAlertEffectivePeriod("00:00:00~23:59:59");
        }
        if (StringUtils.isEmpty(alertRule.getProductKey()))
        {
            alertRule.setProductKey("ALL");
            alertRule.setProductName("全部环境监测终端");
        }
        if (StringUtils.isEmpty(alertRule.getIotId()))
        {
            alertRule.setIotId("-1");
            alertRule.setDeviceName("全部设备");
        }
        int rows = save(alertRule) ? 1 : 0;
        invalidateRuleCache();
        return rows;
    }

    @Override
    public int updateAlertRule(AlertRule alertRule)
    {
        int rows = updateById(alertRule) ? 1 : 0;
        invalidateRuleCache();
        return rows;
    }

    @Override
    public int deleteAlertRuleByIds(Long[] ids)
    {
        int rows = removeByIds(Arrays.asList(ids)) ? 1 : 0;
        invalidateRuleCache();
        return rows;
    }

    @Override
    public int deleteAlertRuleById(Long id)
    {
        int rows = removeById(id) ? 1 : 0;
        invalidateRuleCache();
        return rows;
    }

    @Override
    public void alertFilter()
    {
        List<AlertRule> enabledRules = loadEnabledRulesCached();
        if (CollUtil.isEmpty(enabledRules))
        {
            return;
        }
        List<Object> values = redisTemplate.opsForHash().values(CacheConstants.IOT_DEVICE_LAST_DATA);
        if (CollUtil.isEmpty(values))
        {
            return;
        }
        List<DeviceData> deviceDataList = new ArrayList<>();
        for (Object v : values)
        {
            if (v != null && StringUtils.isNotEmpty(v.toString()))
            {
                try
                {
                    deviceDataList.addAll(JSONUtil.toList(v.toString(), DeviceData.class));
                }
                catch (Exception e)
                {
                    log.warn("兜底预警解析 Redis 快照失败", e);
                }
            }
        }
        LocalDateTime now = LocalDateTime.now(CHINA_ZONE);
        for (DeviceData data : deviceDataList)
        {
            if (data.getAlarmTime() != null)
            {
                long secondsAgo = ChronoUnit.SECONDS.between(data.getAlarmTime(), now);
                if (secondsAgo > 60)
                {
                    continue;
                }
            }
            evaluateSingleRecord(data, enabledRules, true);
        }
    }

    @Override
    public void evaluateRealtimeBatch(List<DeviceData> records)
    {
        if (CollUtil.isEmpty(records))
        {
            return;
        }
        List<AlertRule> enabledRules = loadEnabledRulesCached();
        if (CollUtil.isEmpty(enabledRules))
        {
            return;
        }
        for (DeviceData record : records)
        {
            try
            {
                evaluateSingleRecord(record, enabledRules, false);
            }
            catch (Exception e)
            {
                log.warn("实时预警规则评估单条异常: iotId={}, funcId={}",
                        record != null ? record.getIotId() : null,
                        record != null ? record.getFunctionId() : null, e);
            }
        }
    }

    @Override
    public Map<String, Object> checkOfflineDevices(long offlineThresholdSec)
    {
        long thresholdSec = offlineThresholdSec > 0 ? offlineThresholdSec : 60L;
        long thresholdMs = thresholdSec * 1000L;
        long nowMs = System.currentTimeMillis();

        List<Device> onlineDevices = deviceMapper.selectList(
                Wrappers.<Device>lambdaQuery().eq(Device::getStatus, "ONLINE")
        );

        List<String> offlineIotIds = new ArrayList<>();
        if (CollUtil.isNotEmpty(onlineDevices))
        {
            for (Device device : onlineDevices)
            {
                if (StringUtils.isEmpty(device.getIotId()))
                {
                    continue;
                }
                Double hbScore = redisTemplate.opsForZSet().score(CacheConstants.ENV_DEVICE_HEARTBEAT_ZSET, device.getIotId());
                long lastSeenMs;
                if (hbScore != null)
                {
                    lastSeenMs = hbScore.longValue();
                }
                else if (device.getLastOnlineTime() != null)
                {
                    lastSeenMs = device.getLastOnlineTime().atZone(CHINA_ZONE).toInstant().toEpochMilli();
                }
                else
                {
                    // 从未上报过心跳的初始台账设备，先以创建时间或当前宽限为准不误报离线
                    continue;
                }

                if (nowMs - lastSeenMs > thresholdMs)
                {
                    deviceMapper.update(
                            null,
                            Wrappers.<Device>lambdaUpdate()
                                    .eq(Device::getId, device.getId())
                                    .set(Device::getStatus, "OFFLINE")
                    );
                    offlineIotIds.add(device.getIotId());
                    handleDeviceOfflineAlert(device, thresholdSec, nowMs - lastSeenMs);
                }
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("checkedOnlineCount", onlineDevices != null ? onlineDevices.size() : 0);
        summary.put("newlyOfflineCount", offlineIotIds.size());
        summary.put("offlineIotIds", offlineIotIds);
        summary.put("thresholdSec", thresholdSec);
        summary.put("checkedAt", LocalDateTime.now(CHINA_ZONE).format(TIME_FMT));
        if (!offlineIotIds.isEmpty())
        {
            log.warn("设备心跳巡检完成：发现 {} 台终端离线（阈值 > {}s）: {}",
                    offlineIotIds.size(), thresholdSec, offlineIotIds);
        }
        return summary;
    }

    private void evaluateSingleRecord(DeviceData deviceData, List<AlertRule> enabledRules, boolean idempotentSample)
    {
        if (deviceData == null || StringUtils.isEmpty(deviceData.getFunctionId()) || StringUtils.isEmpty(deviceData.getDataValue()))
        {
            return;
        }
        double numericVal;
        try
        {
            numericVal = Double.parseDouble(deviceData.getDataValue().trim());
        }
        catch (NumberFormatException e)
        {
            return;
        }

        List<AlertRule> matchedRules = new ArrayList<>();
        for (AlertRule rule : enabledRules)
        {
            if (!deviceData.getFunctionId().equals(rule.getFunctionId()))
            {
                continue;
            }
            boolean productMatch = "ALL".equalsIgnoreCase(rule.getProductKey())
                    || (StringUtils.isNotEmpty(deviceData.getProductKey()) && deviceData.getProductKey().equals(rule.getProductKey()));
            if (!productMatch)
            {
                continue;
            }
            boolean iotMatch = "-1".equals(rule.getIotId())
                    || (StringUtils.isNotEmpty(deviceData.getIotId()) && deviceData.getIotId().equals(rule.getIotId()));
            if (iotMatch)
            {
                matchedRules.add(rule);
            }
        }
        if (matchedRules.isEmpty())
        {
            return;
        }

        for (AlertRule rule : matchedRules)
        {
            evaluateWithSlidingWindow(deviceData, numericVal, rule, idempotentSample);
        }
    }

    private void evaluateWithSlidingWindow(DeviceData deviceData, double dataValue, AlertRule rule, boolean idempotentSample)
    {
        if (!isWithinEffectivePeriod(deviceData, rule))
        {
            return;
        }

        String winKey = CacheConstants.ENV_ALERT_WINDOW_PREFIX
                + deviceData.getIotId() + ":" + deviceData.getFunctionId() + ":" + rule.getId();
        String silentKey = CacheConstants.ENV_ALERT_SILENT_PREFIX
                + deviceData.getIotId() + ":" + deviceData.getFunctionId() + ":" + rule.getId();

        boolean breached = rule.getValue() != null && evaluateOperator(dataValue, rule.getOperator(), rule.getValue());
        if (!breached)
        {
            // 指标恢复正常区间，立即清除滑动窗内历史越限样本，防止跨时段毛刺累计误报
            redisTemplate.delete(winKey);
            return;
        }

        // L1 与 L2 拥有独立 rule.getId() 沉默键，确保 L1 沉默期内指标恶化至 L2 时仍可穿透升级触发
        String silentFlag = redisTemplate.opsForValue().get(silentKey);
        if (StringUtils.isNotEmpty(silentFlag))
        {
            return;
        }

        long windowSec = rule.getWindowSeconds() != null && rule.getWindowSeconds() > 0
                ? rule.getWindowSeconds() : DEFAULT_WINDOW_SEC;
        int minCount = rule.getDuration() != null && rule.getDuration() > 0
                ? rule.getDuration() : DEFAULT_MIN_DURATION;
        int silentMinutes = rule.getAlertSilentPeriod() != null && rule.getAlertSilentPeriod() > 0
                ? rule.getAlertSilentPeriod() : DEFAULT_SILENT_MIN;

        long eventMs = resolveEventMillis(deviceData);
        long windowStartMs = eventMs - windowSec * 1000L;
        String member = idempotentSample
                ? (eventMs + ":" + deviceData.getDataValue())
                : (eventMs + ":" + deviceData.getDataValue() + ":" + sampleSeq.incrementAndGet());

        Long hitCount = redisTemplate.execute(
                SLIDING_WINDOW_SCRIPT,
                Collections.singletonList(winKey),
                String.valueOf(eventMs),
                member,
                String.valueOf(windowStartMs - 1),
                String.valueOf(windowSec + 30L)
        );
        if (hitCount == null || hitCount < minCount)
        {
            log.debug("滑动窗防误报暂存: iotId={}, funcId={}, level={}, value={}, count={}/{} ({}s窗)",
                    deviceData.getIotId(), deviceData.getFunctionId(), rule.getAlertLevel(),
                    deviceData.getDataValue(), hitCount, minCount, windowSec);
            return;
        }

        // 达到持续越限条件：使用 SETNX + TTL 原子抢占沉默期，防止并发线程重复落库与重复推流
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(silentKey, "1", silentMinutes, TimeUnit.MINUTES);
        if (!Boolean.TRUE.equals(acquired))
        {
            return;
        }
        redisTemplate.delete(winKey);

        int alertLevel = rule.getAlertLevel() != null ? rule.getAlertLevel() : 1;
        String levelLabel = alertLevel >= 2 ? "二级告警" : "一级预警";
        String funcLabel = resolveFunctionDisplayName(rule, deviceData.getFunctionId());
        String reason = String.format("【%s】%s 当前值 %s，在 %ds 滑动窗内连续越限 %d 次（规则：%s %s）",
                levelLabel, funcLabel, deviceData.getDataValue(), windowSec, hitCount, rule.getOperator(), rule.getValue());

        Collection<Long> consumerIds = resolveConsumerUserIds();
        List<AlertData> savedList = saveAlertRecords(consumerIds, deviceData, rule, alertLevel, reason);
        if (!savedList.isEmpty())
        {
            sendWebsocketNotify(consumerIds, savedList.get(0), funcLabel, alertLevel,
                    rule.getAlertDataType() != null ? rule.getAlertDataType() : 1, reason);
            log.info("触发{}: iotId={}, deviceName={}, reason={}", levelLabel, deviceData.getIotId(), deviceData.getDeviceName(), reason);
        }
    }

    private void handleDeviceOfflineAlert(Device device, long thresholdSec, long elapsedMs)
    {
        String silentKey = CacheConstants.ENV_OFFLINE_SILENT_PREFIX + device.getIotId();
        String silentFlag = redisTemplate.opsForValue().get(silentKey);
        if (StringUtils.isNotEmpty(silentFlag))
        {
            return;
        }
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(silentKey, "1", OFFLINE_SILENT_MIN, TimeUnit.MINUTES);
        if (!Boolean.TRUE.equals(acquired))
        {
            return;
        }

        String reason = String.format("【设备离线告警】监测终端 %s（%s）心跳超时 %.1fs（阈值 > %ds），系统已判定离线",
                device.getDeviceName(),
                StringUtils.isNotEmpty(device.getDeviceDescription()) ? device.getDeviceDescription() : device.getIotId(),
                elapsedMs / 1000.0,
                thresholdSec);

        Collection<Long> consumerIds = resolveConsumerUserIds();
        Date nowDate = new Date();
        List<AlertData> rows = new ArrayList<>(consumerIds.size());
        for (Long userId : consumerIds)
        {
            AlertData data = new AlertData();
            data.setIotId(device.getIotId());
            data.setDeviceName(device.getDeviceName());
            data.setNickname(device.getNickname());
            data.setProductKey(StringUtils.isNotEmpty(device.getProductKey()) ? device.getProductKey() : "ONENET_ENV_STM32_V1");
            data.setProductName(device.getProductName());
            data.setFunctionId("offline");
            data.setAccessLocation(StringUtils.isNotEmpty(device.getDeviceDescription()) ? device.getDeviceDescription() : device.getRemark());
            data.setLocationType(device.getLocationType());
            data.setPhysicalLocationType(device.getPhysicalLocationType());
            data.setDeviceDescription(device.getDeviceDescription());
            data.setDataValue(String.format("离线 %.0fs", elapsedMs / 1000.0));
            data.setAlertRuleId(0L);
            data.setAlertReason(reason);
            data.setType(3);
            data.setAlertLevel(2);
            data.setStatus(0);
            data.setUserId(userId);
            data.setCreateTime(nowDate);
            rows.add(data);
        }
        alertDataService.saveBatch(rows);

        if (!rows.isEmpty())
        {
            sendWebsocketNotify(consumerIds, rows.get(0), "设备心跳离线", 2, 3, reason);
        }
    }

    private List<AlertData> saveAlertRecords(Collection<Long> userIds, DeviceData deviceData, AlertRule rule, int alertLevel, String reason)
    {
        Date nowDate = new Date();
        String accessLocation = StringUtils.isNotEmpty(deviceData.getAccessLocation())
                ? deviceData.getAccessLocation()
                : deviceData.getDeviceDescription();

        List<AlertData> list = userIds.stream().map(userId -> {
            AlertData alertData = BeanUtil.toBean(deviceData, AlertData.class);
            alertData.setId(null);
            alertData.setAlertRuleId(rule.getId());
            alertData.setAccessLocation(accessLocation);
            alertData.setAlertReason(reason);
            alertData.setStatus(0);
            alertData.setType(rule.getAlertDataType() != null ? rule.getAlertDataType() : 1);
            alertData.setAlertLevel(alertLevel);
            alertData.setUserId(userId);
            alertData.setCreateTime(nowDate);
            return alertData;
        }).collect(Collectors.toList());

        alertDataService.saveBatch(list);
        return list;
    }

    private void sendWebsocketNotify(Collection<Long> userIds, AlertData alertData, String functionName,
                                     int alertLevel, int alertDataType, String reason)
    {
        AlertNotifyVo vo = BeanUtil.toBean(alertData, AlertNotifyVo.class);
        vo.setFunctionName(functionName);
        vo.setAlertDataType(alertDataType);
        vo.setAlertLevel(alertLevel);
        vo.setAlertReason(reason);
        vo.setNotifyType(1);
        vo.setIsAllConsumer(false);
        vo.setAlarmTime(LocalDateTime.now(CHINA_ZONE).format(TIME_FMT));
        webSocketServer.sendMessageToConsumer(vo, userIds);
    }

    private Collection<Long> resolveConsumerUserIds()
    {
        Set<Long> ids = new LinkedHashSet<>();
        try
        {
            List<Long> maintainers = sysUserRoleMapper.selectByRoleName("维修工");
            if (CollUtil.isNotEmpty(maintainers))
            {
                ids.addAll(maintainers);
            }
            List<Long> admins = sysUserRoleMapper.selectByRoleName("超级管理员");
            if (CollUtil.isNotEmpty(admins))
            {
                ids.addAll(admins);
            }
        }
        catch (Exception e)
        {
            log.warn("查询告警接收角色失败，回退至系统管理员 ID=1", e);
        }
        // 保底通知默认超级管理员 admin (userId = 1L)
        ids.add(1L);
        return ids;
    }

    private boolean isWithinEffectivePeriod(DeviceData deviceData, AlertRule rule)
    {
        if (StringUtils.isEmpty(rule.getAlertEffectivePeriod()) || !rule.getAlertEffectivePeriod().contains("~"))
        {
            return true;
        }
        try
        {
            String[] split = rule.getAlertEffectivePeriod().split("~");
            LocalTime startTime = LocalTime.parse(split[0].trim());
            LocalTime endTime = LocalTime.parse(split[1].trim());
            LocalTime dataTime = deviceData.getAlarmTime() != null
                    ? deviceData.getAlarmTime().toLocalTime()
                    : LocalTime.now(CHINA_ZONE);
            return !dataTime.isBefore(startTime) && !dataTime.isAfter(endTime);
        }
        catch (Exception e)
        {
            return true;
        }
    }

    private boolean evaluateOperator(double dataValue, String operator, double threshold)
    {
        if (StringUtils.isEmpty(operator))
        {
            return false;
        }
        int cmp = NumberUtil.compare(dataValue, threshold);
        return switch (operator.trim())
        {
            case ">" -> cmp > 0;
            case ">=" -> cmp >= 0;
            case "<" -> cmp < 0;
            case "<=" -> cmp <= 0;
            case "==", "=" -> cmp == 0;
            default -> false;
        };
    }

    private long resolveEventMillis(DeviceData deviceData)
    {
        if (deviceData.getAlarmTime() != null)
        {
            return deviceData.getAlarmTime().atZone(CHINA_ZONE).toInstant().toEpochMilli();
        }
        return System.currentTimeMillis();
    }

    private String resolveFunctionDisplayName(AlertRule rule, String functionId)
    {
        if (StringUtils.isNotEmpty(rule.getFunctionName()))
        {
            return rule.getFunctionName();
        }
        Map<String, Object> spec = EnvThingModelConstants.findSpec(functionId);
        if (spec != null && spec.get("functionName") != null)
        {
            return String.valueOf(spec.get("functionName"));
        }
        return functionId;
    }

    private List<AlertRule> loadEnabledRulesCached()
    {
        long nowMs = System.currentTimeMillis();
        if (nowMs - rulesCachedAtMs <= RULE_CACHE_TTL_MS && cachedEnabledRules != null)
        {
            return cachedEnabledRules;
        }
        List<AlertRule> fresh = list(Wrappers.<AlertRule>lambdaQuery().eq(AlertRule::getStatus, 1));
        cachedEnabledRules = fresh != null ? fresh : Collections.emptyList();
        rulesCachedAtMs = nowMs;
        return cachedEnabledRules;
    }

    private void invalidateRuleCache()
    {
        rulesCachedAtMs = 0L;
    }
}
