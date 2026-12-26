package com.zzyl.nursing.config;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONUtil;
import com.zzyl.nursing.vo.AlertNotifyVo;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.OnMessage;
import jakarta.websocket.OnOpen;
import jakarta.websocket.Session;
import jakarta.websocket.server.PathParam;
import jakarta.websocket.server.ServerEndpoint;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.config.annotation.EnableWebSocket;

import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 实时环境告警 WebSocket 服务端（线程安全版）
 */
@Slf4j
@Component
@EnableWebSocket
@ServerEndpoint("/ws/{sid}")
public class WebSocketServer
{
    private static final Map<String, Session> SESSION_MAP = new ConcurrentHashMap<>();

    @OnOpen
    public void onOpen(Session session, @PathParam("sid") String sid)
    {
        if (sid != null && session != null)
        {
            SESSION_MAP.put(sid, session);
            log.info("WebSocket 客户端连接建立: sid={}, 当前在线会话数={}", sid, SESSION_MAP.size());
        }
    }

    @OnMessage
    public void onMessage(Session session, String message, @PathParam("sid") String sid)
    {
        log.debug("收到 WebSocket 客户端心跳/消息: sid={}, msg={}", sid, message);
    }

    @OnClose
    public void onClose(Session session, @PathParam("sid") String sid)
    {
        if (sid != null)
        {
            SESSION_MAP.remove(sid);
            log.info("WebSocket 客户端断开: sid={}, 当前在线会话数={}", sid, SESSION_MAP.size());
        }
    }

    @OnError
    public void onError(Session session, @PathParam("sid") String sid, Throwable throwable)
    {
        if (sid != null)
        {
            SESSION_MAP.remove(sid);
        }
        log.warn("WebSocket 会话异常移除: sid={}, reason={}", sid,
                throwable != null ? throwable.getMessage() : "unknown");
    }

    /**
     * 向全量在线会话广播消息
     */
    public void sendMessageToAll(String message)
    {
        if (SESSION_MAP.isEmpty() || message == null)
        {
            return;
        }
        for (Map.Entry<String, Session> entry : SESSION_MAP.entrySet())
        {
            sendTextSafely(entry.getKey(), entry.getValue(), message);
        }
    }

    /**
     * 向指定接收人列表推送结构化报警通知
     */
    public void sendMessageToConsumer(AlertNotifyVo alertNotifyVo, Collection<Long> userIds)
    {
        if (alertNotifyVo == null || CollUtil.isEmpty(userIds) || SESSION_MAP.isEmpty())
        {
            return;
        }
        String payload = JSONUtil.toJsonStr(alertNotifyVo);
        for (Long userId : userIds)
        {
            if (userId == null)
            {
                continue;
            }
            Session session = SESSION_MAP.get(String.valueOf(userId));
            if (session != null)
            {
                sendTextSafely(String.valueOf(userId), session, payload);
            }
        }
    }

    /**
     * 获取当前在线 WebSocket 会话数
     */
    public int getOnlineSessionCount()
    {
        return SESSION_MAP.size();
    }

    private void sendTextSafely(String sid, Session session, String payload)
    {
        if (session == null || !session.isOpen())
        {
            SESSION_MAP.remove(sid);
            return;
        }
        try
        {
            synchronized (session)
            {
                if (session.isOpen())
                {
                    session.getBasicRemote().sendText(payload);
                }
            }
        }
        catch (IOException | IllegalStateException e)
        {
            log.warn("WebSocket 推送失败并移除失效连接: sid={}, err={}", sid, e.getMessage());
            SESSION_MAP.remove(sid);
        }
    }
}
