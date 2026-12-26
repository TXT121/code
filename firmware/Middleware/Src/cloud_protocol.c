#include "cloud_protocol.h"
#include "alarm_engine.h"
#include <ctype.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

void CloudProto_FormatFixed(char *buf, size_t buf_sz, float val, uint8_t decimals)
{
    if (buf == NULL || buf_sz == 0U) {
        return;
    }
    if (decimals == 0U) {
        long iv = (long)(val + (val >= 0.0f ? 0.5f : -0.5f));
        snprintf(buf, buf_sz, "%ld", iv);
        return;
    }

    int32_t scale = 1;
    for (uint8_t i = 0U; i < decimals; i++) {
        scale *= 10;
    }

    int32_t scaled = (int32_t)(val * (float)scale + (val >= 0.0f ? 0.5f : -0.5f));
    bool neg = (scaled < 0);
    if (neg) {
        scaled = -scaled;
    }
    int32_t int_part = scaled / scale;
    int32_t frac_part = scaled % scale;

    if (decimals == 1U) {
        snprintf(buf, buf_sz, "%s%ld.%01ld", neg ? "-" : "", (long)int_part, (long)frac_part);
    } else if (decimals == 2U) {
        snprintf(buf, buf_sz, "%s%ld.%02ld", neg ? "-" : "", (long)int_part, (long)frac_part);
    } else {
        snprintf(buf, buf_sz, "%s%ld.%03ld", neg ? "-" : "", (long)int_part, (long)frac_part);
    }
}

int CloudProto_BuildHttpNotifyJson(char *out_buf,
                                   size_t out_sz,
                                   const EnvSample_t *sample,
                                   bool rtc_synced,
                                   const char *iot_id,
                                   const char *device_name,
                                   const char *product_key)
{
    if (out_buf == NULL || out_sz == 0U || sample == NULL) {
        return -1;
    }

    char t_s[16], h_s[16], p_s[16], f_s[16], c_s[16], n_s[16];
    CloudProto_FormatFixed(t_s, sizeof(t_s), sample->values[ENV_PARAM_TEMP], 1U);
    CloudProto_FormatFixed(h_s, sizeof(h_s), sample->values[ENV_PARAM_HUMI], 1U);
    CloudProto_FormatFixed(p_s, sizeof(p_s), sample->values[ENV_PARAM_PM25], 0U);
    CloudProto_FormatFixed(f_s, sizeof(f_s), sample->values[ENV_PARAM_HCHO], 3U);
    CloudProto_FormatFixed(c_s, sizeof(c_s), sample->values[ENV_PARAM_CO2], 0U);
    CloudProto_FormatFixed(n_s, sizeof(n_s), sample->values[ENV_PARAM_NOISE], 1U);

    if (rtc_synced && sample->timestamp_sec >= 1704067200UL) {
        return snprintf(out_buf, out_sz,
                        "{\"iotId\":\"%s\",\"deviceName\":\"%s\",\"productKey\":\"%s\","
                        "\"timestamp\":%lu000,"
                        "\"params\":{\"temp\":%s,\"humi\":%s,\"pm25\":%s,"
                        "\"hcho\":%s,\"co2\":%s,\"noise\":%s}}",
                        iot_id, device_name, product_key,
                        (unsigned long)sample->timestamp_sec,
                        t_s, h_s, p_s, f_s, c_s, n_s);
    }

    /* 未校时则省略 timestamp，由服务端补齐实时接收毫秒时间戳 */
    return snprintf(out_buf, out_sz,
                    "{\"iotId\":\"%s\",\"deviceName\":\"%s\",\"productKey\":\"%s\","
                    "\"params\":{\"temp\":%s,\"humi\":%s,\"pm25\":%s,"
                    "\"hcho\":%s,\"co2\":%s,\"noise\":%s}}",
                    iot_id, device_name, product_key,
                    t_s, h_s, p_s, f_s, c_s, n_s);
}

