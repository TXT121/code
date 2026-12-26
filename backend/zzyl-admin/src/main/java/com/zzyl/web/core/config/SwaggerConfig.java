package com.zzyl.web.core.config;

import com.zzyl.common.config.RuoYiConfig;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 / Knife4j 接口文档配置
 *
 * @author ruoyi
 */
@Configuration
public class SwaggerConfig
{
    private static final String SECURITY_SCHEME_NAME = "Authorization";

    /** 系统基础配置 */
    @Autowired
    private RuoYiConfig ruoyiConfig;

    /**
     * 创建 OpenAPI 文档配置
     */
    @Bean
    public OpenAPI createRestApi()
    {
        return new OpenAPI()
                .info(new Info()
                        .title("室内环境监测与云端预警系统_接口文档")
                        .description("用于室内环境监测点位、6类传感器设备、分级预警及AI诊断接口管理")
                        .contact(new Contact().name(ruoyiConfig.getName()))
                        .version("版本号:" + ruoyiConfig.getVersion()))
                .addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME_NAME))
                .components(new Components()
                        .addSecuritySchemes(SECURITY_SCHEME_NAME, new SecurityScheme()
                                .name(SECURITY_SCHEME_NAME)
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)));
    }
}
