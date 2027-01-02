package com.zzyl.nursing.service.impl;

import cn.hutool.core.date.LocalDateTimeUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zzyl.common.constant.CacheConstants;
import com.zzyl.common.exception.base.BaseException;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.nursing.constant.EnvThingModelConstants;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.domain.DeviceData;
import com.zzyl.nursing.dto.OneNetNotifyDto;
import com.zzyl.nursing.mapper.DeviceDataMapper;
import com.zzyl.nursing.mapper.DeviceMapper;
import com.zzyl.nursing.service.IAlertRuleService;
import com.zzyl.nursing.service.IDeviceDataService;
import com.zzyl.nursing.service.IEnvDataIngestService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 物联网环境遥测高并发接入与异步批量落库核心实现
 */
@Slf4j
@Service
public class EnvDataIngestServiceImpl implements IEnvDataIngestService
{
    private static final int BUFFER_QUEUE_CAPACITY = 20_000;
    private static final int BATCH_SIZE = 200;
    private static final long FLUSH_INTERVAL_MS = 500L;
    private static final long DEVICE_META_TTL_MS = 60_000L;
    private static final long ONLINE_DB_THROTTLE_MS = 15_000L;
    private static final long HEARTBEAT_ONLINE_WINDOW_MS = 60_000L;
    private static final ZoneId CHINA_ZONE = ZoneId.of("GMT+8");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private IDeviceDataService deviceDataService;

    @Autowired
    private DeviceDataMapper deviceDataMapper;

    @Autowired
    private DeviceMapper deviceMapper;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    @Qualifier("envIngestFlushExecutor")
    private ThreadPoolExecutor flushExecutor;

    @Autowired
    @Qualifier("envAlertEvalExecutor")
    private ThreadPoolExecutor alertEvalExecutor;

    @Autowired
    private IAlertRuleService alertRuleService;

    /**
     * 有界内存缓冲队列：削峰填谷，防止突发并发压垮数据库连接池或引起 JVM OOM
     */
    private final BlockingQueue<DeviceData> bufferQueue = new ArrayBlockingQueue<>(BUFFER_QUEUE_CAPACITY);

    /**
     * 本地设备元数据短 TTL 缓存（避免高频上行时每包回查 MySQL device 表）
     */
    private final ConcurrentHashMap<String, CachedDevice> deviceCache = new ConcurrentHashMap<>();

    /**
     * 设备在线状态 DB 刷新节流表（每台设备每 15s 至多更新一次 device.last_online_time）
     */
    private final ConcurrentHashMap<String, Long> lastOnlineDbSyncMap = new ConcurrentHashMap<>();

    private final AtomicLong receivedPackets = new AtomicLong(0);
    private final AtomicLong receivedRecords = new AtomicLong(0);
    private final AtomicLong flushedRecords = new AtomicLong(0);
    private final AtomicLong flushedBatches = new AtomicLong(0);
    private final AtomicLong failedBatches = new AtomicLong(0);
    private final AtomicLong rejectedRecords = new AtomicLong(0);
    private final AtomicLong syncPackets = new AtomicLong(0);
    private final AtomicLong lastFlushTimeMs = new AtomicLong(0);
    private final AtomicLong lastFlushBatchSize = new AtomicLong(0);
    private final AtomicLong lastFlushCostMs = new AtomicLong(0);

    private volatile boolean running = true;
    private Thread dispatcherThread;

    @PostConstruct
    public void startDispatcher()
    {
        dispatcherThread = new Thread(this::dispatchLoop, "env-ingest-dispatcher");
        dispatcherThread.setDaemon(false);
        dispatcherThread.start();
        log.info("环境遥测异步落库分发线程已启动：queueCapacity={}, batchSize={}, flushIntervalMs={}",
                BUFFER_QUEUE_CAPACITY, BATCH_SIZE, FLUSH_INTERVAL_MS);
    }

