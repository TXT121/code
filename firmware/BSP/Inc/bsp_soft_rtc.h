#ifndef BSP_SOFT_RTC_H
#define BSP_SOFT_RTC_H

#include <stdbool.h>
#include <stdint.h>

/**
 * @brief 初始化软件实时时钟（未 SNTP 校时前记录开机相对秒）
 */
void BSP_SoftRTC_Init(void);

/**
 * @brief 每秒调用一次，自增系统时间与运行秒数
 */
void BSP_SoftRTC_Tick1s(void);

/**
 * @brief 设置当前 Unix 秒级时间戳（标志已校时）
 */
void BSP_SoftRTC_SetUnixSec(uint32_t unix_sec);

/**
 * @brief 获取当前有效时间戳（已校时返回 Unix 秒，未校时返回开机相对秒）
 */
uint32_t BSP_SoftRTC_GetTimestampSec(void);

/**
 * @brief 获取系统累计运行秒数
 */
uint32_t BSP_SoftRTC_GetUptimeSec(void);

/**
 * @brief 判断是否已经通过 SNTP 校时
 */
bool BSP_SoftRTC_IsSynced(void);

/**
 * @brief 解析 ESP8266 +CIPSNTPTIME 字符串为 Unix 秒级时间戳
 *        支持格式例: "+CIPSNTPTIME:Tue Dec 08 20:15:00 2026"
 * @param sntp_str       AT 返回字符串
 * @param tz_offset_hour 配置的本地时区偏移（如东八区传 8，将本地时间还原为 UTC Unix 秒）
 * @param unix_sec_out   输出 Unix 秒
 * @return true 解析成功且年份 >= 2024
 */
bool BSP_SoftRTC_ParseSntpTime(const char *sntp_str, int8_t tz_offset_hour, uint32_t *unix_sec_out);

#endif /* BSP_SOFT_RTC_H */
