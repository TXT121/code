package com.zzyl.nursing.service;

import java.util.List;
import com.baomidou.mybatisplus.extension.service.IService;
import com.zzyl.nursing.domain.HealthAssessment;
import com.zzyl.nursing.dto.EnvDiagnosisRequestDto;
import com.zzyl.nursing.dto.HealthAssessmentDto;

/**
 * AI 室内环境健康评估 Service 接口
 */
public interface IHealthAssessmentService extends IService<HealthAssessment>
{
    public HealthAssessment selectHealthAssessmentById(Long id);

    public List<HealthAssessment> selectHealthAssessmentList(HealthAssessment healthAssessment);

    public Long insertHealthAssessment(HealthAssessmentDto healthAssessmentDto);

    public int updateHealthAssessment(HealthAssessment healthAssessment);

    public int deleteHealthAssessmentByIds(Long[] ids);

    public int deleteHealthAssessmentById(Long id);

    /**
     * 基于 Redis 实时快照 + MySQL 近 N 小时历史数据 + 告警流水生成 AI 环境诊断报告（含超时降级兜底）
     */
    HealthAssessment generateEnvDiagnosis(EnvDiagnosisRequestDto request);

    /**
     * 查询指定监测终端最新一份环境诊断报告
     */
    HealthAssessment selectLatestByIotId(String iotId);
}
