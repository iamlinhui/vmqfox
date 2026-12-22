package php

import (
	"encoding/json"
	"testing"
)

func TestEnvelopeOmitsNilData(t *testing.T) {
	encoded, err := json.Marshal(NewEnvelope(200, "心跳更新成功", nil))
	if err != nil {
		t.Fatal(err)
	}
	const expected = `{"code":200,"msg":"心跳更新成功"}`
	if string(encoded) != expected {
		t.Fatalf("空 data 不应出现在响应中，got=%s want=%s", encoded, expected)
	}
}

func TestEnvelopeKeepsPresentData(t *testing.T) {
	encoded, err := json.Marshal(NewEnvelope(200, "成功", map[string]any{"value": 1}))
	if err != nil {
		t.Fatal(err)
	}
	const expected = `{"code":200,"msg":"成功","data":{"value":1}}`
	if string(encoded) != expected {
		t.Fatalf("非空 data 必须保留，got=%s want=%s", encoded, expected)
	}
}
