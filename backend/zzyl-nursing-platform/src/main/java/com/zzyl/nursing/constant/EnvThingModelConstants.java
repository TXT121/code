package com.zzyl.nursing.constant;

import com.zzyl.nursing.vo.ProductVo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 室内环境监测 6 类物模型及 OneNET 预设产品常量
 * 阈值依据：《室内空气质量标准》（GB/T 18883—2022）及开题报告表 1
 */
public final class EnvThingModelConstants {

    private EnvThingModelConstants() {
    }

    public static final String DEVICE_THRESHOLD_KEY_PREFIX = "env:device:threshold:";

    public static final List<ProductVo> PRESET_PRODUCTS = List.of(
            createProduct("ONENET_ENV_STM32_V1", "STM32 六参数室内环境监测终端"),
            createProduct("ONENET_ENV_AIR_PRO", "实验室高精度甲醛/CO2监测节点")
    );

    public static final List<Map<String, Object>> THING_MODELS = List.of(
            buildSpec("temp", "环境温度", "℃", "SHT30", "I2C", "2s", "-10~60℃ (±0.5℃)",
                    16.0, 28.0, 12.0, 32.0, "<16℃ 或 >28℃", "<12℃ 或 >32℃", "24.3"),
            buildSpec("humi", "相对湿度", "%RH", "SHT30", "I2C", "2s", "10~95%RH (±3%RH)",
                    30.0, 70.0, 20.0, 80.0, "<30% 或 >70%RH", "<20% 或 >80%RH", "52.4"),
            buildSpec("pm25", "细颗粒物 PM2.5", "μg/m³", "PMS5003", "UART", "2s", "0~500 μg/m³ (±10)",
                    null, 50.0, null, 75.0, ">50 μg/m³", ">75 μg/m³", "28"),
            buildSpec("hcho", "甲醛 HCHO", "mg/m³", "ZE08-CH2O", "ADC", "2s", "0~2.00 mg/m³ (±0.02)",
                    null, 0.06, null, 0.08, ">0.06 mg/m³", ">0.08 mg/m³", "0.034"),
            buildSpec("co2", "二氧化碳 CO2", "ppm", "MH-Z19C", "UART", "5s", "400~5000 ppm (±50+5%)",
                    null, 1000.0, null, 1500.0, ">1000 ppm", ">1500 ppm", "860"),
            buildSpec("noise", "环境噪声", "dB(A)", "MAX9814", "ADC", "1s", "30~100 dB(A) (±2.5)",
                    null, 55.0, null, 70.0, ">55 dB(A)", ">70 dB(A)", "44.5")
    );

    private static ProductVo createProduct(String key, String name) {
        ProductVo vo = new ProductVo();
        vo.setProductKey(key);
        vo.setProductName(name);
        return vo;
    }

    private static Map<String, Object> buildSpec(
            String functionId,
            String functionName,
            String unit,
            String sensorChip,
            String interfaceType,
            String samplePeriod,
            String rangeText,
            Double warnMin,
            Double warnMax,
            Double alarmMin,
            Double alarmMax,
            String warnDesc,
            String alarmDesc,
            String defaultValue) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("functionId", functionId);
        map.put("functionName", functionName);
        map.put("unit", unit);
        map.put("sensorChip", sensorChip);
        map.put("interfaceType", interfaceType);
        map.put("samplePeriod", samplePeriod);
        map.put("rangeText", rangeText);
        map.put("warnMin", warnMin);
        map.put("warnMax", warnMax);
        map.put("alarmMin", alarmMin);
        map.put("alarmMax", alarmMax);
        map.put("warnDesc", warnDesc);
        map.put("alarmDesc", alarmDesc);
        map.put("defaultValue", defaultValue);
        map.put("dataType", "DOUBLE");
        return map;
    }

    public static Map<String, Object> findSpec(String functionId) {
        for (Map<String, Object> spec : THING_MODELS) {
            if (spec.get("functionId").equals(functionId)) {
                return spec;
            }
        }
        return null;
    }

    public static String evaluateStatus(Map<String, Object> spec, String rawValue) {
        if (spec == null || rawValue == null || rawValue.isBlank()) {
            return "normal";
        }
        try {
            double val = Double.parseDouble(rawValue.trim());
            Double alarmMin = (Double) spec.get("alarmMin");
            Double alarmMax = (Double) spec.get("alarmMax");
            if ((alarmMin != null && val < alarmMin) || (alarmMax != null && val > alarmMax)) {
                return "alarm";
            }
            Double warnMin = (Double) spec.get("warnMin");
            Double warnMax = (Double) spec.get("warnMax");
            if ((warnMin != null && val < warnMin) || (warnMax != null && val > warnMax)) {
                return "warn";
            }
            return "normal";
        } catch (NumberFormatException e) {
            return "normal";
        }
    }
}
