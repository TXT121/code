package com.zzyl.nursing.ai;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.zzyl.common.constant.CacheConstants;
import com.zzyl.nursing.domain.AlertData;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.mapper.AlertDataMapper;
import com.zzyl.nursing.mapper.DeviceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Spring AI 环境助手与 @Tool 工具集零依赖单元测试（无需启动 MySQL/Redis）
 */
@ExtendWith(MockitoExtension.class)
class EnvAiAgentUnitTest
{
    @Mock
    private DeviceMapper deviceMapper;

    @Mock
    private AlertDataMapper alertDataMapper;

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    @Mock
    private ListOperations<String, String> listOperations;

    private EnvAiTools envAiTools;
    private EnvAiMemoryStore memoryStore;
    private EnvStandardKnowledgeBase knowledgeBase;

    @BeforeEach
    void setUp()
    {
        envAiTools = new EnvAiTools(deviceMapper, alertDataMapper, redisTemplate);
        memoryStore = new EnvAiMemoryStore(redisTemplate);
        knowledgeBase = new EnvStandardKnowledgeBase();
    }

    @Test
    void normalizeBaseUrl_stripsCompletionsSuffixAndTrailingSlash()
    {
        assertEquals("https://api.deepseek.com",
                EnvAiAgentConfig.normalizeBaseUrl("https://api.deepseek.com/v1/chat/completions"));
        assertEquals("https://api.deepseek.com",
                EnvAiAgentConfig.normalizeBaseUrl("https://api.deepseek.com/v1/chat/completions/"));
        assertEquals("https://api.deepseek.com",
                EnvAiAgentConfig.normalizeBaseUrl("   "));
    }

    @Test
    void listEnvDevices_returnsMetadataAndExcludesAuthInfo()
    {
        Device dev = new Device();
        dev.setIotId("onenet-a302-001");
        dev.setDeviceName("ENV-STM32-A302");
        dev.setNickname("A302检测仪");
        dev.setDeviceDescription("实验楼A302");
        dev.setStatus("ONLINE");
        dev.setAuthInfo("SUPER_SECRET_DEVICE_KEY");
        dev.setLastOnlineTime(LocalDateTime.of(2027, 1, 1, 9, 0, 0));

        when(deviceMapper.selectList(any(Wrapper.class))).thenReturn(List.of(dev));

        String json = envAiTools.listEnvDevices();
        assertFalse(json.contains("SUPER_SECRET_DEVICE_KEY"), "绝不能把设备 authInfo 暴露给大模型");
        assertFalse(json.contains("authInfo"));

        JSONObject obj = JSONUtil.parseObj(json);
        assertEquals(1, obj.getInt("count"));
        JSONArray devices = obj.getJSONArray("devices");
        assertEquals("onenet-a302-001", devices.getJSONObject(0).getStr("iotId"));
        assertEquals("ONLINE", devices.getJSONObject(0).getStr("status"));
    }

    @Test
    void getDeviceRealtimeMetrics_parsesRedisSnapshot()
    {
        Device dev = new Device();
        dev.setIotId("onenet-a302-001");
        dev.setDeviceName("ENV-STM32-A302");
        dev.setDeviceDescription("实验楼A302");
        dev.setStatus("ONLINE");

        String snapshotJson = """
                [
                  {"functionId":"temp","dataValue":"24.5","alarmTime":"2027-01-01T09:50:00"},
                  {"functionId":"hcho","dataValue":"0.12","alarmTime":"2027-01-01T09:50:00"}
                ]
                """;

        when(deviceMapper.selectOne(any(Wrapper.class))).thenReturn(dev);
        when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        when(hashOperations.get(CacheConstants.IOT_DEVICE_LAST_DATA, "onenet-a302-001"))
                .thenReturn(snapshotJson);

        String json = envAiTools.getDeviceRealtimeMetrics("A302");
        JSONObject obj = JSONUtil.parseObj(json);
        assertEquals("onenet-a302-001", obj.getStr("iotId"));
        JSONObject metrics = obj.getJSONObject("metrics");
        assertEquals("24.5", metrics.getStr("temp"));
        assertEquals("0.12", metrics.getStr("hcho"));
    }

