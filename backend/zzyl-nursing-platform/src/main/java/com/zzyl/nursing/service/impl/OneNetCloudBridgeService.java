package com.zzyl.nursing.service.impl;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.nursing.dto.OneNetNotifyDto;
import com.zzyl.nursing.service.IEnvDataIngestService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 中国移动 OneNET Studio OpenAPI 双向桥接服务
 * - 上行：定时从 iot-api.heclouds.com 拉取真实硬件 MQTT 上报的最新 6 项物模型属性，喂入高并发异步管道
 * - 下行：调用 set-device-property 将网页端远程阈值指令实时经 OneNET MQTT 下发至 STM32
 */
@Slf4j
@Service
public class OneNetCloudBridgeService {

    private static final Set<String> SENSOR_KEYS = Set.of("temp", "humi", "pm25", "hcho", "co2", "noise");

    @Value("${onenet.enabled:true}")
    private boolean enabled;

    @Value("${onenet.api-base-url:https://iot-api.heclouds.com}")
    private String apiBaseUrl;

    @Value("${onenet.product-id:}")
    private String productId;

    @Value("${onenet.product-access-key:}")
    private String productAccessKey;

    @Value("${onenet.device-name:ENV-STM32-A302}")
    private String deviceName;

    @Value("${onenet.iot-id:onenet-a302-001}")
    private String iotId;

    @Value("${onenet.poll-interval-ms:5000}")
    private long pollIntervalMs;

    @Autowired
    private IEnvDataIngestService envDataIngestService;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final AtomicLong lastSyncedTimeMs = new AtomicLong(0L);
    private ScheduledExecutorService scheduler;

    @PostConstruct
    public void start() {
        if (!enabled || StringUtils.isEmpty(productId) || StringUtils.isEmpty(productAccessKey)) {
            log.info("OneNET Studio OpenAPI 桥接未启用 (enabled={}, productId={})", enabled, productId);
            return;
        }
        long periodMs = Math.max(2000L, pollIntervalMs);
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "onenet-openapi-bridge");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::pollSafely, 3000L, periodMs, TimeUnit.MILLISECONDS);
        log.info("OneNET Studio OpenAPI 桥接已启动: productId={}, deviceName={}, iotId={}, pollIntervalMs={}",
                productId, deviceName, iotId, periodMs);
    }

    @PreDestroy
    public void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    public boolean isEnabled() {
        return enabled && StringUtils.isNotEmpty(productId) && StringUtils.isNotEmpty(productAccessKey);
    }

    public String getProductId() {
        return productId;
    }

    private void pollSafely() {
        try {
            pollLatestProperties();
        } catch (Exception e) {
            log.warn("拉取 OneNET 设备最新属性失败: {}", e.getMessage());
        }
    }

    public void pollLatestProperties() {
        if (!isEnabled()) {
            return;
        }
        String url = apiBaseUrl + "/thingmodel/query-device-property?product_id="
                + urlEncode(productId) + "&device_name=" + urlEncode(deviceName);
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(6))
                .header("authorization", buildProductToken())
                .GET()
                .build();

        try {
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200 || StringUtils.isEmpty(resp.body())) {
                log.warn("OneNET query-device-property HTTP {}", resp.statusCode());
                return;
            }
            JSONObject root = JSONUtil.parseObj(resp.body());
            if (!Integer.valueOf(0).equals(root.getInt("code"))) {
                log.warn("OneNET query-device-property 业务错误: {}", resp.body());
                return;
            }
            JSONArray data = root.getJSONArray("data");
            if (data == null || data.isEmpty()) {
                return;
            }

            Map<String, Object> params = new LinkedHashMap<>();
            long maxTimeMs = 0L;
            for (int i = 0; i < data.size(); i++) {
                JSONObject item = data.getJSONObject(i);
                if (item == null) {
                    continue;
                }
                String id = item.getStr("identifier");
                if (id == null || !SENSOR_KEYS.contains(id)) {
                    continue;
                }
                Object valObj = item.get("value");
                if (valObj == null || String.valueOf(valObj).isBlank()) {
                    continue;
                }
                try {
                    params.put(id, Double.parseDouble(String.valueOf(valObj).trim()));
                } catch (NumberFormatException ignored) {
                    continue;
                }
                Long ts = item.getLong("time");
                if (ts != null && ts > maxTimeMs) {
                    maxTimeMs = ts;
                }
            }

            if (params.isEmpty() || maxTimeMs <= lastSyncedTimeMs.get()) {
                return;
            }

            OneNetNotifyDto dto = new OneNetNotifyDto();
            dto.setIotId(iotId);
            dto.setDeviceName(deviceName);
            dto.setProductKey(productId);
            dto.setTimestamp(maxTimeMs);
            dto.setParams(params);
            envDataIngestService.ingestAsync(dto);
            lastSyncedTimeMs.set(maxTimeMs);
            log.debug("已从 OneNET 同步实时属性: device={}, ts={}, params={}", deviceName, maxTimeMs, params);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("解析 OneNET query-device-property 异常: {}", e.getMessage());
        }
    }

    public Map<String, Object> setDeviceProperties(String targetDeviceName, Map<String, Object> params) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dispatched", false);
        result.put("params", params);
        if (!isEnabled()) {
            result.put("code", -1);
            result.put("msg", "OneNET 桥接未启用");
            return result;
        }
        String devName = StringUtils.isNotEmpty(targetDeviceName) ? targetDeviceName : deviceName;
        Map<String, Object> bodyObj = new LinkedHashMap<>();
        bodyObj.put("product_id", productId);
        bodyObj.put("device_name", devName);
        bodyObj.put("params", params);
        String bodyJson = JSONUtil.toJsonStr(bodyObj);

        String url = apiBaseUrl + "/thingmodel/set-device-property";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("authorization", buildProductToken())
                .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (StringUtils.isEmpty(resp.body())) {
                result.put("code", resp.statusCode());
                result.put("msg", "空响应");
                return result;
            }
            JSONObject root = JSONUtil.parseObj(resp.body());
            Integer code = root.getInt("code", -1);
            String msg = root.getStr("msg", "");
            result.put("httpStatus", resp.statusCode());
            result.put("code", code);
            result.put("msg", msg);
            result.put("dispatched", resp.statusCode() == 200 && Integer.valueOf(0).equals(code));
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            result.put("code", -2);
            result.put("msg", "请求被中断");
            return result;
        } catch (Exception e) {
            log.warn("调用 OneNET set-device-property 失败: {}", e.getMessage());
            result.put("code", -3);
            result.put("msg", e.getMessage());
            return result;
        }
    }

    private String buildProductToken() {
        try {
            String version = "2018-10-31";
            String method = "sha1";
            String res = "products/" + productId;
            long et = Instant.now().getEpochSecond() + 3600L;
            String stringForSign = et + "\n" + method + "\n" + res + "\n" + version;

            byte[] keyBytes = Base64.getDecoder().decode(productAccessKey.trim());
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA1"));
            String signB64 = Base64.getEncoder().encodeToString(mac.doFinal(stringForSign.getBytes(StandardCharsets.UTF_8)));

            return "version=" + version
                    + "&res=" + urlEncode(res)
                    + "&et=" + et
                    + "&method=" + method
                    + "&sign=" + urlEncode(signB64);
        } catch (Exception e) {
            throw new IllegalStateException("生成 OneNET Product Token 失败", e);
        }
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
