package com.zzyl.nursing.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.zzyl.common.constant.CacheConstants;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.common.exception.base.BaseException;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.common.utils.uuid.IdUtils;
import com.zzyl.nursing.constant.EnvThingModelConstants;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.domain.DeviceData;
import com.zzyl.nursing.dto.DeviceDto;
import com.zzyl.nursing.dto.DeviceThresholdCmdDto;
import com.zzyl.nursing.mapper.DeviceDataMapper;
import com.zzyl.nursing.mapper.DeviceMapper;
import com.zzyl.nursing.service.IDeviceService;
import com.zzyl.nursing.service.IEnvDataIngestService;
import com.zzyl.nursing.vo.DeviceVo;
import com.zzyl.nursing.vo.ProductVo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 设备Service业务层处理（已解耦阿里云 IoT，切换为 OneNET 设备模型与 6 类环境参数）
 *
 * @author ruoyi
 * @date 2024-09-21
 */
@Slf4j
@Service
public class DeviceServiceImpl extends ServiceImpl<DeviceMapper, Device> implements IDeviceService
{
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private DeviceMapper deviceMapper;

    @Autowired
    private DeviceDataMapper deviceDataMapper;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @Autowired
    private IEnvDataIngestService envDataIngestService;

    @Autowired(required = false)
    private OneNetCloudBridgeService oneNetCloudBridgeService;

    @Override
    public AjaxResult queryThingModelPublished(String productKey) {
        return AjaxResult.success(EnvThingModelConstants.THING_MODELS);
    }

