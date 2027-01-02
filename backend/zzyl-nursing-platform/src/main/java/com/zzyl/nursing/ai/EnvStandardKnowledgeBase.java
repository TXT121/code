package com.zzyl.nursing.ai;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * GB/T 18883-2022 室内空气质量标准与平台规范轻量 RAG 检索器
 * （零外部向量库依赖，按关键词权重检索 Top-K 权威条文注入提示词，抑制大模型幻觉）
 */
@Component
public class EnvStandardKnowledgeBase
{
    public record KnowledgeChunk(String id, String title, List<String> keywords, String content)
    {
    }

    private static final List<KnowledgeChunk> CHUNKS = List.of(
            new KnowledgeChunk(
                    "hcho",
                    "甲醛（HCHO）GB/T 18883-2022 标准与排查",
                    List.of("甲醛", "hcho", "装修", "异味", "刺鼻", "ze08", "0.06", "0.08", "家具"),
                    "甲醛国标限值：1h 均值 ≤0.08 mg/m³。平台双级阈值：L1 一级预警 >0.06 mg/m³，L2 二级告警 >0.08 mg/m³。"
                            + "终端传感器型号：ZE08-CH2O（ADC 采集，量程 0~2.00 mg/m³）。"
                            + "处置建议：立即持续开窗通风形成对流；必要时配合除醛活性炭/光触媒净化器；重点排查新家具板材、胶合剂与密闭柜体。"
            ),
            new KnowledgeChunk(
                    "co2",
                    "二氧化碳（CO2）GB/T 18883-2022 标准与排查",
                    List.of("二氧化碳", "co2", "闷", "困", "缺氧", "换气", "通风", "mh-z19c", "1000", "1500"),
                    "二氧化碳国标限值：日均值 ≤1000 ppm。平台双级阈值：L1 一级预警 >1000 ppm，L2 二级告警 >1500 ppm。"
                            + "终端传感器型号：MH-Z19C（UART 串口，量程 400~5000 ppm）。"
                            + "处置建议：开启新风系统或开窗换气；减少密闭空间人员聚集并避免长时间门窗紧闭。"
            ),
            new KnowledgeChunk(
                    "pm25",
                    "细颗粒物（PM2.5）GB/T 18883-2022 标准与排查",
                    List.of("pm2.5", "pm25", "颗粒物", "雾霾", "粉尘", "灰尘", "pms5003", "50", "75", "净化"),
                    "PM2.5 国标参考限值：日均值 ≤50 μg/m³。平台双级阈值：L1 一级预警 >50 μg/m³，L2 二级告警 >75 μg/m³。"
                            + "终端传感器型号：PMS5003（UART 激光散射，量程 0~500 μg/m³）。"
                            + "处置建议：室外重污染时关闭门窗并开启 HEPA 空气净化器；检查净化器滤网寿命与传感器进风口是否积灰。"
            ),
            new KnowledgeChunk(
                    "temp",
                    "环境温度（temp）舒适区间与排查",
                    List.of("温度", "过热", "过冷", "太热", "太冷", "空调", "sht30", "16", "28", "12", "32"),
                    "平台双级阈值：L1 一级预警 <16℃ 或 >28℃，L2 二级告警 <12℃ 或 >32℃。"
                            + "终端传感器型号：SHT30（I2C 接口，量程 -10~60℃）。"
                            + "处置建议：通过空调/暖通设备调节至 18~26℃ 舒适区间；排查终端是否紧邻散热口或阳光直射。"
            ),
            new KnowledgeChunk(
                    "humi",
                    "相对湿度（humi）标准与排查",
                    List.of("湿度", "干燥", "潮湿", "发霉", "除湿", "加湿", "sht30", "30", "70", "20", "80"),
                    "平台双级阈值：L1 一级预警 <30%RH 或 >70%RH，L2 二级告警 <20%RH 或 >80%RH。"
                            + "终端传感器型号：SHT30（I2C 接口，量程 10~95%RH）。"
                            + "处置建议：高于 70% 开启除湿机并通风防霉菌滋生；低于 30% 使用加湿器并留意避免水雾直喷传感器。"
            ),
            new KnowledgeChunk(
                    "noise",
                    "环境噪声（noise）标准与排查",
                    List.of("噪声", "噪音", "吵", "分贝", "db", "max9814", "55", "70"),
                    "平台双级阈值：L1 一级预警 >55 dB(A)，L2 二级告警 >70 dB(A)。"
                            + "终端传感器型号：MAX9814（ADC 采集，量程 30~100 dB(A)）。"
                            + "处置建议：排查风机、设备共振或施工源；注意区分瞬时开门/碰撞声与持续超标。"
            ),
            new KnowledgeChunk(
                    "system_alert",
                    "智境云测平台告警防误报、离线巡检与断网补传规范",
                    List.of("离线", "心跳", "告警", "预警", "误报", "毛刺", "沉默期", "补传", "断网", "w25q64", "传感器", "滑窗"),
                    "平台核心机制：1）Redis ZSet 10s 滑动时间窗过滤传感器瞬时毛刺误报，正常样本即时清窗；"
                            + "2）规则级 TTL 沉默期防告警刷屏，同时支持 L1 沉默期内 L2 严重告警升级穿透；"
                            + "3）Quartz 每 30s 巡检心跳 ZSet，超过 60s 未上报判定设备 OFFLINE；"
                            + "4）STM32 端搭载 W25Q64 环形队列，断网期间缓存并在联网后补传（实测 700+ 条零丢包）。"
            )
    );

    public List<KnowledgeChunk> retrieveTopK(String query, int topK)
    {
        if (!StringUtils.hasText(query))
        {
            return List.of();
        }
        int safeTopK = Math.max(1, Math.min(topK, 5));
        String normalizedQuery = query.toLowerCase(Locale.ROOT);

        record ScoredChunk(KnowledgeChunk chunk, int score)
        {
        }

        List<ScoredChunk> matched = new ArrayList<>();
        for (KnowledgeChunk chunk : CHUNKS)
        {
            int score = 0;
            for (String kw : chunk.keywords())
            {
                String normalizedKw = kw.toLowerCase(Locale.ROOT);
                if (normalizedQuery.contains(normalizedKw))
                {
                    score += Math.max(2, normalizedKw.length());
                }
            }
            if (score > 0)
            {
                matched.add(new ScoredChunk(chunk, score));
            }
        }

        matched.sort(Comparator.comparingInt(ScoredChunk::score).reversed());
        return matched.stream()
                .limit(safeTopK)
                .map(ScoredChunk::chunk)
                .toList();
    }

    public String buildRagContext(String query, int topK)
    {
        List<KnowledgeChunk> hits = retrieveTopK(query, topK);
        if (hits.isEmpty())
        {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【参考知识库（GB/T 18883-2022 及平台规范，回答时请优先引用以下权威条文）】\n");
        for (int i = 0; i < hits.size(); i++)
        {
            KnowledgeChunk chunk = hits.get(i);
            sb.append(i + 1).append(". ").append(chunk.title()).append("：").append(chunk.content()).append('\n');
        }
        return sb.toString().trim();
    }
}
