package usecase

import (
	"context"
	"strconv"
	"testing"
	"time"

	"github.com/hulisang/vmqfox-backend/internal/domain/payment"
	"github.com/hulisang/vmqfox-backend/internal/domain/setting"
	"github.com/hulisang/vmqfox-backend/internal/port"
)

type eventMemory struct {
	values map[string]port.PaymentEvent
}

func (r *eventMemory) RecordIfNew(_ context.Context, event port.PaymentEvent) (bool, error) {
	if old, exists := r.values[event.EventKey]; exists {
		if old.PaymentType != event.PaymentType || old.PriceCents != event.PriceCents {
			return false, port.ErrEventConflict
		}
		return false, nil
	}
	r.values[event.EventKey] = event
	return true, nil
}

func TestMonitorStableEventIDAcrossTimestampRefresh(t *testing.T) {
	now := time.Date(2026, 12, 22, 0, 0, 0, 0, time.UTC)
	events := &eventMemory{values: make(map[string]port.PaymentEvent)}
	service, err := NewMonitorService(MonitorServiceDeps{
		Transactions: &passthroughTransactions{}, Orders: stubOrderRepository{},
		PriceLocks: grantingPriceLocks{}, Settings: newMapSettings(map[string]string{setting.MerchantKey: testMerchantKey}),
		Events: events, Outbox: &recordingOutbox{}, Clock: fakeClock{now: now},
		PublicTokens: &scriptedTokens{tokens: []string{testToken(1)}},
	})
	if err != nil {
		t.Fatal(err)
	}
	first := PaymentPushInput{Timestamp: strconv.FormatInt(now.UnixMilli(), 10), Type: "1", Price: "1.00", EventID: "payment-uuid-1"}
	first.Sign = payment.PushEventSignV2(first.Type, first.Price, first.Timestamp, first.EventID, testMerchantKey)
	result, err := service.Push(context.Background(), first)
	if err != nil || result.Duplicate {
		t.Fatalf("first push: %+v %v", result, err)
	}
	retry := first
	retry.Timestamp = strconv.FormatInt(now.Add(time.Second).UnixMilli(), 10)
	retry.Sign = payment.PushEventSignV2(retry.Type, retry.Price, retry.Timestamp, retry.EventID, testMerchantKey)
	result, err = service.Push(context.Background(), retry)
	if err != nil || !result.Duplicate || len(events.values) != 1 {
		t.Fatalf("retry: %+v %v, events=%d", result, err, len(events.values))
	}
	wrong := retry
	wrong.Price = "2.00"
	wrong.Sign = payment.PushEventSignV2(wrong.Type, wrong.Price, wrong.Timestamp, wrong.EventID, testMerchantKey)
	_, err = service.Push(context.Background(), wrong)
	if code, ok := ErrorCodeOf(err); !ok || code != CodeConflict {
		t.Fatalf("event ID collision must fail: %v", err)
	}
	wrong = retry
	wrong.Sign = payment.PushSignV2(wrong.Type, wrong.Price, wrong.Timestamp, testMerchantKey)
	_, err = service.Push(context.Background(), wrong)
	if code, ok := ErrorCodeOf(err); !ok || code != CodeInvalidSignature {
		t.Fatalf("old signature cannot authenticate event ID: %v", err)
	}
	wrong.EventID = "bad&value"
	_, err = service.Push(context.Background(), wrong)
	if code, ok := ErrorCodeOf(err); !ok || code != CodeInvalidArgument {
		t.Fatalf("invalid event ID must fail: %v", err)
	}
}

func TestLegacyEventNamespaceSeparated(t *testing.T) {
	if paymentEventKey("1", "1.00", "1000") == digest("monitor-event-id", "1000") {
		t.Fatal("event ID and legacy key namespaces collide")
	}
}
