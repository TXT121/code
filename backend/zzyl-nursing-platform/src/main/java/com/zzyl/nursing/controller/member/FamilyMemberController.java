package com.zzyl.nursing.controller.member;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zzyl.common.core.controller.BaseController;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.common.core.domain.R;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.nursing.constant.EnvThingModelConstants;
import com.zzyl.nursing.domain.AlertData;
import com.zzyl.nursing.domain.Device;
import com.zzyl.nursing.dto.DeviceDto;
import com.zzyl.nursing.dto.EnvDiagnosisRequestDto;
import com.zzyl.nursing.dto.UserLoginRequestDto;
import com.zzyl.nursing.service.IAlertDataService;
import com.zzyl.nursing.service.IDeviceDataService;
import com.zzyl.nursing.service.IDeviceService;
import com.zzyl.nursing.service.IEnvDataIngestService;
import com.zzyl.nursing.service.IFamilyMemberService;
import com.zzyl.nursing.service.IHealthAssessmentService;
import com.zzyl.nursing.vo.DeviceDataGraphVo;
import com.zzyl.nursing.vo.LoginVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 移动端 / 微信小程序兼容接口 Controller（支持免微信 AppID 演示模式与实机联调）
 */
@RestController
@RequestMapping("/member/user")
@Tag(name = "移动端与小程序环境监测接口")
public class FamilyMemberController extends BaseController
{
    @Autowired
    private IFamilyMemberService familyMemberService;

    @Autowired
    private IDeviceService deviceService;

    @Autowired
    private IDeviceDataService deviceDataService;

    @Autowired
    private IEnvDataIngestService envDataIngestService;

    @Autowired
    private IAlertDataService alertDataService;

    @Autowired
    private IHealthAssessmentService healthAssessmentService;

    @PostMapping("/login")
    @Operation(summary = "移动端/小程序登录（支持免微信演示模式）")
    public AjaxResult login(@RequestBody(required = false) UserLoginRequestDto dto)
    {
        UserLoginRequestDto safeDto = dto != null ? dto : new UserLoginRequestDto();
        if (StringUtils.isEmpty(safeDto.getCode()))
        {
            safeDto.setCode("mock_demo_01");
        }
        LoginVo loginVo = familyMemberService.login(safeDto);
        return success(loginVo);
    }

    @GetMapping("/devices")
    @Operation(summary = "移动端查询全部监测点位实时遥测与 IAQ 评估")
    public AjaxResult devices()
    {
        List<Device> deviceList = deviceService.list(Wrappers.<Device>lambdaQuery().orderByAsc(Device::getId));
        Map<String, Object> snapResp = envDataIngestService.getLiveSnapshots();
        Map<String, Map<String, Object>> snapByIot = new HashMap<>();
        Object rawDevs = snapResp.get("devices");
        if (rawDevs instanceof List<?> devSnaps)
        {
            for (Object item : devSnaps)
            {
                if (item instanceof Map<?, ?> m && m.get("iotId") != null)
                {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> typed = (Map<String, Object>) m;
                    snapByIot.put(String.valueOf(m.get("iotId")), typed);
                }
            }
        }

        List<Map<String, Object>> cards = new ArrayList<>();
        for (Device dev : deviceList)
        {
            Map<String, Object> snap = snapByIot.get(dev.getIotId());
            @SuppressWarnings("unchecked")
            Map<String, Object> values = snap != null && snap.get("values") instanceof Map<?, ?>
                    ? (Map<String, Object>) snap.get("values")
                    : new LinkedHashMap<>();

            int penalty = 0;
            String worstStatus = "normal";
            for (Map<String, Object> spec : EnvThingModelConstants.THING_MODELS)
            {
                String fid = String.valueOf(spec.get("functionId"));
                Object v = values.get(fid);
                if (v == null)
                {
                    continue;
                }
                String st = EnvThingModelConstants.evaluateStatus(spec, String.valueOf(v));
                if ("alarm".equals(st))
                {
                    penalty += 22;
                    worstStatus = "alarm";
                }
                else if ("warn".equals(st))
                {
                    penalty += 9;
                    if (!"alarm".equals(worstStatus))
                    {
                        worstStatus = "warn";
                    }
                }
            }
            int iaqScore = Math.max(45, 98 - penalty);

            Map<String, Object> card = new LinkedHashMap<>();
            card.put("iotId", dev.getIotId());
            card.put("deviceName", dev.getDeviceName());
            card.put("nickname", dev.getNickname());
            card.put("location", dev.getDeviceDescription());
            card.put("status", dev.getStatus());
            card.put("online", snap != null && Boolean.TRUE.equals(snap.get("online")));
            card.put("alarmTime", snap != null ? snap.get("alarmTime") : "--");
            card.put("values", values);
            card.put("iaqScore", iaqScore);
            card.put("envStatus", worstStatus);
            cards.add(card);
        }
        return success(cards);
    }

