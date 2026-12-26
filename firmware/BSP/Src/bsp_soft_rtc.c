#include "bsp_soft_rtc.h"
#include <ctype.h>
#include <stdio.h>
#include <string.h>

static volatile uint32_t s_uptime_sec = 0U;
static volatile uint32_t s_unix_sec = 0U;
static volatile uint8_t  s_synced = 0U;

static bool is_leap_year(int year)
{
    return ((year % 4 == 0) && (year % 100 != 0)) || (year % 400 == 0);
}

static int month_from_abbr(const char *m)
{
    static const char *const k_months[12] = {
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };
    for (int i = 0; i < 12; i++) {
        if (strncmp(m, k_months[i], 3) == 0) {
            return i + 1;
        }
    }
    return 0;
}

static uint32_t datetime_to_unix(int year, int month, int day, int hour, int min, int sec)
{
    static const uint16_t k_days_before_month[12] = {
        0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334
    };
    uint32_t days = 0U;
    for (int y = 1970; y < year; y++) {
        days += is_leap_year(y) ? 366U : 365U;
    }
    days += k_days_before_month[month - 1];
    if (month > 2 && is_leap_year(year)) {
        days += 1U;
    }
    days += (uint32_t)(day - 1);
    return days * 86400U + (uint32_t)hour * 3600U + (uint32_t)min * 60U + (uint32_t)sec;
}

void BSP_SoftRTC_Init(void)
{
    s_uptime_sec = 0U;
    s_unix_sec = 0U;
    s_synced = 0U;
}

void BSP_SoftRTC_Tick1s(void)
{
    s_uptime_sec++;
    if (s_synced) {
        s_unix_sec++;
    }
}

void BSP_SoftRTC_SetUnixSec(uint32_t unix_sec)
{
    if (unix_sec >= 1704067200U) { /* >= 2024-01-01 00:00:00 UTC */
        s_unix_sec = unix_sec;
        s_synced = 1U;
    }
}

uint32_t BSP_SoftRTC_GetTimestampSec(void)
{
    return s_synced ? s_unix_sec : s_uptime_sec;
}

uint32_t BSP_SoftRTC_GetUptimeSec(void)
{
    return s_uptime_sec;
}

bool BSP_SoftRTC_IsSynced(void)
{
    return s_synced != 0U;
}

bool BSP_SoftRTC_ParseSntpTime(const char *sntp_str, int8_t tz_offset_hour, uint32_t *unix_sec_out)
{
    if (sntp_str == NULL || unix_sec_out == NULL) {
        return false;
    }
    const char *p = strstr(sntp_str, "+CIPSNTPTIME:");
    if (p != NULL) {
        p += strlen("+CIPSNTPTIME:");
    } else {
        p = sntp_str;
    }
    while (*p == ' ' || *p == '\t') {
        p++;
    }

    char wday[8] = {0};
    char mon_str[8] = {0};
    int day = 0, hour = 0, min = 0, sec = 0, year = 0;

    if (sscanf(p, "%7s %7s %d %d:%d:%d %d", wday, mon_str, &day, &hour, &min, &sec, &year) != 7) {
        return false;
    }
    int month = month_from_abbr(mon_str);
    if (year < 2024 || year > 2099 || month < 1 || month > 12 ||
        day < 1 || day > 31 || hour < 0 || hour > 23 ||
        min < 0 || min > 59 || sec < 0 || sec > 59) {
        return false;
    }

    uint32_t local_sec = datetime_to_unix(year, month, day, hour, min, sec);
    int32_t offset_sec = (int32_t)tz_offset_hour * 3600;
    if (offset_sec > 0 && local_sec < (uint32_t)offset_sec) {
        return false;
    }
    *unix_sec_out = (uint32_t)((int64_t)local_sec - offset_sec);
    return true;
}
