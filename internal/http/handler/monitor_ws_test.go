package handler

import (
	"context"
	"encoding/json"
	"log"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
	"time"

	"github.com/gin-gonic/gin"
	"github.com/gorilla/websocket"
	"github.com/hulisang/vmqfox-backend/internal/usecase"
)

type monitorWSTestService struct {
	pushes []usecase.PaymentPushInput
	hearts int
}

type monitorWSLogWriter chan string

func (writer monitorWSLogWriter) Write(value []byte) (int, error) {
	writer <- string(value)
	return len(value), nil
}

func expectMonitorWSLog(t *testing.T, lines monitorWSLogWriter, contains string) string {
	t.Helper()
	select {
	case line := <-lines:
		if !strings.Contains(line, contains) {
			t.Fatalf("expected %q, got %q", contains, line)
		}
		return line
	case <-time.After(3 * time.Second):
		t.Fatalf("timed out waiting for %q", contains)
		return ""
	}
}

func (s *monitorWSTestService) Heartbeat(_ context.Context, _ usecase.HeartbeatInput) error {
	s.hearts++
	return nil
}
func (s *monitorWSTestService) Push(_ context.Context, input usecase.PaymentPushInput) (usecase.PaymentPushResult, error) {
	s.pushes = append(s.pushes, input)
	return usecase.PaymentPushResult{Duplicate: len(s.pushes) > 1}, nil
}

func TestMonitorWebSocketAcknowledgementAndValidation(t *testing.T) {
	gin.SetMode(gin.TestMode)
	svc := &monitorWSTestService{}
	r := gin.New()
	r.GET("/api/monitor/ws", monitorWebSocketHandler(svc, nil))
	server := httptest.NewServer(r)
	defer server.Close()
	address := "ws" + strings.TrimPrefix(server.URL, "http") + "/api/monitor/ws"
	conn, _, err := websocket.DefaultDialer.Dial(address, nil)
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	for _, test := range []struct {
		body      string
		code      int
		duplicate bool
	}{
		{`{"id":"h-1","action":"heart","t":"1000","sign":"signed"}`, 200, false},
		{`{"id":"p-1","action":"push","t":"1000","sign":"signed","type":"1","price":"1.00"}`, 400, false},
		{`{"id":"p-2","action":"push","t":"1000","sign":"signed","type":"1","price":"1.00","eventId":"stable-1"}`, 200, false},
		{`{"id":"p-3","action":"push","t":"1001","sign":"signed","type":"1","price":"1.00","eventId":"stable-1"}`, 200, true},
	} {
		if err := conn.WriteMessage(websocket.TextMessage, []byte(test.body)); err != nil {
			t.Fatal(err)
		}
		var ack monitorWSAck
		if err := conn.ReadJSON(&ack); err != nil {
			t.Fatal(err)
		}
		if ack.Code != test.code || ack.Duplicate != test.duplicate {
			t.Fatalf("unexpected ACK %+v for %s", ack, test.body)
		}
	}
	if svc.hearts != 1 || len(svc.pushes) != 2 {
		t.Fatalf("unexpected invocation count: heart=%d push=%d", svc.hearts, len(svc.pushes))
	}
	query, response, err := websocket.DefaultDialer.Dial(address+"?sign=secret", nil)
	if err == nil {
		query.Close()
		t.Fatal("query-string credentials must be rejected")
	}
	if response == nil || response.StatusCode != http.StatusBadRequest {
		t.Fatalf("query-string status: %v", response)
	}
	header := http.Header{"Origin": {"https://attacker.example"}}
	cross, response, err := websocket.DefaultDialer.Dial(address, header)
	if err == nil {
		cross.Close()
		t.Fatal("cross-origin browser handshake must be rejected")
	}
	if response == nil || response.StatusCode != http.StatusForbidden {
		t.Fatalf("cross-origin status: %v", response)
	}
}

func TestMonitorWSRejectsUnknownAndNonStringParameters(t *testing.T) {
	for _, body := range []string{
		`{"id":"a","action":"push","t":123,"eventId":"e"}`,
		`{"id":"a","action":"push","t":"123","extra":"x"}`,
		`{"id":"a"}{"id":"b"}`,
	} {
		if _, ok := decodeMonitorWSRequest([]byte(body)); ok {
			t.Fatalf("accepted malformed JSON: %s", body)
		}
	}
	_, err := json.Marshal(monitorWSAck{ID: "x", Code: 200, Duplicate: true})
	if err != nil {
		t.Fatal(err)
	}
}

