package com.zzyl.common.constant;

/**
 * 缓存的key 常量
 * 
 * @author ruoyi
 */
public class CacheConstants
{
    /**
     * 登录用户 redis key
     */
    public static final String LOGIN_TOKEN_KEY = "login_tokens:";

    /**
     * 验证码 redis key
     */
    public static final String CAPTCHA_CODE_KEY = "captcha_codes:";

    /**
     * 参数管理 cache key
     */
    public static final String SYS_CONFIG_KEY = "sys_config:";

    /**
     * 字典管理 cache key
     */
    public static final String SYS_DICT_KEY = "sys_dict:";

    /**
     * 防重提交 redis key
     */
    public static final String REPEAT_SUBMIT_KEY = "repeat_submit:";

    /**
     * 限流 redis key
     */
    public static final String RATE_LIMIT_KEY = "rate_limit:";

    /**
     * 登录账户密码错误次数 redis key
     */
    public static final String PWD_ERR_CNT_KEY = "pwd_err_cnt:";

    public static final String IOT_ALL_PRODUCT_LIST = "iot:all_product";
    public static final String IOT_DEVICE_LAST_DATA = "iot:device_last_data";
    public static final String IOT_SILENT_ALERT = "iot:silent_alert:";
    public static final String IOT_COUNT_ALERT = "iot:count_alert:";

    /**
     * 设备在线心跳 ZSet (member=iotId, score=最后上报毫秒时间戳)
     */
    public static final String ENV_DEVICE_HEARTBEAT_ZSET = "env:device:heartbeat";

    /**
     * 设备远程阈值配置 Hash key 前缀
     */
    public static final String ENV_DEVICE_THRESHOLD_PREFIX = "env:device:threshold:";

    /**
     * 预警防误报 Redis ZSet 滑动时间窗 key 前缀 (env:alert:win:{iotId}:{functionId}:{ruleId})
     */
    public static final String ENV_ALERT_WINDOW_PREFIX = "env:alert:win:";

    /**
     * 预警沉默期 TTL key 前缀 (env:alert:silent:{iotId}:{functionId}:{ruleId})
     */
    public static final String ENV_ALERT_SILENT_PREFIX = "env:alert:silent:";

    /**
     * 设备离线告警沉默期 TTL key 前缀 (env:alert:offline_silent:{iotId})
     */
    public static final String ENV_OFFLINE_SILENT_PREFIX = "env:alert:offline_silent:";

    /**
     * Spring AI 环境助手多轮对话记忆 List key 前缀 (env:ai:memory:{sessionId})
     */
    public static final String ENV_AI_MEMORY_PREFIX = "env:ai:memory:";
}