int CloudProto_BuildOneNetPostJson(char *out_buf,
                                   size_t out_sz,
                                   uint32_t msg_id,
                                   const EnvSample_t *sample,
                                   bool rtc_synced)
{
    if (out_buf == NULL || out_sz == 0U || sample == NULL) {
        return -1;
    }

    char t_s[16], h_s[16], p_s[16], f_s[16], c_s[16], n_s[16];
    CloudProto_FormatFixed(t_s, sizeof(t_s), sample->values[ENV_PARAM_TEMP], 1U);
    CloudProto_FormatFixed(h_s, sizeof(h_s), sample->values[ENV_PARAM_HUMI], 1U);
    CloudProto_FormatFixed(p_s, sizeof(p_s), sample->values[ENV_PARAM_PM25], 0U);
    CloudProto_FormatFixed(f_s, sizeof(f_s), sample->values[ENV_PARAM_HCHO], 3U);
    CloudProto_FormatFixed(c_s, sizeof(c_s), sample->values[ENV_PARAM_CO2], 0U);
    CloudProto_FormatFixed(n_s, sizeof(n_s), sample->values[ENV_PARAM_NOISE], 1U);

    if (rtc_synced && sample->timestamp_sec >= 1704067200UL) {
        unsigned long ts = (unsigned long)sample->timestamp_sec;
        return snprintf(out_buf, out_sz,
                        "{\"id\":\"%lu\",\"version\":\"1.0\",\"params\":{"
                        "\"temp\":{\"value\":%s,\"time\":%lu000},"
                        "\"humi\":{\"value\":%s,\"time\":%lu000},"
                        "\"pm25\":{\"value\":%s,\"time\":%lu000},"
                        "\"hcho\":{\"value\":%s,\"time\":%lu000},"
                        "\"co2\":{\"value\":%s,\"time\":%lu000},"
                        "\"noise\":{\"value\":%s,\"time\":%lu000}}}",
                        (unsigned long)msg_id,
                        t_s, ts, h_s, ts, p_s, ts, f_s, ts, c_s, ts, n_s, ts);
    }

    return snprintf(out_buf, out_sz,
                    "{\"id\":\"%lu\",\"version\":\"1.0\",\"params\":{"
                    "\"temp\":{\"value\":%s},"
                    "\"humi\":{\"value\":%s},"
                    "\"pm25\":{\"value\":%s},"
                    "\"hcho\":{\"value\":%s},"
                    "\"co2\":{\"value\":%s},"
                    "\"noise\":{\"value\":%s}}}",
                    (unsigned long)msg_id,
                    t_s, h_s, p_s, f_s, c_s, n_s);
}

int CloudProto_BuildOneNetSetReplyJson(char *out_buf,
                                       size_t out_sz,
                                       const char *msg_id,
                                       int code,
                                       const char *msg)
{
    if (out_buf == NULL || out_sz == 0U) {
        return -1;
    }
    const char *id = (msg_id != NULL && msg_id[0] != '\0') ? msg_id : "0";
    const char *m  = (msg != NULL) ? msg : "success";
    return snprintf(out_buf, out_sz, "{\"id\":\"%s\",\"code\":%d,\"msg\":\"%s\"}", id, code, m);
}

static const char *find_json_key(const char *json, const char *key)
{
    char pattern[48];
    snprintf(pattern, sizeof(pattern), "\"%s\"", key);
    const char *p = strstr(json, pattern);
    if (p == NULL) {
        return NULL;
    }
    p += strlen(pattern);
    while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') {
        p++;
    }
    if (*p != ':') {
        return NULL;
    }
    p++;
    while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') {
        p++;
    }
    return p;
}

static bool extract_json_number(const char *json, const char *key, float *out_val)
{
    const char *p = find_json_key(json, key);
    if (p == NULL) {
        return false;
    }
    if (*p == 'n') { /* null */
        return false;
    }
    char *endp = NULL;
    double v = strtod(p, &endp);
    if (endp == p) {
        return false;
    }
    *out_val = (float)v;
    return true;
}

static bool extract_json_string(const char *json, const char *key, char *out, size_t out_sz)
{
    const char *p = find_json_key(json, key);
    if (p == NULL) {
        return false;
    }
    if (*p == '"') {
        p++;
        const char *q = strchr(p, '"');
        if (q == NULL) {
            return false;
        }
        size_t len = (size_t)(q - p);
        if (len >= out_sz) {
            len = out_sz - 1U;
        }
        memcpy(out, p, len);
        out[len] = '\0';
        return true;
    }
    /* 数字型 id 兼容 */
    size_t idx = 0U;
    while (isdigit((unsigned char)p[idx]) && (idx + 1U) < out_sz) {
        out[idx] = p[idx];
        idx++;
    }
    out[idx] = '\0';
    return idx > 0U;
}

static bool extract_json_bool(const char *json, const char *key, bool *out_val)
{
    const char *p = find_json_key(json, key);
    if (p == NULL) {
        return false;
    }
    if (strncmp(p, "true", 4) == 0 || *p == '1') {
        *out_val = true;
        return true;
    }
    if (strncmp(p, "false", 5) == 0 || *p == '0') {
        *out_val = false;
        return true;
    }
    return false;
}

