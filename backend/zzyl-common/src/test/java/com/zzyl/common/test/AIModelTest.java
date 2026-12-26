package com.zzyl.common.test;

import com.baidubce.qianfan.Qianfan;
import com.baidubce.qianfan.core.auth.Auth;
import com.baidubce.qianfan.model.chat.ChatResponse;

public class AIModelTest {


    public static void main(String[] args) {
        // 使用环境变量注入百度千帆 AK/SK，避免硬编码密钥
        String ak = System.getenv().getOrDefault("BAIDU_ACCESS_KEY", "YOUR_IAM_AK");
        String sk = System.getenv().getOrDefault("BAIDU_SECRET_KEY", "YOUR_IAM_SK");
        Qianfan qianfan = new Qianfan(Auth.TYPE_OAUTH, ak, sk);

        // 指定模型
        ChatResponse resp = qianfan.chatCompletion()
                .model("ERNIE-4.0-8K-Preview")
                .addMessage("user", "帮我创建一个user用户的数据，以json格式返回")
                .temperature(0.7)
                .maxOutputTokens(2000)
                .responseFormat("json_object")
                .execute();
        System.out.println(resp.getResult());
    }
}