    @Test
    void getRecentAlerts_clampsHoursTo168AndFormatsLevel()
    {
        AlertData alert = new AlertData();
        alert.setId(10L);
        alert.setIotId("onenet-a302-001");
        alert.setDeviceName("ENV-STM32-A302");
        alert.setFunctionId("hcho");
        alert.setDataValue("0.12");
        alert.setAlertLevel(2);
        alert.setAlertReason("甲醛浓度超过 L2 二级告警阈值");
        alert.setStatus(0);
        alert.setCreateTime(new Date());

        when(alertDataMapper.selectList(any(Wrapper.class))).thenReturn(List.of(alert));

        String json = envAiTools.getRecentAlerts(null, 9999);
        JSONObject obj = JSONUtil.parseObj(json);
        assertEquals(168, obj.getInt("hours"), "超过上限的 hours 必须钳制到 168");
        assertEquals(1, obj.getInt("count"));
        JSONObject first = obj.getJSONArray("alerts").getJSONObject(0);
        assertEquals("L2", first.getStr("alertLevel"));
        assertEquals("待处理", first.getStr("status"));
        assertTrue(first.getStr("alertReason").contains("甲醛"));
    }

    @Test
    void memoryStore_appendsTurnTrimsWindowAndSetsTtl()
    {
        String sessionId = "s-001";
        String expectedKey = CacheConstants.ENV_AI_MEMORY_PREFIX + sessionId;
        when(redisTemplate.opsForList()).thenReturn(listOperations);

        memoryStore.appendTurn(sessionId, "A302甲醛正常吗", "当前甲醛偏高，请及时开窗通风。");

        verify(listOperations).rightPushAll(eq(expectedKey), anyString(), anyString());
        verify(listOperations).trim(expectedKey, -EnvAiMemoryStore.MAX_MESSAGES, -1);
        verify(redisTemplate).expire(expectedKey, EnvAiMemoryStore.MEMORY_TTL_MINUTES, TimeUnit.MINUTES);

        when(listOperations.range(expectedKey, 0, -1)).thenReturn(List.of(
                "{\"role\":\"user\",\"content\":\"A302甲醛正常吗\"}",
                "{\"role\":\"assistant\",\"content\":\"当前甲醛偏高，请及时开窗通风。\"}"
        ));

        List<Message> history = memoryStore.loadHistory(sessionId);
        assertEquals(2, history.size());
        assertInstanceOf(UserMessage.class, history.get(0));
        assertInstanceOf(AssistantMessage.class, history.get(1));
        assertEquals("A302甲醛正常吗", history.get(0).getText());
    }

    @Test
    void memoryStore_degradesGracefullyWhenRedisUnavailable()
    {
        when(redisTemplate.opsForList()).thenThrow(new RuntimeException("Redis down"));

        List<Message> history = memoryStore.loadHistory("s-err");
        assertTrue(history.isEmpty(), "Redis 不可用时应优雅降级返回空历史而不是抛异常");
    }

    @Test
    void knowledgeBase_retrievesFormaldehydeStandard()
    {
        List<EnvStandardKnowledgeBase.KnowledgeChunk> hits =
                knowledgeBase.retrieveTopK("A302甲醛超标到0.12怎么办", 3);

        assertFalse(hits.isEmpty());
        assertTrue(hits.size() <= 3);
        assertEquals("hcho", hits.get(0).id());

        String ragContext = knowledgeBase.buildRagContext("A302甲醛超标到0.12怎么办", 3);
        assertTrue(ragContext.contains("0.08 mg/m³"));
        assertTrue(ragContext.contains("ZE08-CH2O"));
    }
}
