package com.zzyl.nursing.service.impl;

import cn.hutool.core.util.ObjectUtil;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.zzyl.common.utils.StringUtils;
import com.zzyl.nursing.service.WechatService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 微信登录与手机号解析服务（支持 wechat.mock-login=true 免微信 AppID 演示模式）
 */
@Slf4j
@Service
public class WechatServiceImpl implements WechatService
{
    private static final String REQUEST_URL = "https://api.weixin.qq.com/sns/jscode2session?grant_type=authorization_code";
    private static final String TOKEN_URL = "https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential";
    private static final String PHONE_REQUEST_URL = "https://api.weixin.qq.com/wxa/business/getuserphonenumber?access_token=";

    @Value("${wechat.mock-login:true}")
    private boolean mockLogin;

    @Value("${wechat.appId:}")
    private String appId;

    @Value("${wechat.appSecret:}")
    private String appSecret;

    @Override
    public String getOpenid(String code)
    {
        if (mockLogin || (StringUtils.isNotEmpty(code) && code.startsWith("mock_")))
        {
            String safeCode = StringUtils.isNotEmpty(code) ? code.trim() : "demo";
            String mockOpenid = "mock_openid_" + Integer.toHexString(safeCode.hashCode());
            log.info("免微信演示模式签发体验 OpenID: code={} -> {}", safeCode, mockOpenid);
            return mockOpenid;
        }

        Map<String, Object> params = getAppConfig();
        params.put("js_code", code);

        String result = HttpUtil.get(REQUEST_URL, params);
        JSONObject jsonObject = JSONUtil.parseObj(result);
        if (ObjectUtil.isNotEmpty(jsonObject.getInt("errcode")))
        {
            throw new RuntimeException(jsonObject.getStr("errmsg"));
        }
        return jsonObject.getStr("openid");
    }

    @Override
    public String getPhone(String phoneCode)
    {
        if (mockLogin || StringUtils.isEmpty(phoneCode) || phoneCode.startsWith("mock_"))
        {
            return "13800138000";
        }

        String token = getToken();
        String url = PHONE_REQUEST_URL + token;
        Map<String, Object> params = new HashMap<>();
        params.put("code", phoneCode);

        String result = HttpUtil.post(url, JSONUtil.toJsonStr(params));
        JSONObject jsonObject = JSONUtil.parseObj(result);
        if (jsonObject.getInt("errcode") != 0)
        {
            throw new RuntimeException(jsonObject.getStr("errmsg"));
        }
        return jsonObject.getJSONObject("phone_info").getStr("phoneNumber");
    }

    private Map<String, Object> getAppConfig()
    {
        Map<String, Object> params = new HashMap<>();
        params.put("appid", appId);
        params.put("secret", appSecret);
        return params;
    }

    private String getToken()
    {
        Map<String, Object> appConfig = getAppConfig();
        String result = HttpUtil.get(TOKEN_URL, appConfig);
        JSONObject jsonObject = JSONUtil.parseObj(result);
        if (ObjectUtil.isNotEmpty(jsonObject.getInt("errcode")))
        {
            throw new RuntimeException(jsonObject.getStr("errmsg"));
        }
        return jsonObject.getStr("access_token");
    }
}
