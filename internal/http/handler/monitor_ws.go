package handler

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"log"
	"net/http"
	"time"

	"github.com/gin-gonic/gin"
	"github.com/gorilla/websocket"
	"github.com/hulisang/vmqfox-backend/internal/usecase"
)

const (
	monitorWSFrameLimit        = 2048
	monitorWSIdleTimeout       = 75 * time.Second
	monitorWSWriteTimeout      = 5 * time.Second
	monitorWSOperationTimeout  = 10 * time.Second
	monitorWSRateWindow        = time.Minute
	monitorWSRateLimit         = 60
	monitorWSFirstFrameTimeout = 10 * time.Second
	monitorWSMaxConnections    = 128
)

var monitorWSSlots = make(chan struct{}, monitorWSMaxConnections)

type monitorWSRequest struct {
	ID        string `json:"id"`
	Action    string `json:"action"`
	Timestamp string `json:"t"`
	Sign      string `json:"sign"`
	Type      string `json:"type"`
	Price     string `json:"price"`
	EventID   string `json:"eventId"`
}

type monitorWSAck struct {
	ID        string `json:"id"`
	Code      int    `json:"code"`
	Message   string `json:"message"`
	Duplicate bool   `json:"duplicate,omitempty"`
}

// 升级请求不携带任何凭据。默认的 origin 校验只允许同源浏览器；无 Origin 的原生客户端可接入。
var monitorWSUpgrader = websocket.Upgrader{
	ReadBufferSize:  monitorWSFrameLimit,
	WriteBufferSize: monitorWSFrameLimit,
}

func monitorWebSocketHandler(service MonitorManager, logger *log.Logger) gin.HandlerFunc {
	if logger == nil {
		logger = log.Default()
	}
	return func(c *gin.Context) {
		if service == nil {
			writeMonitorUnavailable(c)
			return
		}
		if c.Request.URL.RawQuery != "" {
			c.JSON(http.StatusBadRequest, gin.H{"code": 400, "message": "WebSocket 地址不接受查询参数"})
			return
		}
		select {
		case monitorWSSlots <- struct{}{}:
			defer func() { <-monitorWSSlots }()
		default:
			c.JSON(http.StatusServiceUnavailable, gin.H{"code": 503, "message": "WebSocket 连接数已满"})
			return
		}
		conn, err := monitorWSUpgrader.Upgrade(c.Writer, c.Request, nil)
		if err != nil {
			return
		}
		defer conn.Close()
		// 仅成功完成签名校验的连接记录生命周期；不记录 URL、帧、签名或付款字段。
		// TLS 仅表示后端实际收到的 TLS，不能由不可信转发头推断客户端是否使用 WSS。
		backendTLS := c.Request.TLS != nil
		var authenticatedAt time.Time
		defer func() {
			if !authenticatedAt.IsZero() {
				logger.Printf("monitor WS closed backend_tls=%t duration=%s", backendTLS, time.Since(authenticatedAt))
			}
		}()
		conn.SetReadLimit(monitorWSFrameLimit)
		windowStarted := time.Now()
		frameCount := 0
		authenticated := false
		readDeadline := time.Now().Add(monitorWSFirstFrameTimeout)
		for {
			if err := conn.SetReadDeadline(readDeadline); err != nil {
				return
			}
			messageType, body, err := conn.ReadMessage()
			if err != nil {
				return
			}
			now := time.Now()
			if now.Sub(windowStarted) >= monitorWSRateWindow {
				windowStarted, frameCount = now, 0
			}
			frameCount++
			if frameCount > monitorWSRateLimit {
				_ = writeMonitorWSAck(conn, monitorWSAck{Code: 429, Message: "请求过于频繁"})
				return
			}
			ack := monitorWSAck{Code: 400, Message: "请求参数格式错误"}
			if messageType == websocket.TextMessage {
				request, ok := decodeMonitorWSRequest(body)
				if ok {
					ack = processMonitorWSRequest(c.Request.Context(), service, request)
					if ack.Code == 200 {
						authenticated = true
						readDeadline = time.Now().Add(monitorWSIdleTimeout)
					}
				}
			}
			if err := writeMonitorWSAck(conn, ack); err != nil {
				return
			}
			if authenticated && authenticatedAt.IsZero() {
				authenticatedAt = time.Now()
				logger.Printf("monitor WS authenticated backend_tls=%t", backendTLS)
			}
			if !authenticated {
				return
			}
		}
	}
}

func decodeMonitorWSRequest(body []byte) (monitorWSRequest, bool) {
	var request monitorWSRequest
	decoder := json.NewDecoder(bytes.NewReader(body))
	decoder.DisallowUnknownFields()
	if decoder.Decode(&request) != nil || decoder.Decode(new(any)) != io.EOF {
		return monitorWSRequest{}, false
	}
	return request, true
}

func processMonitorWSRequest(parent context.Context, service MonitorManager, request monitorWSRequest) monitorWSAck {
	ack := monitorWSAck{ID: request.ID, Code: 400, Message: "请求参数格式错误"}
	if request.ID == "" || len(request.ID) > 128 {
		ack.ID = ""
		return ack
	}
	ctx, cancel := context.WithTimeout(parent, monitorWSOperationTimeout)
	defer cancel()
	switch request.Action {
	case "heart":
		if request.Type != "" || request.Price != "" || request.EventID != "" {
			return ack
		}
		if err := service.Heartbeat(ctx, usecase.HeartbeatInput{Timestamp: request.Timestamp, Sign: request.Sign}); err != nil {
			return monitorWSError(request.ID, err)
		}
		return monitorWSAck{ID: request.ID, Code: 200, Message: "心跳更新成功"}
	case "push":
		// WS 必须携带稳定 ID；旧版无 ID 的签名只用于 HTTP 兼容。
		if request.EventID == "" {
			return ack
		}
		result, err := service.Push(ctx, usecase.PaymentPushInput{
			Timestamp: request.Timestamp,
			Type:      request.Type,
			Price:     request.Price,
			Sign:      request.Sign,
			EventID:   request.EventID,
		})
		if err != nil {
			return monitorWSError(request.ID, err)
		}
		message := "成功"
		if result.Matched && !result.Duplicate {
			message = "订单支付成功"
		}
		return monitorWSAck{ID: request.ID, Code: 200, Message: message, Duplicate: result.Duplicate}
	default:
		return ack
	}
}

func monitorWSError(id string, err error) monitorWSAck {
	var appError *usecase.Error
	if errors.As(err, &appError) {
		code := 400
		if appError.Code == usecase.CodeDependency {
			code = 500
		}
		return monitorWSAck{ID: id, Code: code, Message: appError.Message}
	}
	return monitorWSAck{ID: id, Code: 500, Message: "订单处理失败"}
}

func writeMonitorWSAck(conn *websocket.Conn, ack monitorWSAck) error {
	if err := conn.SetWriteDeadline(time.Now().Add(monitorWSWriteTimeout)); err != nil {
		return err
	}
	return conn.WriteJSON(ack)
}