func TestMonitorWSLogsAuthenticatedLifecycleWithoutSecretsOrSpoofedTLS(t *testing.T) {
	gin.SetMode(gin.TestMode)
	lines := make(monitorWSLogWriter, 4)
	r := gin.New()
	r.GET("/api/monitor/ws", monitorWebSocketHandler(&monitorWSTestService{}, log.New(lines, "", 0)))
	server := httptest.NewServer(r)
	defer server.Close()
	address := "ws" + strings.TrimPrefix(server.URL, "http") + "/api/monitor/ws"

	// 拒绝带查询参数的握手，不记录其中的凭据。
	_, response, err := websocket.DefaultDialer.Dial(address+"?sign=do-not-log-query", nil)
	if err == nil || response == nil || response.StatusCode != http.StatusBadRequest {
		t.Fatalf("query handshake should be rejected: response=%v err=%v", response, err)
	}
	if response.Body != nil {
		response.Body.Close()
	}
	unauthenticated, _, err := websocket.DefaultDialer.Dial(address, nil)
	if err != nil {
		t.Fatal(err)
	}
	if err := unauthenticated.WriteMessage(websocket.TextMessage, []byte(`{"id":"bad-id","action":"unknown","sign":"bad-sign"}`)); err != nil {
		t.Fatal(err)
	}
	var rejected monitorWSAck
	if err := unauthenticated.ReadJSON(&rejected); err != nil || rejected.Code == 200 {
		t.Fatalf("unauthenticated ACK: %+v %v", rejected, err)
	}
	unauthenticated.Close()
	select {
	case unexpected := <-lines:
		t.Fatalf("unauthenticated request emitted lifecycle log: %q", unexpected)
	default:
	}
	// 转发头可被客户端伪造，不能把它当作 TLS 证据。
	conn, _, err := websocket.DefaultDialer.Dial(address, http.Header{"X-Forwarded-Proto": {"https"}})
	if err != nil {
		t.Fatal(err)
	}
	if err := conn.WriteMessage(websocket.TextMessage, []byte(`{"id":"secret-id","action":"heart","t":"1000","sign":"do-not-log-sign"}`)); err != nil {
		t.Fatal(err)
	}
	var ack monitorWSAck
	if err := conn.ReadJSON(&ack); err != nil || ack.Code != 200 {
		t.Fatalf("first ACK: %+v %v", ack, err)
	}
	first := expectMonitorWSLog(t, lines, "monitor WS authenticated backend_tls=false")
	if err := conn.WriteMessage(websocket.TextMessage, []byte(`{"id":"another-id","action":"heart","t":"1001","sign":"do-not-log-more"}`)); err != nil {
		t.Fatal(err)
	}
	if err := conn.ReadJSON(&ack); err != nil || ack.Code != 200 {
		t.Fatalf("second ACK: %+v %v", ack, err)
	}
	select {
	case unexpected := <-lines:
		t.Fatalf("repeated heartbeat emitted lifecycle log: %q", unexpected)
	default:
	}
	if err := conn.Close(); err != nil {
		t.Fatal(err)
	}
	last := expectMonitorWSLog(t, lines, "monitor WS closed backend_tls=false duration=")
	for _, secret := range []string{"do-not-log-query", "do-not-log-sign", "do-not-log-more", "secret-id", "another-id", "wss"} {
		if strings.Contains(first+last, secret) {
			t.Fatalf("lifecycle logs leaked %q: %q %q", secret, first, last)
		}
	}
}

func TestMonitorHTTPPushBindsOptionalEventID(t *testing.T) {
	gin.SetMode(gin.TestMode)
	svc := &monitorWSTestService{}
	r := gin.New()
	r.POST("/api/monitor/push", paymentPushHandler(svc))
	for _, eventID := range []string{"", "stable-1"} {
		form := url.Values{"t": {"1000"}, "type": {"1"}, "price": {"1.00"}, "sign": {"signed"}}
		if eventID != "" {
			form.Set("eventId", eventID)
		}
		request := httptest.NewRequest(http.MethodPost, "/api/monitor/push", strings.NewReader(form.Encode()))
		request.Header.Set("Content-Type", "application/x-www-form-urlencoded")
		response := httptest.NewRecorder()
		r.ServeHTTP(response, request)
		if response.Code != http.StatusOK || !strings.Contains(response.Body.String(), `"code":200`) {
			t.Fatalf("HTTP push status/body: %d %s", response.Code, response.Body.String())
		}
		if svc.pushes[len(svc.pushes)-1].EventID != eventID {
			t.Fatalf("eventId mismatch: %+v", svc.pushes)
		}
	}
}
