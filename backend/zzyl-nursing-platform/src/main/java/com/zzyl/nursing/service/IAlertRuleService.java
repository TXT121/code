package com.zzyl.nursing.service;

import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.extension.service.IService;
import com.zzyl.nursing.domain.AlertRule;
import com.zzyl.nursing.domain.DeviceData;

/**
 * 报警规则Service接口
 *
 * @author ruoyi
 * @date 2024-09-25
 */
public interface IAlertRuleService extends IService<AlertRule>
{
    public AlertRule selectAlertRuleById(Long id);

    public List<AlertRule> selectAlertRuleList(AlertRule alertRule);

    public int insertAlertRule(AlertRule alertRule);

    public int updateAlertRule(AlertRule alertRule);

    public int deleteAlertRuleByIds(Long[] ids);

    public int deleteAlertRuleById(Long id);

    /**
     * 全量快照兜底报警过滤（Quartz 调度或手动触发）
     */
    void alertFilter();

    /**
     * 实时上行批次数据评估（Redis ZSet 滑动时间窗防误报 + L1/L2 双级预警 + WebSocket 推送）
     *
     * @param records 单帧解析出的多路传感器数据
     */
    void evaluateRealtimeBatch(List<DeviceData> records);

    /**
     * 基于 Redis 心跳 ZSet 的设备离线检测
     *
     * @param offlineThresholdSec 心跳超时阈值（秒），默认 60s
     * @return 检测统计（checkedOnlineCount, newlyOfflineCount, offlineIotIds）
     */
    Map<String, Object> checkOfflineDevices(long offlineThresholdSec);
}
