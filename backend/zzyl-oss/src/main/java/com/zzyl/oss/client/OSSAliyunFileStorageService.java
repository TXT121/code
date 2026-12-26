package com.zzyl.oss.client;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.CannedAccessControlList;
import com.aliyun.oss.model.DeleteObjectsRequest;
import com.aliyun.oss.model.PutObjectRequest;
import com.aliyun.oss.model.PutObjectResult;
import com.zzyl.common.config.RuoYiConfig;
import com.zzyl.common.constant.Constants;
import com.zzyl.oss.properties.AliOssConfigProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
public class OSSAliyunFileStorageService {

    @Autowired(required = false)
    OSS ossClient;

    @Autowired
    AliOssConfigProperties aliOssConfigProperties;

    /**
     * 上传文件（oss.enabled=false 时默认落盘本地目录，摆脱云端密钥与网络依赖）
     *
     * @param objectName  文件名
     * @param inputStream 文件流对象
     * @return 访问 URL
     */
    public String store(String objectName, InputStream inputStream) {
        if (inputStream == null) {
            log.error("上传文件：objectName={} 文件流为空", objectName);
            return null;
        }
        if (ossClient == null) {
            return storeLocally(objectName, inputStream);
        }
        log.info("OSS文件上传开始：{}", objectName);
        try {
            String bucketName = aliOssConfigProperties.getBucketName();
            PutObjectRequest request = new PutObjectRequest(bucketName, objectName, inputStream);
            PutObjectResult result = ossClient.putObject(request);
            ossClient.setBucketAcl(bucketName, CannedAccessControlList.PublicRead);
            if (result != null) {
                log.info("OSS文件上传成功：{}", objectName);
            }
        } catch (OSSException oe) {
            log.error("OSS文件上传错误", oe);
        } catch (ClientException ce) {
            log.error("OSS文件上传客户端错误", ce);
        }
        return "https://" + aliOssConfigProperties.getBucketName() + "."
                + aliOssConfigProperties.getEndpoint() + "/" + objectName;
    }

    /**
     * 根据 URL 删除文件
     *
     * @param pathUrl url地址（全路径）
     */
    public void delete(String pathUrl) {
        if (pathUrl == null || pathUrl.isBlank()) {
            return;
        }
        if (ossClient == null) {
            deleteLocally(pathUrl);
            return;
        }
        String prefix = "https://" + aliOssConfigProperties.getBucketName() + "." + aliOssConfigProperties.getEndpoint() + "/";
        String key = pathUrl.replace(prefix, "");
        List<String> keys = new ArrayList<>();
        keys.add(key);
        ossClient.deleteObjects(new DeleteObjectsRequest(aliOssConfigProperties.getBucketName()).withKeys(keys));
    }

    private String storeLocally(String objectName, InputStream inputStream) {
        String cleanName = objectName.replace("\\", "/").replaceAll("^/+", "");
        Path baseDir = Paths.get(RuoYiConfig.getProfile(), "oss").toAbsolutePath().normalize();
        Path target = baseDir.resolve(cleanName).normalize();
        if (!target.startsWith(baseDir)) {
            throw new IllegalArgumentException("非法文件路径: " + objectName);
        }
        try {
            Files.createDirectories(target.getParent());
            Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
            log.info("本地文件存储成功：{}", target);
            return Constants.RESOURCE_PREFIX + "/oss/" + cleanName;
        } catch (IOException e) {
            throw new IllegalStateException("本地文件存储失败: " + objectName, e);
        }
    }

    private void deleteLocally(String pathUrl) {
        String prefix = Constants.RESOURCE_PREFIX + "/oss/";
        if (!pathUrl.startsWith(prefix)) {
            return;
        }
        String rel = pathUrl.substring(prefix.length()).replace("\\", "/");
        Path baseDir = Paths.get(RuoYiConfig.getProfile(), "oss").toAbsolutePath().normalize();
        Path target = baseDir.resolve(rel).normalize();
        if (!target.startsWith(baseDir)) {
            return;
        }
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            log.warn("删除本地文件失败: {}", target, e);
        }
    }
}
