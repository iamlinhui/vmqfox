package usecase

import (
	"context"
	"strconv"
	"testing"
	"time"

	"github.com/hulisang/vmqfox-backend/internal/domain/order"
	"github.com/hulisang/vmqfox-backend/internal/domain/payment"
	"github.com/hulisang/vmqfox-backend/internal/domain/setting"
	"github.com/hulisang/vmqfox-backend/internal/port"
)

type graceOrderRepository struct {
	stubOrderRepository
	value order.Order
}

func (r *graceOrderRepository) FindExpiredPendingForUpdate(_ context.Context, before time.Time, _ int) ([]order.Order, error) {
	if r.value.State == order.StatusPending && r.value.CreatedAt.Before(before) {
		return []order.Order{r.value}, nil
	}
	return nil, nil
}

func (r *graceOrderRepository) FindPendingForUpdate(_ context.Context, typ payment.Type, amount int64) (order.Order, error) {
	if r.value.State != order.StatusPending || r.value.Type != typ || r.value.ReallyPriceCents != amount {
		return order.Order{}, port.ErrNotFound
	}
	return r.value, nil
}

func (r *graceOrderRepository) Transition(_ context.Context, id int64, from, to order.Status, changedAt time.Time) (bool, error) {
	if r.value.ID != id || r.value.State != from {
		return false, nil
	}
	r.value.State = to
	if to == order.StatusPaid {
		r.value.PaidAt = changedAt
	}
	if to == order.StatusClosed {
		r.value.ClosedAt = changedAt
	}
	return true, nil
}

type recordingPriceLocks struct {
	grantingPriceLocks
	released []string
}

func (r *recordingPriceLocks) ReleaseByOrderID(_ context.Context, orderID string) error {
	r.released = append(r.released, orderID)
	return nil
}

func graceTestOrder(now time.Time, age time.Duration) order.Order {
	return order.Order{
		ID:               1,
		OrderID:          "grace-order",
		PayID:            "merchant-grace-order",
		Type:             payment.Wechat,
		PriceCents:       1290,
		ReallyPriceCents: 1290,
		PriceText:        "12.90",
		ReallyPriceText:  "12.90",
		State:            order.StatusPending,
		CreatedAt:        now.Add(-age),
	}
}

func TestLifecycleServiceRetainsOrderAndPriceLockDuringPaymentGrace(t *testing.T) {
	now := time.Date(2026, 12, 20, 12, 0, 0, 0, time.UTC)

	t.Run("名义到期后宽限内不关闭且收银台继续确认", func(t *testing.T) {
		repo := &graceOrderRepository{value: graceTestOrder(now, 6*time.Minute)}
		locks := &recordingPriceLocks{}
		service, err := NewLifecycleService(LifecycleServiceDeps{
			Transactions: &passthroughTransactions{}, Orders: repo, PriceLocks: locks,
			Settings: newMapSettings(map[string]string{setting.CloseMinutesKey: "5"}), Clock: fakeClock{now: now},
		})
		if err != nil {
			t.Fatal(err)
		}
		stats, err := service.Maintain(context.Background(), 3*time.Minute, 100)
		if err != nil {
			t.Fatal(err)
		}
		if stats.ClosedOrders != 0 || repo.value.State != order.StatusPending || len(locks.released) != 0 {
			t.Fatalf("宽限内订单和金额锁必须保留，stats=%+v state=%v releases=%v", stats, repo.value.State, locks.released)
		}
		if public := checkResult(repo.value, 5, now); public.State != order.StatusPending || public.RemainingSeconds != 0 || public.Message != "订单已到期，等待支付结果确认" {
			t.Fatalf("宽限内应保持确认状态并继续轮询，public=%+v", public)
		}
	})

	t.Run("宽限结束后关闭并释放金额锁", func(t *testing.T) {
		repo := &graceOrderRepository{value: graceTestOrder(now, 7*time.Minute+time.Second)}
		locks := &recordingPriceLocks{}
		service, err := NewLifecycleService(LifecycleServiceDeps{
			Transactions: &passthroughTransactions{}, Orders: repo, PriceLocks: locks,
			Settings: newMapSettings(map[string]string{setting.CloseMinutesKey: "5"}), Clock: fakeClock{now: now},
		})
		if err != nil {
			t.Fatal(err)
		}
		stats, err := service.Maintain(context.Background(), 3*time.Minute, 100)
		if err != nil {
			t.Fatal(err)
		}
		if stats.ClosedOrders != 1 || repo.value.State != order.StatusClosed {
			t.Fatalf("宽限后订单应关闭，stats=%+v state=%v", stats, repo.value.State)
		}
		if len(locks.released) != 1 || locks.released[0] != repo.value.OrderID {
			t.Fatalf("宽限后必须且只能释放当前订单金额锁，releases=%v", locks.released)
		}
	})
}

func TestMonitorPushMatchesPaymentArrivingWithinGrace(t *testing.T) {
	now := time.Date(2026, 12, 20, 12, 0, 0, 0, time.UTC)
	const merchantKey = "grace-test-merchant-key-32-characters"
	repo := &graceOrderRepository{value: graceTestOrder(now, 6*time.Minute)}
	locks := &recordingPriceLocks{}
	outbox := &recordingOutbox{}
	service, err := NewMonitorService(MonitorServiceDeps{
		Transactions: &passthroughTransactions{}, Orders: repo, PriceLocks: locks,
		Settings: newMapSettings(map[string]string{setting.MerchantKey: merchantKey}),
		Events:   newEventsRepository{}, Outbox: outbox, Clock: fakeClock{now: now},
		PublicTokens: &scriptedTokens{}, SignTTL: 5 * time.Minute,
	})
	if err != nil {
		t.Fatal(err)
	}

	input := PaymentPushInput{Timestamp: strconv.FormatInt(now.UnixMilli(), 10), Type: "1", Price: "12.90"}
	input.Sign = payment.PushSignV2(input.Type, input.Price, input.Timestamp, merchantKey)
	result, err := service.Push(context.Background(), input)
	if err != nil {
		t.Fatal(err)
	}
	if !result.Matched || result.Order.State != order.StatusPaid || repo.value.State != order.StatusPaid {
		t.Fatalf("宽限内真实到账必须匹配原订单，result=%+v state=%v", result, repo.value.State)
	}
	if len(locks.released) != 1 || locks.released[0] != repo.value.OrderID {
		t.Fatalf("到账核销后应释放原订单金额锁，releases=%v", locks.released)
	}
}
