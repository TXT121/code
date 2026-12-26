package com.zzyl.nursing.controller;

import com.zzyl.common.annotation.Anonymous;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.nursing.dto.OneNetNotifyDto;
import com.zzyl.nursing.service.IEnvDataIngestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * OneNET HTTP 数据推送与 STM32 节点高并发接入接口
 */
@Anonymous
@RestController
@RequestMapping("/iot/onenet")
@Tag(name = "OneNET 物联网数据高并发接入接口")
public class OneNetIngestController
{
    @Autowired
    private IEnvDataIngestService envDataIngestService;

    /**
     * OneNET 平台数据推送 URL 验证握手接口
     */
    @Operation(summary = "OneNET 平台 URL 验证握手")
    @GetMapping("/notify")
    public String verifyUrl(
            @Parameter(description = "OneNET 随机验证字符串") @RequestParam(value = "msg", required = false, defaultValue = "ok") String msg,
            @RequestParam(value = "nonce", required = false) String nonce,
            @RequestParam(value = "signature", required = false) String signature)
    {
        return msg;
    }

    /**
     * 高并发异步接入接口（Redis Pipeline 快照/心跳 + 有界队列削峰 + 批量异步落库）
     */
    @Operation(summary = "接收环境监测节点遥测数据（异步高并发链路）")
    @PostMapping("/notify")
    public AjaxResult receiveAsync(@RequestBody OneNetNotifyDto dto)
    {
        return AjaxResult.success(envDataIngestService.ingestAsync(dto));
    }

    /**
     * 同步直写基线接口（用于与异步链路做 JMeter / Python A/B 压测对照）
     */
    @Operation(summary = "接收环境监测节点遥测数据（同步直写对照基线）")
    @PostMapping("/notify/sync")
    public AjaxResult receiveSync(@RequestBody OneNetNotifyDto dto)
    {
        return AjaxResult.success(envDataIngestService.ingestSync(dto));
    }

    /**
     * 实时数据接入管道指标（收包数、批量落库数、队列积压、线程池、心跳在线数）
     */
    @Operation(summary = "查询数据接入管道运行指标")
    @GetMapping("/metrics")
    public AjaxResult metrics()
    {
        return AjaxResult.success(envDataIngestService.getMetrics());
    }

    /**
     * 全量节点 Redis 实时快照与在线状态聚合（供首页总控台实时刷新）
     */
    @Operation(summary = "查询全量节点实时快照与在线状态")
    @GetMapping("/snapshots")
    public AjaxResult snapshots()
    {
        return AjaxResult.success(envDataIngestService.getLiveSnapshots());
    }
}