    @PreDestroy
    public void shutdownDispatcher()
    {
        log.info("正在优雅关闭环境遥测异步落库管道，当前待刷盘积压数={}", bufferQueue.size());
        running = false;
        if (dispatcherThread != null)
        {
            dispatcherThread.interrupt();
            try
            {
                dispatcherThread.join(2000L);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        }
        // 排空缓冲队列中的剩余数据，避免停机丢失
        List<DeviceData> remaining = new ArrayList<>();
        bufferQueue.drainTo(remaining);
        if (!remaining.isEmpty())
        {
            flushBatchNow(remaining, false);
        }
        if (flushExecutor != null)
        {
            flushExecutor.shutdown();
            try
            {
                if (!flushExecutor.awaitTermination(10, TimeUnit.SECONDS))
                {
                    log.warn("异步落库线程池 10s 内未完全结束，尝试强制关闭");
                    flushExecutor.shutdownNow();
                }
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                flushExecutor.shutdownNow();
            }
        }
        if (alertEvalExecutor != null)
        {
            alertEvalExecutor.shutdown();
            try
            {
                if (!alertEvalExecutor.awaitTermination(5, TimeUnit.SECONDS))
                {
                    log.warn("实时预警评估线程池 5s 内未完全结束，尝试强制关闭");
                    alertEvalExecutor.shutdownNow();
                }
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                alertEvalExecutor.shutdownNow();
            }
        }
    }

    @Override
    public Map<String, Object> ingestAsync(OneNetNotifyDto dto)
    {
        Device device = resolveDeviceCached(dto);
        long nowMs = resolveTimestamp(dto);
        List<DeviceData> records = buildDeviceDataList(device, dto, nowMs);

        // 1 次 Redis Pipeline RTT 同时写入最新 6 参数快照 Hash 与 30s/60s 心跳 ZSet
        String snapshotJson = JSONUtil.toJsonStr(records);
        writeSnapshotAndHeartbeatPipelined(device.getIotId(), snapshotJson, nowMs);

        // 入有界阻塞队列，满了即统计丢弃（不阻塞 HTTP Tomcat 工作线程）
        int accepted = 0;
        int dropped = 0;
        for (DeviceData item : records)
        {
            if (bufferQueue.offer(item))
            {
                accepted++;
            }
            else
            {
                dropped++;
            }
        }

        receivedPackets.incrementAndGet();
        receivedRecords.addAndGet(accepted);
        if (dropped > 0)
        {
            rejectedRecords.addAndGet(dropped);
            log.warn("环境遥测缓冲队列已满（capacity={}），本包丢弃 {} 条记录, iotId={}",
                    BUFFER_QUEUE_CAPACITY, dropped, device.getIotId());
        }

        // 阶段 4：异步触发双级阈值预警评估（Redis ZSet 10s 滑动窗防误报 + WebSocket 秒级推送）
        final List<DeviceData> evalRecords = records;
        alertEvalExecutor.execute(() -> alertRuleService.evaluateRealtimeBatch(evalRecords));

        Map<String, Object> receipt = new LinkedHashMap<>();
        receipt.put("mode", "ASYNC");
        receipt.put("iotId", device.getIotId());
        receipt.put("deviceName", device.getDeviceName());
        receipt.put("accepted", accepted);
        receipt.put("dropped", dropped);
        receipt.put("queueSize", bufferQueue.size());
        receipt.put("timestamp", nowMs);
        return receipt;
    }

    @Override
    public Map<String, Object> ingestSync(OneNetNotifyDto dto)
    {
        // 同步基线刻意不走本地缓存与批处理队列，用以真实对比无异步化直写 DB 的性能瓶颈
        Device device = resolveDeviceFromDb(dto);
        long nowMs = resolveTimestamp(dto);
        List<DeviceData> records = buildDeviceDataList(device, dto, nowMs);

        for (DeviceData item : records)
        {
            deviceDataMapper.insertDeviceData(item);
        }

        Device updateOnline = new Device();
        updateOnline.setId(device.getId());
        updateOnline.setStatus("ONLINE");
        updateOnline.setLastOnlineTime(LocalDateTimeUtil.of(nowMs));
        deviceMapper.updateById(updateOnline);

        String snapshotJson = JSONUtil.toJsonStr(records);
        redisTemplate.opsForHash().put(CacheConstants.IOT_DEVICE_LAST_DATA, device.getIotId(), snapshotJson);
        redisTemplate.opsForZSet().add(CacheConstants.ENV_DEVICE_HEARTBEAT_ZSET, device.getIotId(), (double) nowMs);

        syncPackets.incrementAndGet();

        Map<String, Object> receipt = new LinkedHashMap<>();
        receipt.put("mode", "SYNC");
        receipt.put("iotId", device.getIotId());
        receipt.put("deviceName", device.getDeviceName());
        receipt.put("inserted", records.size());
        receipt.put("timestamp", nowMs);
        return receipt;
    }

    @Override
    public Map<String, Object> getMetrics()
    {
        long nowMs = System.currentTimeMillis();
        Long activeHeartbeatDevices = redisTemplate.opsForZSet().count(
                CacheConstants.ENV_DEVICE_HEARTBEAT_ZSET,
                (double) (nowMs - HEARTBEAT_ONLINE_WINDOW_MS),
                Double.MAX_VALUE
        );

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("receivedPackets", receivedPackets.get());
        metrics.put("receivedRecords", receivedRecords.get());
        metrics.put("flushedRecords", flushedRecords.get());
        metrics.put("flushedBatches", flushedBatches.get());
        metrics.put("failedBatches", failedBatches.get());
        metrics.put("rejectedRecords", rejectedRecords.get());
        metrics.put("syncPackets", syncPackets.get());
        metrics.put("queueSize", bufferQueue.size());
        metrics.put("queueCapacity", BUFFER_QUEUE_CAPACITY);
        metrics.put("batchSize", BATCH_SIZE);
        metrics.put("flushIntervalMs", FLUSH_INTERVAL_MS);
        metrics.put("activeHeartbeatDevices", activeHeartbeatDevices != null ? activeHeartbeatDevices : 0L);
        metrics.put("deviceCacheSize", deviceCache.size());
        metrics.put("flushPoolActive", flushExecutor.getActiveCount());
        metrics.put("flushPoolCore", flushExecutor.getCorePoolSize());
        metrics.put("flushPoolMax", flushExecutor.getMaximumPoolSize());
        metrics.put("flushPoolQueueSize", flushExecutor.getQueue().size());
        long lastFlush = lastFlushTimeMs.get();
        metrics.put("lastFlushTime", lastFlush > 0
                ? LocalDateTime.ofInstant(Instant.ofEpochMilli(lastFlush), CHINA_ZONE).format(TIME_FMT)
                : "--");
        metrics.put("lastFlushBatchSize", lastFlushBatchSize.get());
        metrics.put("lastFlushCostMs", lastFlushCostMs.get());
        return metrics;
    }

    @Override
    public Map<String, Object> getLiveSnapshots()
    {
        long nowMs = System.currentTimeMillis();
        Map<Object, Object> rawHash = redisTemplate.opsForHash().entries(CacheConstants.IOT_DEVICE_LAST_DATA);
        Set<ZSetOperations.TypedTuple<String>> heartbeatTuples =
                redisTemplate.opsForZSet().rangeWithScores(CacheConstants.ENV_DEVICE_HEARTBEAT_ZSET, 0, -1);

        Map<String, Long> heartbeatMap = new HashMap<>();
        if (heartbeatTuples != null)
        {
            for (ZSetOperations.TypedTuple<String> tuple : heartbeatTuples)
            {
                if (tuple.getValue() != null && tuple.getScore() != null)
                {
                    heartbeatMap.put(tuple.getValue(), tuple.getScore().longValue());
                }
            }
        }

        List<Map<String, Object>> devices = new ArrayList<>();
        if (rawHash != null && !rawHash.isEmpty())
        {
            for (Map.Entry<Object, Object> entry : rawHash.entrySet())
            {
                String iotId = String.valueOf(entry.getKey());
                String json = entry.getValue() != null ? entry.getValue().toString() : null;
                if (StringUtils.isEmpty(json))
                {
                    continue;
                }
                List<DeviceData> items;
                try
                {
                    items = JSONUtil.toList(json, DeviceData.class);
                }
                catch (Exception e)
                {
                    log.warn("解析 Redis 设备快照失败, iotId={}", iotId, e);
                    continue;
                }
                if (items == null || items.isEmpty())
                {
                    continue;
                }

                Map<String, Object> values = new LinkedHashMap<>();
                String deviceName = null;
                String nickname = null;
                LocalDateTime latestAlarmTime = null;
                for (DeviceData item : items)
                {
                    if (deviceName == null)
                    {
                        deviceName = item.getDeviceName();
                        nickname = item.getNickname();
                    }
                    if (StringUtils.isNotEmpty(item.getFunctionId()))
                    {
                        values.put(item.getFunctionId(), parseNumericOrRaw(item.getDataValue()));
                    }
                    if (item.getAlarmTime() != null
                            && (latestAlarmTime == null || item.getAlarmTime().isAfter(latestAlarmTime)))
                    {
                        latestAlarmTime = item.getAlarmTime();
                    }
                }

                Long hbMs = heartbeatMap.get(iotId);
                boolean online = hbMs != null && (nowMs - hbMs <= HEARTBEAT_ONLINE_WINDOW_MS);

                Map<String, Object> deviceSnap = new LinkedHashMap<>();
                deviceSnap.put("iotId", iotId);
                deviceSnap.put("deviceName", deviceName);
                deviceSnap.put("nickname", nickname);
                deviceSnap.put("online", online);
                deviceSnap.put("lastHeartbeatMs", hbMs);
                deviceSnap.put("alarmTime", latestAlarmTime != null ? latestAlarmTime.format(TIME_FMT) : "--");
                deviceSnap.put("values", values);
                devices.add(deviceSnap);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("devices", devices);
        result.put("serverTime", LocalDateTime.now(CHINA_ZONE).format(TIME_FMT));
        result.put("onlineCount", devices.stream().filter(d -> Boolean.TRUE.equals(d.get("online"))).count());
        return result;
    }

    @Override
    public void evictDeviceCache(String iotId)
    {
        evictDeviceCache(iotId, null);
    }

    @Override
    public void evictDeviceCache(String iotId, String deviceName)
    {
        if (StringUtils.isNotEmpty(iotId))
        {
            String cleanIotId = iotId.trim();
            if (StringUtils.isNotEmpty(cleanIotId))
            {
                CachedDevice removed = deviceCache.remove("iot:" + cleanIotId);
                if (removed != null && removed.device != null && StringUtils.isNotEmpty(removed.device.getDeviceName()))
                {
                    String cachedName = removed.device.getDeviceName().trim();
                    if (StringUtils.isNotEmpty(cachedName))
                    {
                        deviceCache.remove("name:" + cachedName);
                    }
                }
            }
        }
        if (StringUtils.isNotEmpty(deviceName))
        {
            String cleanName = deviceName.trim();
            if (StringUtils.isNotEmpty(cleanName))
            {
                deviceCache.remove("name:" + cleanName);
            }
        }
    }

    private void dispatchLoop()
    {
        while (running)
        {
            try
            {
                DeviceData first = bufferQueue.poll(FLUSH_INTERVAL_MS, TimeUnit.MILLISECONDS);
                if (first == null)
                {
                    continue;
                }
                List<DeviceData> batch = new ArrayList<>(BATCH_SIZE);
                batch.add(first);
                bufferQueue.drainTo(batch, BATCH_SIZE - 1);

                final List<DeviceData> commitBatch = batch;
                flushExecutor.execute(() -> flushBatchNow(commitBatch, true));
            }
            catch (InterruptedException e)
            {
                if (!running)
                {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            catch (Exception e)
            {
                log.error("环境遥测攒批分发循环异常", e);
            }
        }
    }

    private void flushBatchNow(List<DeviceData> batch, boolean updateOnlineDb)
    {
        if (batch == null || batch.isEmpty())
        {
            return;
        }
        long start = System.currentTimeMillis();
        try
        {
            deviceDataService.saveBatch(batch, BATCH_SIZE);
            long cost = System.currentTimeMillis() - start;
            flushedRecords.addAndGet(batch.size());
            flushedBatches.incrementAndGet();
            lastFlushTimeMs.set(System.currentTimeMillis());
            lastFlushBatchSize.set(batch.size());
            lastFlushCostMs.set(cost);

            if (updateOnlineDb)
            {
                syncOnlineStatusThrottled(batch);
            }
        }
        catch (Exception e)
        {
            failedBatches.incrementAndGet();
            log.error("环境遥测批量写库失败, batchSize={}", batch.size(), e);
        }
    }

    void syncOnlineStatusThrottled(List<DeviceData> batch)
    {
        long nowMs = System.currentTimeMillis();
        Set<String> iotIds = new LinkedHashSet<>();
        for (DeviceData item : batch)
        {
            if (StringUtils.isNotEmpty(item.getIotId()))
            {
                iotIds.add(item.getIotId());
            }
        }
        for (String iotId : iotIds)
        {
            boolean[] shouldSync = {false};
            lastOnlineDbSyncMap.compute(iotId, (k, lastSync) -> {
                if (lastSync == null || nowMs - lastSync >= ONLINE_DB_THROTTLE_MS)
                {
                    shouldSync[0] = true;
                    return nowMs;
                }
                return lastSync;
            });
            if (shouldSync[0])
            {
                deviceMapper.update(
                        null,
                        Wrappers.<Device>lambdaUpdate()
                                .eq(Device::getIotId, iotId)
                                .set(Device::getStatus, "ONLINE")
                                .set(Device::getLastOnlineTime, LocalDateTimeUtil.of(nowMs))
                );
            }
        }
    }

    private void writeSnapshotAndHeartbeatPipelined(String iotId, String snapshotJson, long nowMs)
    {
        redisTemplate.executePipelined(new SessionCallback<Object>()
        {
            @Override
            @SuppressWarnings("unchecked")
            public Object execute(RedisOperations operations) throws DataAccessException
            {
                operations.opsForHash().put(CacheConstants.IOT_DEVICE_LAST_DATA, iotId, snapshotJson);
                operations.opsForZSet().add(CacheConstants.ENV_DEVICE_HEARTBEAT_ZSET, iotId, (double) nowMs);
                return null;
            }
        });
    }

    private Device resolveDeviceCached(OneNetNotifyDto dto)
    {
        String key = buildLookupCacheKey(dto);
        long nowMs = System.currentTimeMillis();
        CachedDevice cached = deviceCache.get(key);
        if (cached != null && nowMs - cached.cachedAtMs <= DEVICE_META_TTL_MS)
        {
            return cached.device;
        }
        Device fresh = resolveDeviceFromDb(dto);
        deviceCache.put("iot:" + fresh.getIotId(), new CachedDevice(fresh, nowMs));
        if (StringUtils.isNotEmpty(fresh.getDeviceName()))
        {
            deviceCache.put("name:" + fresh.getDeviceName(), new CachedDevice(fresh, nowMs));
        }
        return fresh;
    }

    private String buildLookupCacheKey(OneNetNotifyDto dto)
    {
        if (dto == null)
        {
            throw new BaseException("上报数据不能为空");
        }
        if (StringUtils.isNotEmpty(dto.getIotId()))
        {
            return "iot:" + dto.getIotId().trim();
        }
        if (StringUtils.isNotEmpty(dto.getDeviceName()))
        {
            return "name:" + dto.getDeviceName().trim();
        }
        throw new BaseException("iotId 与 deviceName 不能同时为空");
    }

    private Device resolveDeviceFromDb(OneNetNotifyDto dto)
    {
        if (dto == null)
        {
            throw new BaseException("上报数据不能为空");
        }
        Device device = null;
        if (StringUtils.isNotEmpty(dto.getIotId()))
        {
            device = deviceMapper.selectOne(
                    Wrappers.<Device>lambdaQuery().eq(Device::getIotId, dto.getIotId().trim())
            );
        }
        else if (StringUtils.isNotEmpty(dto.getDeviceName()))
        {
            device = deviceMapper.selectOne(
                    Wrappers.<Device>lambdaQuery().eq(Device::getDeviceName, dto.getDeviceName().trim())
            );
        }
        else
        {
            throw new BaseException("iotId 与 deviceName 不能同时为空");
        }
        if (device == null)
        {
            throw new BaseException("未注册的监测设备，iotId=" + dto.getIotId() + ", deviceName=" + dto.getDeviceName());
        }
        return device;
    }

    private long resolveTimestamp(OneNetNotifyDto dto)
    {
        return dto.getTimestamp() != null && dto.getTimestamp() > 0
                ? dto.getTimestamp()
                : System.currentTimeMillis();
    }

    private List<DeviceData> buildDeviceDataList(Device device, OneNetNotifyDto dto, long defaultTsMs)
    {
        Map<String, Object> flatParams = extractParams(dto);
        if (flatParams.isEmpty())
        {
            throw new BaseException("params 或 items 传感器参数不能为空");
        }
        Date nowDate = new Date();
        List<DeviceData> list = new ArrayList<>(flatParams.size());
        for (Map.Entry<String, Object> entry : flatParams.entrySet())
        {
            String funcId = entry.getKey();
            Object rawVal = entry.getValue();
            if (StringUtils.isEmpty(funcId) || rawVal == null)
            {
                continue;
            }
            // 仅接收已知 6 类环境参数或保留可扩展字段，提取数值和采集时间
            long itemTsMs = defaultTsMs;
            String valStr;
            if (rawVal instanceof Map<?, ?> subMap)
            {
                Object v = subMap.get("value");
                if (v == null)
                {
                    continue;
                }
                valStr = String.valueOf(v);
                Object t = subMap.get("time");
                if (t instanceof Number num)
                {
                    itemTsMs = num.longValue();
                }
            }
            else
            {
                valStr = String.valueOf(rawVal);
            }

            if (EnvThingModelConstants.findSpec(funcId) == null)
            {
                log.debug("收到非标准物模型参数标识，跳过入库: funcId={}", funcId);
                continue;
            }

            DeviceData data = DeviceData.builder()
                    .deviceName(device.getDeviceName())
                    .iotId(device.getIotId())
                    .nickname(device.getNickname())
                    .productKey(device.getProductKey())
                    .productName(device.getProductName())
                    .functionId(funcId)
                    .accessLocation(device.getRemark())
                    .locationType(device.getLocationType())
                    .physicalLocationType(device.getPhysicalLocationType())
                    .deviceDescription(device.getDeviceDescription())
                    .dataValue(valStr)
                    .alarmTime(LocalDateTimeUtil.of(itemTsMs))
                    .build();
            data.setCreateTime(nowDate);
            list.add(data);
        }
        if (list.isEmpty())
        {
            throw new BaseException("未解析到有效的 6 类环境传感器参数");
        }
        return list;
    }

    private Map<String, Object> extractParams(OneNetNotifyDto dto)
    {
        if (dto.getParams() != null && !dto.getParams().isEmpty())
        {
            return dto.getParams();
        }
        if (dto.getItems() != null && !dto.getItems().isEmpty())
        {
            Map<String, Object> converted = new LinkedHashMap<>();
            converted.putAll(dto.getItems());
            return converted;
        }
        return Collections.emptyMap();
    }

    private Object parseNumericOrRaw(String raw)
    {
        if (raw == null)
        {
            return null;
        }
        try
        {
            return Double.valueOf(raw);
        }
        catch (NumberFormatException e)
        {
            return raw;
        }
    }

    private static final class CachedDevice
    {
        private final Device device;
        private final long cachedAtMs;

        private CachedDevice(Device device, long cachedAtMs)
        {
            this.device = device;
            this.cachedAtMs = cachedAtMs;
        }
    }
}