    @Override
    public AjaxResult queryDevicePropertyStatus(String iotId) {
        if (StringUtils.isEmpty(iotId)) {
            throw new BaseException("物联网设备ID不能为空");
        }
        Map<String, DeviceData> latestByFunction = new HashMap<>();

        // 1. 优先从 Redis Hash 读取实时快照
        Object cachedObj = redisTemplate.opsForHash().get(CacheConstants.IOT_DEVICE_LAST_DATA, iotId);
        if (cachedObj != null && StringUtils.isNotEmpty(cachedObj.toString())) {
            try {
                List<DeviceData> cachedList = JSONUtil.toList(cachedObj.toString(), DeviceData.class);
                for (DeviceData item : cachedList) {
                    if (StringUtils.isNotEmpty(item.getFunctionId())) {
                        latestByFunction.put(item.getFunctionId(), item);
                    }
                }
            } catch (Exception e) {
                log.warn("解析 Redis 设备快照失败, iotId={}", iotId, e);
            }
        }

        // 2. Redis 未命中时回查 device_data 表最新记录
        if (latestByFunction.isEmpty()) {
            List<DeviceData> dbRecords = deviceDataMapper.selectList(
                    Wrappers.<DeviceData>lambdaQuery()
                            .eq(DeviceData::getIotId, iotId)
                            .orderByDesc(DeviceData::getAlarmTime, DeviceData::getId)
                            .last("LIMIT 30")
            );
            for (DeviceData item : dbRecords) {
                if (StringUtils.isNotEmpty(item.getFunctionId()) && !latestByFunction.containsKey(item.getFunctionId())) {
                    latestByFunction.put(item.getFunctionId(), item);
                }
            }
        }

        // 3. 按 6 类标准环境物模型组装状态视图
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> spec : EnvThingModelConstants.THING_MODELS) {
            String funcId = String.valueOf(spec.get("functionId"));
            DeviceData data = latestByFunction.get(funcId);
            String value = data != null ? data.getDataValue() : null;
            String alarmTime = data != null && data.getAlarmTime() != null ? data.getAlarmTime().format(TIME_FMT) : "--";

            Map<String, Object> row = new LinkedHashMap<>(spec);
            row.put("value", value);
            row.put("hasData", data != null);
            row.put("status", EnvThingModelConstants.evaluateStatus(spec, value));
            row.put("alarmTime", alarmTime);
            result.add(row);
        }
        return AjaxResult.success(result);
    }

    @Override
    public DeviceVo queryDeviceDetail(DeviceDto deviceDto) {
        Device device = null;
        if (deviceDto.getId() != null) {
            device = getById(deviceDto.getId());
        } else if (StringUtils.isNotEmpty(deviceDto.getIotId())) {
            device = getOne(Wrappers.<Device>lambdaQuery().eq(Device::getIotId, deviceDto.getIotId()));
        }
        if (ObjectUtil.isEmpty(device)) {
            throw new BaseException("设备不存在");
        }
        return BeanUtil.toBean(device, DeviceVo.class);
    }

    @Override
    public void registerDevice(DeviceDto deviceDto) {
        if (StringUtils.isEmpty(deviceDto.getDeviceName())) {
            throw new BaseException("设备名称不能为空");
        }
        long count = count(Wrappers.<Device>lambdaQuery().eq(Device::getDeviceName, deviceDto.getDeviceName()));
        if (count > 0) {
            throw new BaseException("设备名称重复，请重新输入");
        }

        Device device = BeanUtil.toBean(deviceDto, Device.class);
        if (StringUtils.isEmpty(device.getIotId())) {
            device.setIotId("onenet-" + IdUtils.fastSimpleUUID().substring(0, 10));
        }
        if (StringUtils.isEmpty(device.getAuthInfo())) {
            device.setAuthInfo("token_" + IdUtils.fastSimpleUUID().substring(0, 14));
        }
        if (StringUtils.isEmpty(device.getProductKey())) {
            device.setProductKey("ONENET_ENV_STM32_V1");
        }
        if (StringUtils.isEmpty(device.getProductName())) {
            device.setProductName(resolveProductName(device.getProductKey()));
        }
        if (device.getLocationType() == null) {
            device.setLocationType(1);
        }
        if (device.getPhysicalLocationType() == null) {
            device.setPhysicalLocationType(device.getLocationType() == 0 ? -1 : 1);
        }
        if (StringUtils.isEmpty(device.getProtocol())) {
            device.setProtocol("MQTT");
        }
        if (device.getReportInterval() == null) {
            device.setReportInterval(5);
        }
        if (StringUtils.isEmpty(device.getStatus())) {
            device.setStatus("ONLINE");
        }
        device.setHaveEntranceGuard(0);
        device.setLastOnlineTime(LocalDateTime.now());

        try {
            save(device);
        } catch (Exception e) {
            log.error("注册设备失败", e);
            throw new BaseException("注册设备失败，请检查点位绑定是否重复");
        }
    }

    private String resolveProductName(String productKey) {
        for (ProductVo product : EnvThingModelConstants.PRESET_PRODUCTS) {
            if (product.getProductKey().equals(productKey)) {
                return product.getProductName();
            }
        }
        return "STM32 六参数室内环境监测终端";
    }

    @Override
    public List<ProductVo> allProduct() {
        String jsonStr = redisTemplate.opsForValue().get(CacheConstants.IOT_ALL_PRODUCT_LIST);
        if (StringUtils.isEmpty(jsonStr)) {
            syncProductList();
            return EnvThingModelConstants.PRESET_PRODUCTS;
        }
        List<ProductVo> list = JSONUtil.toList(jsonStr, ProductVo.class);
        return CollUtil.isEmpty(list) ? EnvThingModelConstants.PRESET_PRODUCTS : list;
    }

    @Override
    public void syncProductList() {
        redisTemplate.opsForValue().set(
                CacheConstants.IOT_ALL_PRODUCT_LIST,
                JSONUtil.toJsonStr(EnvThingModelConstants.PRESET_PRODUCTS)
        );
    }

    @Override
    public Device selectDeviceById(Long id)
    {
        return getById(id);
    }

    @Override
    public List<Device> selectDeviceList(Device device)
    {
        return deviceMapper.selectDeviceList(device);
    }

    @Override
    public int insertDevice(Device device)
    {
        return save(device) ? 1 : 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateDevice(Device device)
    {
        Device dbDevice = getById(device.getId());
        if (ObjectUtil.isEmpty(dbDevice)) {
            throw new BaseException("设备不存在");
        }
        if (device.getLocationType() != null && device.getLocationType().equals(0)) {
            device.setPhysicalLocationType(-1);
        }
        if (StringUtils.isNotEmpty(device.getProductKey()) && StringUtils.isEmpty(device.getProductName())) {
            device.setProductName(resolveProductName(device.getProductKey()));
        }
        int updated = deviceMapper.updateDevice(device);
        if (updated > 0) {
            envDataIngestService.evictDeviceCache(dbDevice.getIotId(), dbDevice.getDeviceName());
            if ((StringUtils.isNotEmpty(device.getIotId()) && !device.getIotId().trim().equals(dbDevice.getIotId()))
                    || (StringUtils.isNotEmpty(device.getDeviceName()) && !device.getDeviceName().trim().equals(dbDevice.getDeviceName()))) {
                envDataIngestService.evictDeviceCache(device.getIotId(), device.getDeviceName());
            }
        }
        return updated;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public int deleteDeviceByIds(Long[] ids)
    {
        List<Device> devices = listByIds(Arrays.asList(ids));
        boolean removed = removeByIds(Arrays.asList(ids));
        if (removed && CollUtil.isNotEmpty(devices)) {
            for (Device d : devices) {
                if (StringUtils.isNotEmpty(d.getIotId())) {
                    redisTemplate.opsForHash().delete(CacheConstants.IOT_DEVICE_LAST_DATA, d.getIotId());
                }
                envDataIngestService.evictDeviceCache(d.getIotId(), d.getDeviceName());
            }
        }
        return removed ? 1 : 0;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public int deleteDeviceById(String iotId)
    {
        if (StringUtils.isEmpty(iotId)) {
            return 0;
        }
        Device existing = getOne(Wrappers.<Device>lambdaQuery().eq(Device::getIotId, iotId), false);
        boolean removed = remove(Wrappers.<Device>lambdaQuery().eq(Device::getIotId, iotId));
        if (removed) {
            redisTemplate.opsForHash().delete(CacheConstants.IOT_DEVICE_LAST_DATA, iotId);
            envDataIngestService.evictDeviceCache(iotId, existing != null ? existing.getDeviceName() : null);
        }
        return removed ? 1 : 0;
    }

    @Override
    public Map<String, Object> sendThresholdCommand(DeviceThresholdCmdDto dto) {
        Device device = getOne(Wrappers.<Device>lambdaQuery().eq(Device::getIotId, dto.getIotId()));
        if (ObjectUtil.isEmpty(device)) {
            throw new BaseException("未找到对应设备：" + dto.getIotId());
        }
        Map<String, Object> spec = EnvThingModelConstants.findSpec(dto.getFunctionId());
        if (spec == null) {
            throw new BaseException("不支持的物模型参数标识：" + dto.getFunctionId());
        }

        String cmdId = "cmd-" + IdUtils.fastSimpleUUID().substring(0, 8);
        String topic = "$sys/" + device.getProductKey() + "/" + device.getDeviceName() + "/cmd/request/" + cmdId;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cmdId", cmdId);
        payload.put("method", "set_threshold");
        payload.put("functionId", dto.getFunctionId());
        payload.put("functionName", spec.get("functionName"));
        payload.put("warnMin", dto.getWarnMin());
        payload.put("warnMax", dto.getWarnMax());
        payload.put("alarmMin", dto.getAlarmMin());
        payload.put("alarmMax", dto.getAlarmMax());
        payload.put("durationSeconds", dto.getDurationSeconds() != null ? dto.getDurationSeconds() : 10);
        payload.put("buzzerEnabled", dto.getBuzzerEnabled() == null || dto.getBuzzerEnabled());
        payload.put("updateTime", LocalDateTime.now().format(TIME_FMT));

        String redisKey = EnvThingModelConstants.DEVICE_THRESHOLD_KEY_PREFIX + device.getIotId();
        redisTemplate.opsForHash().put(redisKey, dto.getFunctionId(), JSONUtil.toJsonStr(payload));

        Map<String, Object> oneNetParams = buildOneNetThresholdParams(dto);
        String dispatchStatus = "QUEUED_PLACEHOLDER";
        Map<String, Object> oneNetResp = null;
        if (oneNetCloudBridgeService != null && oneNetCloudBridgeService.isEnabled() && !oneNetParams.isEmpty()) {
            topic = "$sys/" + oneNetCloudBridgeService.getProductId() + "/" + device.getDeviceName() + "/thing/property/set";
            oneNetResp = oneNetCloudBridgeService.setDeviceProperties(device.getDeviceName(), oneNetParams);
            dispatchStatus = Boolean.TRUE.equals(oneNetResp.get("dispatched"))
                    ? "ONENET_MQTT_DELIVERED"
                    : "ONENET_DISPATCH_FAILED";
            log.info("已通过 OneNET Studio 下发环境阈值指令, topic={}, params={}, resp={}",
                    topic, JSONUtil.toJsonStr(oneNetParams), JSONUtil.toJsonStr(oneNetResp));
        } else {
            log.info("已下发环境阈值配置指令(占位), topic={}, payload={}", topic, JSONUtil.toJsonStr(payload));
        }

        Map<String, Object> receipt = new LinkedHashMap<>();
        receipt.put("cmdId", cmdId);
        receipt.put("iotId", device.getIotId());
        receipt.put("deviceName", device.getDeviceName());
        receipt.put("topic", topic);
        receipt.put("payload", payload);
        if (oneNetResp != null) {
            receipt.put("oneNetResponse", oneNetResp);
        }
        receipt.put("dispatchStatus", dispatchStatus);
        receipt.put("dispatchTime", LocalDateTime.now().format(TIME_FMT));
        return receipt;
    }

    private Map<String, Object> buildOneNetThresholdParams(DeviceThresholdCmdDto dto) {
        Map<String, Object> params = new LinkedHashMap<>();
        String funcId = dto.getFunctionId();
        String warnKey = switch (funcId) {
            case "temp" -> "tempWarnHigh";
            case "pm25" -> "pm25WarnHigh";
            case "hcho" -> "hchoWarnHigh";
            case "co2" -> "co2WarnHigh";
            case "noise" -> "noiseWarnHigh";
            default -> null;
        };
        String alarmKey = switch (funcId) {
            case "temp" -> "tempAlarmHigh";
            case "pm25" -> "pm25AlarmHigh";
            case "hcho" -> "hchoAlarmHigh";
            case "co2" -> "co2AlarmHigh";
            case "noise" -> "noiseAlarmHigh";
            default -> null;
        };
        if (warnKey != null && dto.getWarnMax() != null) {
            params.put(warnKey, dto.getWarnMax());
        }
        if (alarmKey != null && dto.getAlarmMax() != null) {
            params.put(alarmKey, dto.getAlarmMax());
        }
        return params;
    }

    @Override
    public List<Map<String, Object>> getDeviceThresholds(String iotId) {
        if (StringUtils.isEmpty(iotId)) {
            throw new BaseException("物联网设备ID不能为空");
        }
        String redisKey = EnvThingModelConstants.DEVICE_THRESHOLD_KEY_PREFIX + iotId;
        Map<Object, Object> overrides = redisTemplate.opsForHash().entries(redisKey);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> spec : EnvThingModelConstants.THING_MODELS) {
            String funcId = String.valueOf(spec.get("functionId"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("functionId", funcId);
            item.put("functionName", spec.get("functionName"));
            item.put("unit", spec.get("unit"));
            item.put("sensorChip", spec.get("sensorChip"));
            item.put("warnMin", spec.get("warnMin"));
            item.put("warnMax", spec.get("warnMax"));
            item.put("alarmMin", spec.get("alarmMin"));
            item.put("alarmMax", spec.get("alarmMax"));
            item.put("durationSeconds", 10);
            item.put("buzzerEnabled", true);
            item.put("customized", false);

            Object overrideJson = overrides.get(funcId);
            if (overrideJson != null) {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> custom = JSONUtil.toBean(overrideJson.toString(), Map.class);
                    item.put("warnMin", custom.get("warnMin"));
                    item.put("warnMax", custom.get("warnMax"));
                    item.put("alarmMin", custom.get("alarmMin"));
                    item.put("alarmMax", custom.get("alarmMax"));
                    item.put("durationSeconds", custom.getOrDefault("durationSeconds", 10));
                    item.put("buzzerEnabled", custom.getOrDefault("buzzerEnabled", true));
                    item.put("updateTime", custom.get("updateTime"));
                    item.put("customized", true);
                } catch (Exception e) {
                    log.warn("读取自定义阈值缓存失败, iotId={}, funcId={}", iotId, funcId, e);
                }
            }
            list.add(item);
        }
        return list;
    }
}