    @GetMapping("/alerts")
    @Operation(summary = "移动端查询近期环境预警记录")
    public AjaxResult alerts(
            @RequestParam(value = "iotId", required = false) String iotId,
            @RequestParam(value = "status", required = false) Integer status,
            @RequestParam(value = "limit", defaultValue = "20") int limit)
    {
        int safeLimit = Math.max(1, Math.min(100, limit));
        LambdaQueryWrapper<AlertData> qw = Wrappers.<AlertData>lambdaQuery()
                .orderByDesc(AlertData::getId)
                .last("LIMIT " + safeLimit);
        if (StringUtils.isNotEmpty(iotId))
        {
            qw.eq(AlertData::getIotId, iotId.trim());
        }
        if (status != null)
        {
            qw.eq(AlertData::getStatus, status);
        }
        return success(alertDataService.list(qw));
    }

    @GetMapping("/diagnosis/latest")
    @Operation(summary = "移动端获取指定终端最新一份 AI 环境诊断报告")
    public AjaxResult latestDiagnosis(@RequestParam("iotId") String iotId)
    {
        return success(healthAssessmentService.selectLatestByIotId(iotId));
    }

    @PostMapping("/diagnosis/generate")
    @Operation(summary = "移动端一键生成 24h AI 环境诊断报告")
    public AjaxResult generateDiagnosis(@RequestBody EnvDiagnosisRequestDto dto)
    {
        return success(healthAssessmentService.generateEnvDiagnosis(dto));
    }

    @PostMapping("/QueryDevicePropertyStatus")
    @Operation(summary = "查询指定设备的物模型运行状态")
    public AjaxResult queryDevicePropertyStatus(@RequestBody DeviceDto request)
    {
        return deviceService.queryDevicePropertyStatus(request.getIotId());
    }

    @GetMapping("/queryDeviceDataListByDay")
    @Operation(summary = "按天查询设备数据")
    public R<List<DeviceDataGraphVo>> queryDeviceDataByDay(
            String iotId, String functionId, Long startTime, Long endTime)
    {
        List<DeviceDataGraphVo> list = deviceDataService.queryDeviceDataByDay(iotId, functionId, startTime, endTime);
        return R.ok(list);
    }

    @GetMapping("/queryDeviceDataListByWeek")
    @Operation(summary = "按周查询设备数据")
    public R<List<DeviceDataGraphVo>> queryDeviceDataListByWeek(
            @Parameter(description = "物联网设备id") @RequestParam("iotId") String iotId,
            @Parameter(description = "功能ID") @RequestParam("functionId") String functionId,
            @Parameter(description = "开始时间") @RequestParam("startTime") Long startTime,
            @Parameter(description = "结束时间") @RequestParam("endTime") Long endTime)
    {
        List<DeviceDataGraphVo> list = deviceDataService.queryDeviceDataByWeek(iotId, functionId, startTime, endTime);
        return R.ok(list);
    }
}
