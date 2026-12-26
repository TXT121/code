# STM32F103 + ESP8266 室内环境监测终端固件工程（Keil MDK 5 / HAL 库）

> 严格对齐《硬件端设计BOM引脚与联调计划.md》、《STM32与OneNET硬件接入协议规范.md》及本系统 Spring Boot 后端 `/iot/onenet/notify` 契约。

---

## 一、分层目录结构

```text
firmware/
├── EnvMonitor_STM32F103.ioc          # STM32CubeMX 零冲突引脚/时钟/外设配置（72MHz）
├── MDK-ARM/
│   └── EnvMonitor_STM32F103.uvprojx  # Keil MDK 5 工程文件（启用 MicroLIB）
├── Core/
│   ├── Inc/
│   │   ├── app_config.h              # 通信模式切换、Wi-Fi/OneNET凭据、校准与国标阈值
│   │   ├── main.h                    # 零冲突硬件引脚宏定义
│   │   ├── stm32f1xx_hal_conf.h
│   │   └── stm32f1xx_it.h
│   └── Src/
│       ├── main.c                    # 时钟/外设初始化与主循环入口
│       ├── stm32f1xx_hal_msp.c       # HAL MSP 引脚复用与 DMA 中断配置
│       └── stm32f1xx_it.c            # TIM2/DMA/USART1~3 中断服务函数
├── BSP/
│   ├── Inc & Src/bsp_board.*         # SPI1 双片选互斥锁、声光驱动、10ms 消抖按键状态机
│   ├── Inc & Src/bsp_uart.*          # USART1~3 无锁环形接收缓冲
│   └── Inc & Src/bsp_soft_rtc.*      # 软 RTC 秒节拍与 ESP8266 SNTP 解析器
├── Drivers/Sensors/
│   ├── sht30.*                       # I2C1 (PB6/PB7) 温湿度 + CRC-8 校验
│   ├── pms5003.*                     # USART2 (PA2/PA3) PM2.5 32字节流式解析
│   ├── mhz19c.*                      # USART3 (PB10/PB11) CO2 校验读取
│   ├── adc_sensors.*                 # ADC1+DMA (PA0 甲醛温漂补偿, PA1 噪声去偏置 RMS->dB(A))
│   ├── st7735.*                      # SPI1 (PA4/PB0/PB1/PA8) 128x160 彩屏 + 紧凑 6x8 字库
│   ├── w25q64.*                      # SPI1 (PB12) 8MB NOR Flash 跨页读写/擦除驱动
│   └── esp8266.*                     # USART1 (PA9/PA10/PA12) AT 引擎（支持 MQTT URC 异步捕获）
├── Middleware/
│   ├── sensor_filter.*               # 5 点去极值中值+均值滤波 & 180s 开机预热管理
│   ├── alarm_engine.*                # 双级阈值 + 10s 持续时间窗防误报状态机 + Flash 掉电保存
│   ├── flash_ring_queue.*            # 32B 定长结构 16,384 条 W25Q64 环形队列（NOR 1->0 就地标已补传）
│   └── cloud_protocol.*              # 零 malloc JSON 组包（HTTP / OneNET post）与下行阈值解析
├── App/
│   ├── app_types.h                   # 共享枚举与结构体定义
│   ├── app_ui.*                      # ST7735 三页面切换（实时监控 / 本地调参 / 系统诊断）
│   ├── app_comm.*                    # Wi-Fi/SNTP/MQTT 非阻塞重连与断网补传调度
│   └── app_scheduler.*               # 10ms/100ms/1s/2s/5s 全异步分层调度器
└── Tests/
    ├── host_hal_mock.h               # 主机侧 HAL 与 8MB NOR Flash 模拟桩
    └── test_firmware_logic.c         # 驱动算法、10s防误报、Flash补传、协议编解码全套单元测试
```

---

## 二、如何拉取 ST HAL 底包并在 Keil MDK 5 中编译

1. 本仓库仅保留工程自研源码与 `.ioc`/`.uvprojx`，不包含约 20MB 的 ST 官方 HAL/CMSIS 驱动包。
2. 用 **STM32CubeMX** 打开 `firmware/EnvMonitor_STM32F103.ioc`：
   - 核对 `Project Manager -> Toolchain / IDE` 为 **MDK-ARM V5**；
   - 点击 **GENERATE CODE**（CubeMX 会自动把 `Drivers/STM32F1xx_HAL_Driver/`、`Drivers/CMSIS/`、`Core/Src/system_stm32f1xx.c` 和 `MDK-ARM/startup_stm32f103xb.s` 填入工程目录，**注意提前备份或使用 Git 保留本工程的 `main.c` / `stm32f1xx_it.c` / `.uvprojx`**，或在 CubeMX 中仅生成底包后用 `git checkout -- Core/ MDK-ARM/EnvMonitor_STM32F103.uvprojx` 恢复自研逻辑）。
