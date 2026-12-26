package com.zzyl.nursing.controller;

import java.util.List;
import jakarta.servlet.http.HttpServletResponse;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.zzyl.common.annotation.Log;
import com.zzyl.common.core.controller.BaseController;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.common.enums.BusinessType;
import com.zzyl.nursing.domain.AlertRule;
import com.zzyl.nursing.service.IAlertRuleService;
import com.zzyl.common.utils.poi.ExcelUtil;
import com.zzyl.common.core.page.TableDataInfo;

/**
 * 报警规则Controller
 * 
 * @author ruoyi
 * @date 2024-09-25
 */
@RestController
@RequestMapping("/nursing/alertRule")
@Tag(name = "报警规则的接口")
public class AlertRuleController extends BaseController
{
    @Autowired
    private IAlertRuleService alertRuleService;

    /**
     * 查询报警规则列表
     */
    @Operation(summary = "查询报警规则列表")
    @GetMapping("/list")
    public TableDataInfo list(AlertRule alertRule)
    {
        startPage();
        List<AlertRule> list = alertRuleService.selectAlertRuleList(alertRule);
        return getDataTable(list);
    }

    /**
     * 导出报警规则列表
     */
    @Operation(summary = "导出报警规则列表")
    @Log(title = "报警规则", businessType = BusinessType.EXPORT)
    @PostMapping("/export")
    public void export(HttpServletResponse response, AlertRule alertRule)
    {
        List<AlertRule> list = alertRuleService.selectAlertRuleList(alertRule);
        ExcelUtil<AlertRule> util = new ExcelUtil<AlertRule>(AlertRule.class);
        util.exportExcel(response, list, "报警规则数据");
    }

    /**
     * 获取报警规则详细信息
     */
    @Operation(summary = "获取报警规则详细信息")
    @GetMapping(value = "/{id}")
    public AjaxResult getInfo(@Parameter(description = "报警规则ID", required = true)
            @PathVariable("id") Long id)
    {
        return success(alertRuleService.selectAlertRuleById(id));
    }

    /**
     * 新增报警规则
     */
    @Operation(summary = "新增报警规则")
    @PreAuthorize("@ss.hasPermi('nursing:alertRule:add')")
    @Log(title = "报警规则", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@Parameter(description = "报警规则实体")
            @RequestBody AlertRule alertRule)
    {
        return toAjax(alertRuleService.insertAlertRule(alertRule));
    }

    /**
     * 修改报警规则
     */
    @Operation(summary = "修改报警规则")
    @PreAuthorize("@ss.hasPermi('nursing:alertRule:edit')")
    @Log(title = "报警规则", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@Parameter(description = "报警规则实体")
            @RequestBody AlertRule alertRule)
    {
        return toAjax(alertRuleService.updateAlertRule(alertRule));
    }

    /**
     * 删除报警规则
     */
    @Operation(summary = "删除报警规则")
    @PreAuthorize("@ss.hasPermi('nursing:alertRule:remove')")
    @Log(title = "报警规则", businessType = BusinessType.DELETE)
	@DeleteMapping("/{ids}")
    public AjaxResult remove(@PathVariable Long[] ids)
    {
        return toAjax(alertRuleService.deleteAlertRuleByIds(ids));
    }

    /**
     * 手动执行一次设备 60s 离线巡检
     */
    @Operation(summary = "手动执行设备心跳离线巡检")
    @PostMapping("/checkOffline")
    public AjaxResult checkOffline(
            @Parameter(description = "心跳超时阈值(秒)，默认60s") @RequestParam(value = "thresholdSec", defaultValue = "60") long thresholdSec)
    {
        return success(alertRuleService.checkOfflineDevices(thresholdSec));
    }

    /**
     * 手动触发一次全量快照规则过滤
     */
    @Operation(summary = "手动触发一次全量快照告警评估")
    @PostMapping("/triggerFilter")
    public AjaxResult triggerFilter()
    {
        alertRuleService.alertFilter();
        return success("已完成一轮全量快照评估");
    }
}
