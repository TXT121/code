package com.zzyl.nursing.service;

import com.zzyl.nursing.dto.OneNetNotifyDto;

import java.util.Map;

/**
 * 物联网环境遥测高并发接入与异步落库服务接口
 */
public interface IEnvDataIngestService
{
    /**
     * 异步高并发接入链路：
     * 本地元数据缓存 -> Redis Pipeline (实时快照 Hash + 心跳 ZSet) -> 有界队列削峰 -> 批量写库
     *
     * @param dto 上报负载
     * @return 接入回执
     */
    Map<String, Object> ingestAsync(OneNetNotifyDto dto);

    /**
     * 同步直写对照基线链路（用于 A/B 压测对比）：
     * 每次直查设备元数据 -> 逐条同步 INSERT MySQL -> 同步更新设备在线时间 -> 更新 Redis
     *
     * @param dto 上报负载
     * @return 接入回执
     */
    Map<String, Object> ingestSync(OneNetNotifyDto dto);

    /**
     * 查询实时管道吞吐、队列水位、心跳在线数与线程池状态
     *
     * @return 指标集合
     */
    Map<String, Object> getMetrics();

    /**
     * 从 Redis Hash + 心跳 ZSet 聚合全量监测节点实时快照
     *
     * @return 节点快照响应
     */
    Map<String, Object> getLiveSnapshots();

    /**
     * 清理指定设备的本地元数据缓存
     *
     * @param iotId 物联网设备ID
     */
    void evictDeviceCache(String iotId);

    /**
     * 清理指定设备的本地元数据缓存（同时支持按 iotId 与 deviceName 清理，防止改名或仅存在 name 键时残留）
     *
     * @param iotId      物联网设备ID
     * @param deviceName 设备名称
     */
    void evictDeviceCache(String iotId, String deviceName);
}
