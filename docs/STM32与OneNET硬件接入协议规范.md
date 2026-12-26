# STM32 + ESP8266 与 OneNET 云平台接入协议规范

> 严格对齐开题报告《基于物联网与 AI 的室内环境监测与云端预警系统》表 1 与《室内空气质量标准》（GB/T 18883—2022）。

---

## 一、终端硬件传感矩阵与采样指标

| 参数标识 (`functionId`) | 传感器型号 | MCU 接口 | 量程与精度 | 采样周期 | 一级预警 (L1) | 二级告警 (L2) |
| --- | --- | --- | --- | ---: | --- | --- |
| `temp` | SHT30 | I2C | `-10~60℃ (±0.5℃)` | 2 s | `<16℃` 或 `>28℃` | `<12℃` 或 `>32℃` |
| `humi` | SHT30 | I2C | `10~95%RH (±3%RH)` | 2 s | `<30%` 或 `>70%RH` | `<20%` 或 `>80%RH` |
| `pm25` | PMS5003 | UART | `0~500 μg/m³ (±10)` | 2 s | `>50 μg/m³` | `>75 μg/m³` |
| `hcho` | ZE08-CH2O | ADC | `0~2.00 mg/m³ (±0.02)` | 2 s | `>0.06 mg/m³` | `>0.08 mg/m³` |
| `co2` | MH-Z19C | UART | `400~5000 ppm (±(50+5%))` | 5 s | `>1000 ppm` | `>1500 ppm` |
| `noise` | MAX9814 | ADC | `30~100 dB(A) (±2.5)` | 1 s | `>55 dB(A)` | `>70 dB(A)` |

**终端 SLA 指标**：上报周期 `5s`、本地声光报警响应 `≤1s`、云端预警推送 `≤5s`、心跳保活 `30s`、离线判定阈值 `≤60s`、断网本地 SPI Flash 环形缓存 `≥2000 条`、无线通信丢包率 `≤1%`。

---

## 二、OneNET MQTT 主题与 HTTP 推送契约

### 1. MQTT 上行 / 下行 Topic 规范
- **数据上报上行 Topic**：`$sys/{productKey}/{deviceName}/thing/property/post`
- **远程阈值下发下行 Topic**（对应后台 `POST /nursing/device/command/threshold`）：
  `$sys/{productKey}/{deviceName}/thing/property/set`
- **下行阈值控制 JSON 示例**：
  ```json
  {
    "id": "1733664000001",
    "version": "1.0",
    "params": {
      "tempWarnHigh": 28.0,
      "tempAlarmHigh": 32.0,
      "co2WarnHigh": 1000,
      "co2AlarmHigh": 1500,
      "hchoWarnHigh": 0.06,
      "hchoAlarmHigh": 0.08,
      "reportInterval": 5
    }
  }
  ```

### 2. OneNET HTTP 数据推送接入（服务端入口）
- **URL 验证握手**：`GET http://<server-ip>:8080/iot/onenet/notify?msg=xxx`（原样返回 `msg` 明文）
- **实时遥测异步上行入口**：`POST http://<server-ip>:8080/iot/onenet/notify`
- **标准请求体 JSON**：
  ```json
  {
    "iotId": "onenet-a302-001",
    "deviceName": "ENV-STM32-A302",
    "productKey": "ONENET_ENV_STM32_V1",
    "timestamp": 1733664000000,
    "params": {
      "temp": 24.3,
      "humi": 52.4,
      "pm25": 28,
      "hcho": 0.034,
      "co2": 860,
      "noise": 44.5
    }
  }
  ```

---

## 三、STM32 端组包与断网续传逻辑参考（C 伪代码）

```c
typedef struct {
    uint32_t timestamp_sec;
    float    temp;
    float    humi;
    uint16_t pm25;
    float    hcho;
    uint16_t co2;
    float    noise;
} EnvSampleRecord_t;

// 1. 5s 定时器周期采集并通过 ESP8266 AT+MQTTPUB 上报
// 2. 若 Wi-Fi/MQTT 断线，按环形队列写入外部 W25Q64 SPI Flash（8MB 可存 > 20,000 条记录）
// 3. 断网重连后，按时间顺序每次批量读取 10 条历史记录补传，携带原采集 timestamp 确保云端按历史时间线还原
```

> 硬件暂未就绪时，可直接运行项目内置模拟器 `scripts/simulate_stm32_nodes.py` 代替真实 ESP8266 持续发送完全一致协议的数据包。
