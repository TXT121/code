package com.zzyl.nursing.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.domain.DeviceData;
import com.zzyl.nursing.dto.OneNetNotifyDto;
import com.zzyl.nursing.mapper.DeviceMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 遥测接入管道核心单元测试（验证双键本地缓存淘汰、15s 原子在线节流与 Pipeline + 异步预警派发）
 */
@ExtendWith(MockitoExtension.class)
class EnvDataIngestServiceUnitTest
{
    @Mock
    private DeviceMapper deviceMapper;

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ThreadPoolExecutor alertEvalExecutor;

    private EnvDataIngestServiceImpl ingestService;

    @BeforeEach
    void setUp()
    {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Device.class);
        ingestService = new EnvDataIngestServiceImpl();
        ReflectionTestUtils.setField(ingestService, "deviceMapper", deviceMapper);
        ReflectionTestUtils.setField(ingestService, "redisTemplate", redisTemplate);
        ReflectionTestUtils.setField(ingestService, "alertEvalExecutor", alertEvalExecutor);
    }

    private Device buildDevice()
    {
        Device dev = new Device();
        dev.setId(1L);
        dev.setIotId("onenet-a302-001");
        dev.setDeviceName("ENV-STM32-A302");
        dev.setProductKey("ONENET_ENV_STM32_V1");
        dev.setProductName("STM32 六参数室内环境监测终端");
        dev.setStatus("ONLINE");
        return dev;
    }

    @Test
    void evictDeviceCache_removesBothIotAndNameKeys()
    {
        when(deviceMapper.selectOne(any(Wrapper.class))).thenReturn(buildDevice());

        OneNetNotifyDto dto = new OneNetNotifyDto();
        dto.setIotId("onenet-a302-001");
        dto.setParams(Map.of("temp", 24.5));
        ingestService.ingestAsync(dto);

        ConcurrentHashMap<?, ?> cache = (ConcurrentHashMap<?, ?>) ReflectionTestUtils.getField(ingestService, "deviceCache");
        assertTrue(cache.containsKey("iot:onenet-a302-001"));
        assertTrue(cache.containsKey("name:ENV-STM32-A302"));

        ingestService.evictDeviceCache("onenet-a302-001");
        assertFalse(cache.containsKey("iot:onenet-a302-001"));
        assertFalse(cache.containsKey("name:ENV-STM32-A302"));
    }

    @Test
    void syncOnlineStatusThrottled_executesOnlyOnceWithin15Seconds()
    {
        DeviceData item = new DeviceData();
        item.setIotId("onenet-a302-001");

        ingestService.syncOnlineStatusThrottled(List.of(item));
        ingestService.syncOnlineStatusThrottled(List.of(item));

        verify(deviceMapper, times(1)).update(isNull(), any(Wrapper.class));
    }

    @Test
    void ingestAsync_pipelinesRedisAndDispatchesAlertEvaluation()
    {
        when(deviceMapper.selectOne(any(Wrapper.class))).thenReturn(buildDevice());

        OneNetNotifyDto dto = new OneNetNotifyDto();
        dto.setIotId("onenet-a302-001");
        dto.setParams(Map.of("temp", 24.5, "hcho", 0.04));

        Map<String, Object> receipt = ingestService.ingestAsync(dto);

        assertEquals("ASYNC", receipt.get("mode"));
        assertEquals(2, receipt.get("accepted"));
        assertEquals(0, receipt.get("dropped"));
        verify(redisTemplate, times(1)).executePipelined(any(SessionCallback.class));
        verify(alertEvalExecutor, times(1)).execute(any(Runnable.class));
    }
}
