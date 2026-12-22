package usecase

import (
	"context"
	"testing"
	"time"

	"github.com/hulisang/vmqfox-backend/internal/port"
)

type failedOutboxRecorder struct {
	recordingOutbox
	called       bool
	attempts     int
	nextAttempt  time.Time
	reason       string
	markComplete bool
}

func (o *failedOutboxRecorder) MarkFailed(_ context.Context, _, _ string, attempts int, nextAttemptAt time.Time, reason string) error {
	o.called = true
	o.attempts = attempts
	o.nextAttempt = nextAttemptAt
	o.reason = reason
	return nil
}

func (o *failedOutboxRecorder) MarkDelivered(context.Context, string, string, time.Time) error {
	o.markComplete = true
	return nil
}

func TestSettleFailedContinuesRetryAfterOrderDeleted(t *testing.T) {
	now := time.Date(2026, 12, 20, 12, 0, 0, 0, time.UTC)
	outbox := &failedOutboxRecorder{}
	service := NotificationService{
		transactions: &passthroughTransactions{},
		orders:       stubOrderRepository{},
		outbox:       outbox,
	}
	message := port.OutboxMessage{ID: "notification-id", AggregateID: "deleted-order", LeaseToken: "lease", Attempts: 2}

	if err := service.settleFailed(context.Background(), message, "callback unavailable", now); err != nil {
		t.Fatal(err)
	}
	if !outbox.called || outbox.attempts != 3 || outbox.reason != "callback unavailable" {
		t.Fatalf("订单删除后仍应记录通知重试，outbox=%+v", outbox)
	}
	if !outbox.nextAttempt.Equal(now.Add(notificationBackoff(3))) {
		t.Fatalf("重试时间错误，got=%v", outbox.nextAttempt)
	}
	if outbox.markComplete {
		t.Fatal("未送达通知不得因订单删除而标记完成")
	}
}
