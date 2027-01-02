package com.zzyl.nursing.service.impl;

import com.zzyl.common.constant.CacheConstants;
import com.zzyl.nursing.config.WebSocketServer;
import com.zzyl.nursing.domain.AlertRule;
import com.zzyl.nursing.domain.DeviceData;
import com.zzyl.nursing.mapper.DeviceMapper;
import com.zzyl.nursing.service.IAlertDataService;
import com.zzyl.system.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 滑动窗防误报与并发告警去重单元测试（验证原子 Lua 脚本 + SETNX 沉默期抢占）
 */
@ExtendWith(MockitoExtension.class)
class AlertRuleServiceUnitTest
{
    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private DeviceMapper deviceMapper;

    @Mock
    private SysUserRoleMapper sysUserRoleMapper;

    @Mock
    private WebSocketServer webSocketServer;

    @Mock
    private IAlertDataService alertDataService;

    private AlertRuleServiceImpl alertRuleService;

    @BeforeEach
    void setUp()
    {
        alertRuleService = new AlertRuleServiceImpl();
        ReflectionTestUtils.setField(alertRuleService, "redisTemplate", redisTemplate);
        ReflectionTestUtils.setField(alertRuleService, "deviceMapper", deviceMapper);
        ReflectionTestUtils.setField(alertRuleService, "sysUserRoleMapper", sysUserRoleMapper);
        ReflectionTestUtils.setField(alertRuleService, "webSocketServer", webSocketServer);
        ReflectionTestUtils.setField(alertRuleService, "alertDataService", alertDataService);
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(sysUserRoleMapper.selectByRoleName(anyString())).thenReturn(List.of(1L));
    }

    private AlertRule buildHchoRule(Long id, int level, double threshold)
    {
        AlertRule rule = new AlertRule();
        rule.setId(id);
        rule.setProductKey("ALL");
        rule.setIotId("-1");
        rule.setFunctionId("hcho");
        rule.setFunctionName("甲醛");
        rule.setOperator(">");
        rule.setValue(threshold);
        rule.setAlertLevel(level);
        rule.setWindowSeconds(10);
        rule.setDuration(2);
        rule.setAlertSilentPeriod(5);
        rule.setAlertDataType(1);
        rule.setStatus(1);
        rule.setAlertEffectivePeriod("00:00:00~23:59:59");
        return rule;
    }

    private DeviceData buildHchoSample(String value)
    {
        DeviceData data = new DeviceData();
        data.setIotId("onenet-a302-001");
        data.setDeviceName("ENV-STM32-A302");
        data.setProductKey("ONENET_ENV_STM32_V1");
        data.setFunctionId("hcho");
        data.setDataValue(value);
        data.setAlarmTime(LocalDateTime.now());
        return data;
    }

    @Test
    void slidingWindow_suppressesTransientSpikeBelowThreshold()
    {
        AlertRule l1 = buildHchoRule(1L, 1, 0.06);
        ReflectionTestUtils.setField(alertRuleService, "cachedEnabledRules", List.of(l1));
        ReflectionTestUtils.setField(alertRuleService, "rulesCachedAtMs", System.currentTimeMillis());

        when(valueOperations.get(anyString())).thenReturn(null);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(1L);

        alertRuleService.evaluateRealtimeBatch(List.of(buildHchoSample("0.09")));

        verify(alertDataService, never()).saveBatch(anyList());
        verify(webSocketServer, never()).sendMessageToConsumer(any(), anyCollection());
    }

    @Test
    void slidingWindow_atomicSetIfAbsentPreventsDuplicateConcurrentAlerts()
    {
        AlertRule l1 = buildHchoRule(1L, 1, 0.06);
        ReflectionTestUtils.setField(alertRuleService, "cachedEnabledRules", List.of(l1));
        ReflectionTestUtils.setField(alertRuleService, "rulesCachedAtMs", System.currentTimeMillis());

        String silentKey = CacheConstants.ENV_ALERT_SILENT_PREFIX + "onenet-a302-001:hcho:1";
        when(valueOperations.get(silentKey)).thenReturn(null);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(2L);
        when(valueOperations.setIfAbsent(eq(silentKey), eq("1"), eq(5L), eq(TimeUnit.MINUTES)))
                .thenReturn(true, false);

        DeviceData sample = buildHchoSample("0.075");
        alertRuleService.evaluateRealtimeBatch(List.of(sample));
        alertRuleService.evaluateRealtimeBatch(List.of(sample));

        verify(alertDataService, times(1)).saveBatch(anyList());
        verify(webSocketServer, times(1)).sendMessageToConsumer(any(), anyCollection());
    }

    @Test
    void slidingWindow_normalSampleClearsWindowKey()
    {
        AlertRule l1 = buildHchoRule(1L, 1, 0.06);
        ReflectionTestUtils.setField(alertRuleService, "cachedEnabledRules", List.of(l1));
        ReflectionTestUtils.setField(alertRuleService, "rulesCachedAtMs", System.currentTimeMillis());

        alertRuleService.evaluateRealtimeBatch(List.of(buildHchoSample("0.02")));

        String expectedWinKey = CacheConstants.ENV_ALERT_WINDOW_PREFIX + "onenet-a302-001:hcho:1";
        verify(redisTemplate).delete(expectedWinKey);
        verify(alertDataService, never()).saveBatch(anyList());
    }

    @Test
    void slidingWindow_l2AlertPenetratesDuringL1SilentPeriod()
    {
        AlertRule l1 = buildHchoRule(1L, 1, 0.06);
        AlertRule l2 = buildHchoRule(2L, 2, 0.08);
        ReflectionTestUtils.setField(alertRuleService, "cachedEnabledRules", List.of(l1, l2));
        ReflectionTestUtils.setField(alertRuleService, "rulesCachedAtMs", System.currentTimeMillis());

        String l1Silent = CacheConstants.ENV_ALERT_SILENT_PREFIX + "onenet-a302-001:hcho:1";
        String l2Silent = CacheConstants.ENV_ALERT_SILENT_PREFIX + "onenet-a302-001:hcho:2";
        when(valueOperations.get(l1Silent)).thenReturn("1");
        when(valueOperations.get(l2Silent)).thenReturn(null);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(2L);
        when(valueOperations.setIfAbsent(eq(l2Silent), eq("1"), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);

        alertRuleService.evaluateRealtimeBatch(List.of(buildHchoSample("0.12")));

        verify(valueOperations, never()).setIfAbsent(eq(l1Silent), anyString(), anyLong(), any());
        verify(alertDataService, times(1)).saveBatch(anyList());
        verify(webSocketServer, times(1)).sendMessageToConsumer(any(), anyCollection());
    }
}
