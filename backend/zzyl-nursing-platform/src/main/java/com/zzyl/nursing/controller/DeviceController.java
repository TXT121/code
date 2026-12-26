package com.zzyl.nursing.controller;

import com.zzyl.common.annotation.Log;
import com.zzyl.common.core.controller.BaseController;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.common.core.page.TableDataInfo;
import com.zzyl.common.enums.BusinessType;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.dto.DeviceDto;
import com.zzyl.nursing.dto.DeviceThresholdCmdDto;
import com.zzyl.nursing.service.IDeviceService;
import com.zzyl.nursing.vo.DeviceVo;
import com.zzyl.nursing.vo.ProductVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 环境监测设备Controller（OneNET 平台 + 6类环境物模型）
 *
 * @author ruoyi
 * @date 2024-09-21
 */
@RestController
@RequestMapping("/nursing/device")
@Tag(name = "环境监测设备接口")
public class DeviceController extends BaseController
{
    @Autowired
    private IDeviceService deviceService;

    @Operation(summary = "查询设备列表")
    @PreAuthorize("@ss.hasPermi('nursing:device:list')")
    @GetMapping("/list")
    public TableDataInfo list(Device device)
    {
        startPage();
        List<Device> list = deviceService.selectDeviceList(device);
        return getDataTable(list);
    }

    @Operation(summary = "获取设备详细信息")
    @GetMapping("/{id}")
    public AjaxResult getInfo(@PathVariable("id") Long id)
    {
        return success(deviceService.selectDeviceById(id));
    }

    @Operation(summary = "同步OneNET产品列表")
    @PostMapping("/syncProductList")
    public AjaxResult syncProductList() {
        deviceService.syncProductList();
        return success();
    }

    @Operation(summary = "获取产品列表")
    @GetMapping("/allProduct")
    public AjaxResult allProduct() {
        List<ProductVo> list = deviceService.allProduct();
        return success(list);
    }

    @Operation(summary = "注册环境监测设备")
    @Log(title = "设备管理", businessType = BusinessType.INSERT)
    @PostMapping("/register")
    public AjaxResult registerDevice(@RequestBody DeviceDto deviceDto) {
        deviceService.registerDevice(deviceDto);
        return success();
    }

    @Operation(summary = "查询设备详情")
    @PostMapping("/queryDeviceDetail")
    public AjaxResult queryDeviceDetail(@RequestBody DeviceDto deviceDto) {
        DeviceVo deviceVo = deviceService.queryDeviceDetail(deviceDto);
        return success(deviceVo);
    }

    @Operation(summary = "查询设备6类环境物模型实时状态")
    @PostMapping("/queryDevicePropertyStatus")
    public AjaxResult queryDevicePropertyStatus(@RequestBody DeviceDto deviceDto) {
        return deviceService.queryDevicePropertyStatus(deviceDto.getIotId());
    }

    @Operation(summary = "查询产品6类环境物模型定义")
    @PostMapping("/queryThingModelPublished")
    public AjaxResult queryThingModelPublished(@RequestBody(required = false) DeviceDto deviceDto) {
        String productKey = deviceDto != null ? deviceDto.getProductKey() : null;
        return deviceService.queryThingModelPublished(productKey);
    }

    @Operation(summary = "修改设备信息")
    @Log(title = "设备管理", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@RequestBody Device device) {
        return toAjax(deviceService.updateDevice(device));
    }

    @Operation(summary = "删除设备（按iotId或id）")
    @Log(title = "设备管理", businessType = BusinessType.DELETE)
    @DeleteMapping
    public AjaxResult delete(@RequestBody DeviceDto deviceDto) {
        if (StringUtils.isNotEmpty(deviceDto.getIotId())) {
            return toAjax(deviceService.deleteDeviceById(deviceDto.getIotId()));
        }
        if (deviceDto.getId() != null) {
            return toAjax(deviceService.deleteDeviceByIds(new Long[]{ deviceDto.getId() }));
        }
        return error("请指定设备 iotId 或 id");
    }

    @Operation(summary = "批量删除设备")
    @Log(title = "设备管理", businessType = BusinessType.DELETE)
    @DeleteMapping("/{ids}")
    public AjaxResult remove(@PathVariable Long[] ids) {
        return toAjax(deviceService.deleteDeviceByIds(ids));
    }

    @Operation(summary = "远程下发传感器预警阈值指令（占位接口）")
    @Log(title = "阈值指令下发", businessType = BusinessType.OTHER)
    @PostMapping("/command/threshold")
    public AjaxResult sendThresholdCommand(@Valid @RequestBody DeviceThresholdCmdDto dto) {
        return success(deviceService.sendThresholdCommand(dto));
    }

    @Operation(summary = "查询设备当前生效阈值配置")
    @GetMapping("/command/threshold/{iotId}")
    public AjaxResult getDeviceThresholds(@PathVariable("iotId") String iotId) {
        return success(deviceService.getDeviceThresholds(iotId));
    }
}
