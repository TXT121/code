package com.zzyl.nursing.service;

import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.extension.service.IService;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.dto.DeviceDto;
import com.zzyl.nursing.dto.DeviceThresholdCmdDto;
import com.zzyl.nursing.vo.DeviceVo;
import com.zzyl.nursing.vo.ProductVo;

/**
 * 设备Service接口（OneNET + 6类环境物模型）
 *
 * @author ruoyi
 * @date 2024-09-21
 */
public interface IDeviceService extends IService<Device>
{
    Device selectDeviceById(Long id);

    List<Device> selectDeviceList(Device device);

    int insertDevice(Device device);

    int updateDevice(Device device);

    int deleteDeviceByIds(Long[] ids);

    /**
     * 按 iotId 删除设备（兼容旧前端传参）
     */
    int deleteDeviceById(String iotId);

    /**
     * 同步预设 OneNET 环境产品及物模型到 Redis
     */
    void syncProductList();

    /**
     * 查询产品列表
     */
    List<ProductVo> allProduct();

    /**
     * 注册环境监测终端
     */
    void registerDevice(DeviceDto deviceDto);

    /**
     * 查询设备详情
     */
    DeviceVo queryDeviceDetail(DeviceDto deviceDto);

    /**
     * 查询设备最新 6 类环境物模型属性状态
     */
    AjaxResult queryDevicePropertyStatus(String iotId);

    /**
     * 查询产品的 6 类环境物模型定义
     */
    AjaxResult queryThingModelPublished(String productKey);

    /**
     * 远程下发传感器分级预警阈值指令（占位持久化至 Redis 并生成 OneNET 下行主题回执）
     */
    Map<String, Object> sendThresholdCommand(DeviceThresholdCmdDto dto);

    /**
     * 查询设备当前生效的 6 类参数阈值配置
     */
    List<Map<String, Object>> getDeviceThresholds(String iotId);
}