bool CloudProto_ParseDownlinkThreshold(const char *json,
                                       ThresholdConfig_t *cfg,
                                       char *msg_id_out,
                                       size_t id_sz)
{
    if (json == NULL || cfg == NULL) {
        return false;
    }

    if (msg_id_out != NULL && id_sz > 0U) {
        if (!extract_json_string(json, "id", msg_id_out, id_sz)) {
            strncpy(msg_id_out, "0", id_sz - 1U);
            msg_id_out[id_sz - 1U] = '\0';
        }
    }

    bool updated = false;
    float v = 0.0f;
    bool b = false;

    /* 1. 支持协议文档平铺参数键名 (OneNET thing/property/set) */
    typedef struct {
        const char *key;
        EnvParamId_t param;
        uint8_t field_kind; /* 0=warn_min, 1=warn_max, 2=alarm_min, 3=alarm_max */
    } FlatThresholdMap_t;

    static const FlatThresholdMap_t k_flat_map[] = {
        { "tempWarnLow",   ENV_PARAM_TEMP,  0U },
        { "tempWarnMin",   ENV_PARAM_TEMP,  0U },
        { "tempWarnHigh",  ENV_PARAM_TEMP,  1U },
        { "tempAlarmLow",  ENV_PARAM_TEMP,  2U },
        { "tempAlarmMin",  ENV_PARAM_TEMP,  2U },
        { "tempAlarmHigh", ENV_PARAM_TEMP,  3U },
        { "humiWarnLow",   ENV_PARAM_HUMI,  0U },
        { "humiWarnMin",   ENV_PARAM_HUMI,  0U },
        { "humiWarnHigh",  ENV_PARAM_HUMI,  1U },
        { "humiAlarmLow",  ENV_PARAM_HUMI,  2U },
        { "humiAlarmMin",  ENV_PARAM_HUMI,  2U },
        { "humiAlarmHigh", ENV_PARAM_HUMI,  3U },
        { "pm25WarnHigh",  ENV_PARAM_PM25,  1U },
        { "pm25AlarmHigh", ENV_PARAM_PM25,  3U },
        { "hchoWarnHigh",  ENV_PARAM_HCHO,  1U },
        { "hchoAlarmHigh", ENV_PARAM_HCHO,  3U },
        { "co2WarnHigh",   ENV_PARAM_CO2,   1U },
        { "co2AlarmHigh",  ENV_PARAM_CO2,   3U },
        { "noiseWarnHigh", ENV_PARAM_NOISE, 1U },
        { "noiseAlarmHigh",ENV_PARAM_NOISE, 3U }
    };

    for (size_t i = 0U; i < sizeof(k_flat_map) / sizeof(k_flat_map[0]); i++) {
        if (extract_json_number(json, k_flat_map[i].key, &v)) {
            ParamThreshold_t *pt = &cfg->params[k_flat_map[i].param];
            if (k_flat_map[i].field_kind == 0U && pt->has_min) {
                pt->warn_min = v;
            } else if (k_flat_map[i].field_kind == 1U) {
                pt->warn_max = v;
            } else if (k_flat_map[i].field_kind == 2U && pt->has_min) {
                pt->alarm_min = v;
            } else if (k_flat_map[i].field_kind == 3U) {
                pt->alarm_max = v;
            }
            updated = true;
        }
    }

    /* 2. 支持后台 DeviceThresholdCmdDto 单参数结构 (functionId + warnMin/Max + alarmMin/Max) */
    char func_id[16] = {0};
    if (extract_json_string(json, "functionId", func_id, sizeof(func_id))) {
        float wmin = 0.0f, wmax = 0.0f, amin = 0.0f, amax = 0.0f;
        bool has_wmin = extract_json_number(json, "warnMin", &wmin);
        bool has_wmax = extract_json_number(json, "warnMax", &wmax);
        bool has_amin = extract_json_number(json, "alarmMin", &amin);
        bool has_amax = extract_json_number(json, "alarmMax", &amax);
        if (AlarmEngine_UpdateSingleParam(func_id, has_wmin, wmin, has_wmax, wmax,
                                          has_amin, amin, has_amax, amax)) {
            /* 同步到传入 cfg（以防调用方传入独立副本） */
            const ThresholdConfig_t *eng_cfg = AlarmEngine_GetConfig();
            for (uint8_t i = 0U; i < ENV_PARAM_COUNT; i++) {
                cfg->params[i] = eng_cfg->params[i];
            }
            updated = true;
        }
    }

    if (extract_json_number(json, "reportInterval", &v) && v >= 2.0f && v <= 300.0f) {
        cfg->report_interval_sec = (uint16_t)(v + 0.5f);
        updated = true;
    }
    if (extract_json_number(json, "durationSeconds", &v) && v >= 1.0f && v <= 120.0f) {
        cfg->duration_sec = (uint16_t)(v + 0.5f);
        updated = true;
    }
    if (extract_json_bool(json, "buzzerEnabled", &b)) {
        cfg->buzzer_enabled = b ? 1U : 0U;
        updated = true;
    }

    return updated;
}