3. 双击 `MDK-ARM/EnvMonitor_STM32F103.uvprojx` 打开 Keil 5：
   - 确认 `Options for Target -> Target -> Use MicroLIB` 已勾选；
   - 若使用 `STM32F103C8T6`（64KB Flash），在 `Target` 页保持默认即可，`CBT6`（128KB Flash）100% 兼容直接编译烧录。

---

## 三、方案 B（OneNET MQTT 中转，默认启用）联调步骤

`Core/Inc/app_config.h` 默认配置 `#define APP_COMM_MODE COMM_MODE_ONENET_MQTT`：

1. **ESP8266 固件要求**：刷入支持 `AT+MQTTUSERCFG` / `AT+MQTTPUBRAW` / `AT+MQTTSUB` 的安信可/乐鑫 MQTT AT 固件（115200bps）。
2. **修改 `Core/Inc/app_config.h`**：
   - 填入 `APP_WIFI_SSID` 与 `APP_WIFI_PASSWORD`；
   - 填入在 OneNET Studio 控制台创建的 `ONENET_PRODUCT_ID`、`APP_DEVICE_NAME` 及用 Token 工具生成的 `ONENET_AUTH_TOKEN`。
3. **OneNET 控制台配置数据推送**：
   - 在 OneNET Studio「规则引擎 / 数据推送」填写后端入口 URL：`http://<你的公网或内网穿透IP>:8080/iot/onenet/notify`；
   - 控制台点击验证时，后端 `OneNetIngestController#verifyUrl`（`GET /iot/onenet/notify?msg=...`）会自动原样回显 `msg` 完成握手；
   - 终端连接 `mqtts.heclouds.com:1883` 后，每 5s 向 `$sys/{pid}/{deviceName}/thing/property/post` 上报，并订阅 `$sys/{pid}/{deviceName}/thing/property/set` 实时接收远程阈值下发并写入 W25Q64 掉电保存。

---

## 四、方案 A（局域网 HTTP 直连后端，1 行宏切换）

校内答辩现场若无外网，可在 `Core/Inc/app_config.h` 将通信模式改为：

```c
#define APP_COMM_MODE COMM_MODE_HTTP_DIRECT
#define BACKEND_HTTP_HOST "192.168.137.1" // 运行 Spring Boot 后端的电脑热点 IP
```

重新编译烧录后，ESP8266 将绕过公网直接 TCP `POST /iot/onenet/notify`，报文结构与 `OneNetNotifyDto` 100% 对齐。

---

## 五、PC 主机侧单元测试验证（无需开发板直接跑）

使用 MinGW GCC 在主机侧对传感器解析、滤波、10s 防误报状态机、W25Q64 断网 360 条补传、SNTP 解析及 JSON 协议栈进行全覆盖回归测试：

```powershell
C:\mingw64\bin\gcc.exe -DHOST_UNIT_TEST -std=c99 -Wall -Wextra -Werror `
  -I Core/Inc -I BSP/Inc -I Drivers/Sensors/Inc -I Middleware/Inc -I App/Inc -I Tests `
  BSP/Src/bsp_board.c BSP/Src/bsp_uart.c BSP/Src/bsp_soft_rtc.c `
  Drivers/Sensors/Src/sht30.c Drivers/Sensors/Src/pms5003.c Drivers/Sensors/Src/mhz19c.c `
  Drivers/Sensors/Src/adc_sensors.c Drivers/Sensors/Src/st7735.c Drivers/Sensors/Src/w25q64.c Drivers/Sensors/Src/esp8266.c `
  Middleware/Src/sensor_filter.c Middleware/Src/alarm_engine.c Middleware/Src/flash_ring_queue.c Middleware/Src/cloud_protocol.c `
  App/Src/app_ui.c App/Src/app_comm.c App/Src/app_scheduler.c `
  Tests/test_firmware_logic.c -o Tests/run_tests.exe -lm
.\Tests\run_tests.exe
```
