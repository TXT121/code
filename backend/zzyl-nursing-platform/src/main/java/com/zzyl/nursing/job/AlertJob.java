package com.zzyl.nursing.job;

import com.zzyl.nursing.service.IAlertRuleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 环境预警与离线巡检 Quartz 定时任务入口
 */
@Component("alertJob")
public class AlertJob
{
    @Autowired
    private IAlertRuleService alertRuleService;

    /**
     * 兜底快照规则巡检（默认暂停，保留手动调用）
     */
    public void deviceDataAlertFilter()
    {
        alertRuleService.alertFilter();
    }

    /**
     * 60s 心跳超时设备离线巡检（默认每 30s 调度一次）
     */
    public void checkOfflineDevices()
    {
        alertRuleService.checkOfflineDevices(60L);
    }
}
