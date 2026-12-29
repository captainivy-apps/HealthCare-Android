package api_test

import (
	"bytes"
	"context"
	"crypto/ed25519"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"strings"
	"sync"
	"testing"
	"time"

	"healthcare/server/internal/api"
	"healthcare/server/internal/auth"
	"healthcare/server/internal/config"
	"healthcare/server/internal/metrics"
	"healthcare/server/internal/store"
)

// Integration tests need a reachable MySQL database, e.g.
//
//	TEST_MYSQL_DSN='root@tcp(127.0.0.1:3306)/healthcare_test?parseTime=true&multiStatements=true'
//
// Tests are skipped when the variable is empty.
func newTestServer(t *testing.T) (*httptest.Server, *api.API) {
	t.Helper()
	return newTestServerWith(t, nil)
}

func newTestServerWith(t *testing.T, configure func(*config.Config)) (*httptest.Server, *api.API) {
	t.Helper()
	dsn := os.Getenv("TEST_MYSQL_DSN")
	if dsn == "" {
		t.Skip("TEST_MYSQL_DSN not set; skipping MySQL integration test")
	}
	db, err := store.Open(dsn)
	if err != nil {
		t.Fatalf("open db: %v", err)
	}
	if err := db.Ping(); err != nil {
		t.Fatalf("ping db: %v", err)
	}
	if err := store.Migrate(context.Background(), db); err != nil {
		t.Fatalf("migrate: %v", err)
	}
	for _, table := range []string{"devices", "bind_codes", "bindings", "share_settings", "sync_objects", "sync_changes", "sync_cursors", "request_nonces"} {
		if _, err := db.Exec("DELETE FROM " + table); err != nil {
			t.Fatalf("clean %s: %v", table, err)
		}
	}
	cfg := config.Load()
	cfg.ServerBasePath = "healthcare"
	cfg.PublicBaseURL = ""
	cfg.BindCodeTTL = 10 * time.Minute
	cfg.RateLimitPerMinute = 10000
	cfg.RedeemPerHour = 1000
	if configure != nil {
		configure(&cfg)
	}
	logger := slog.New(slog.NewTextHandler(io.Discard, nil))
	st := store.New(db)
	a := api.New(st, cfg, &metrics.Metrics{}, logger)
	srv := httptest.NewServer(a.Router())
	t.Cleanup(func() {
		srv.Close()
		db.Close()
	})
	return srv, a
}

type device struct {
	ID   string
	Priv ed25519.PrivateKey
	Role string
}

func register(t *testing.T, srv *httptest.Server, role, name string) device {
	t.Helper()
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	return registerWithKey(t, srv, role, name, pub, priv)
}

func registerWithKey(t *testing.T, srv *httptest.Server, role, name string, pub ed25519.PublicKey, priv ed25519.PrivateKey) device {
	t.Helper()
	platform := "android"
	msg := auth.RegistrationCanonical(role, platform, name, pub)
	body, _ := json.Marshal(map[string]string{
		"role": role, "platform": platform, "name": name,
		"public_key": base64.StdEncoding.EncodeToString(pub),
		"signature":  base64.StdEncoding.EncodeToString(ed25519.Sign(priv, msg)),
	})
	resp, err := http.Post(srv.URL+"/healthcare/v1/devices/register", "application/json", bytes.NewReader(body))
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusCreated && resp.StatusCode != http.StatusOK {
		t.Fatalf("register status %d: %s", resp.StatusCode, raw)
	}
	var out struct {
		DeviceID string `json:"device_id"`
	}
	if err := json.Unmarshal(raw, &out); err != nil {
		t.Fatal(err)
	}
	if out.DeviceID == "" {
		t.Fatalf("empty device id: %s", raw)
	}
	return device{ID: out.DeviceID, Priv: priv, Role: role}
}

func randomNonce(t *testing.T) string {
	b := make([]byte, 16)
	if _, err := rand.Read(b); err != nil {
		t.Fatal(err)
	}
	return fmt.Sprintf("%x", b)
}

// call makes a signed API request. path is relative to the server root and
// must include /healthcare.
func call(t *testing.T, srv *httptest.Server, d device, method, path string, body any) (int, []byte) {
	t.Helper()
	var raw []byte
	switch v := body.(type) {
	case nil:
	case []byte:
		raw = v
	case string:
		raw = []byte(v)
	default:
		var err error
		raw, err = json.Marshal(v)
		if err != nil {
			t.Fatal(err)
		}
	}
	return callRaw(srv, d, method, path, raw, time.Now().Unix(), randomNonce(t), true)
}

func callRaw(srv *httptest.Server, d device, method, path string, raw []byte, ts int64, nonce string, sign bool) (int, []byte) {
	var rdr io.Reader
	if raw != nil {
		rdr = bytes.NewReader(raw)
	}
	req, _ := http.NewRequest(method, srv.URL+path, rdr)
	req.Header.Set("Content-Type", "application/json")
	tsStr := fmt.Sprintf("%d", ts)
	req.Header.Set(auth.HeaderDeviceID, d.ID)
	req.Header.Set(auth.HeaderTimestamp, tsStr)
	req.Header.Set(auth.HeaderNonce, nonce)
	if sign {
		signedPath := path
		if i := strings.IndexByte(signedPath, '?'); i >= 0 {
			signedPath = signedPath[:i]
		}
		msg := auth.RequestCanonical(method, signedPath, raw, tsStr, nonce)
		req.Header.Set(auth.HeaderSignature, base64.StdEncoding.EncodeToString(ed25519.Sign(d.Priv, msg)))
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		panic(err)
	}
	defer resp.Body.Close()
	out, _ := io.ReadAll(resp.Body)
	return resp.StatusCode, out
}

func mustStatus(t *testing.T, got int, body []byte, want int) {
	t.Helper()
	if got != want {
		t.Fatalf("status %d want %d, body: %s", got, want, body)
	}
}

func decode[T any](t *testing.T, body []byte) T {
	t.Helper()
	var v T
	if err := json.Unmarshal(body, &v); err != nil {
		t.Fatalf("decode %s: %v", body, err)
	}
	return v
}

func createCode(t *testing.T, srv *httptest.Server, elder device) string {
	t.Helper()
	code, body := call(t, srv, elder, "POST", "/healthcare/v1/bind-codes", nil)
	mustStatus(t, code, body, http.StatusCreated)
	return decode[struct {
		Code    string `json:"code"`
		QR      string `json:"qr_payload"`
		BaseURL string `json:"base_url"`
		TTL     int    `json:"ttl_seconds"`
	}](t, body).Code
}

func TestRegisterAndAuth(t *testing.T) {
	srv, _ := newTestServer(t)
	elder := register(t, srv, "elder", "长辈手机")
	// Re-registering the same key is idempotent.
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	first := registerWithKey(t, srv, "elder", "重复设备", pub, priv)
	second := registerWithKey(t, srv, "elder", "重复设备", pub, priv)
	if first.ID != second.ID {
		t.Fatalf("idempotent register returned %q want %q", second.ID, first.ID)
	}

	code, body := call(t, srv, elder, "GET", "/healthcare/v1/bindings", nil)
	mustStatus(t, code, body, 200)

	// Replaying the exact same nonce must be rejected.
	path := "/healthcare/v1/bindings"
	ts := time.Now().Unix()
	nonce := randomNonce(t)
	c1, b1 := callRaw(srv, elder, "GET", path, nil, ts, nonce, true)
	mustStatus(t, c1, b1, 200)
	c2, b2 := callRaw(srv, elder, "GET", path, nil, ts, nonce, true)
	mustStatus(t, c2, b2, http.StatusUnauthorized)

	// Stale timestamp.
	c3, b3 := callRaw(srv, elder, "GET", path, nil, time.Now().Add(-time.Hour).Unix(), randomNonce(t), true)
	mustStatus(t, c3, b3, http.StatusUnauthorized)

	// Missing signature.
	c4, b4 := callRaw(srv, elder, "GET", path, nil, time.Now().Unix(), randomNonce(t), false)
	mustStatus(t, c4, b4, http.StatusUnauthorized)

	// Tampered body invalidates signature.
	raw := []byte(`{"code":"AAAA"}`)
	msg := auth.RequestCanonical("POST", "/healthcare/v1/bindings/redeem", raw, fmt.Sprintf("%d", ts), nonce+"x")
	req, _ := http.NewRequest("POST", srv.URL+"/healthcare/v1/bindings/redeem", bytes.NewReader([]byte(`{"code":"BBBB"}`)))
	req.Header.Set(auth.HeaderDeviceID, elder.ID)
	req.Header.Set(auth.HeaderTimestamp, fmt.Sprintf("%d", ts))
	req.Header.Set(auth.HeaderNonce, nonce+"x")
	req.Header.Set(auth.HeaderSignature, base64.StdEncoding.EncodeToString(ed25519.Sign(elder.Priv, msg)))
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("tampered body status %d", resp.StatusCode)
	}
}

func TestBasePath(t *testing.T) {
	srv, _ := newTestServer(t)
	resp, err := http.Get(srv.URL + "/healthcare/healthz")
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != 200 {
		t.Fatalf("healthz under base path: %d", resp.StatusCode)
	}
	resp, err = http.Get(srv.URL + "/healthz")
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != 404 {
		t.Fatalf("healthz without base path should be 404, got %d", resp.StatusCode)
	}
}

func TestBindFlowAndRevoke(t *testing.T) {
	srv, _ := newTestServer(t)
	elder := register(t, srv, "elder", "长辈手机")
	family := register(t, srv, "family", "女儿的小米")
	family2 := register(t, srv, "family", "儿子的华为")

	code := createCode(t, srv, elder)
	// Wrong role cannot redeem.
	c, b := call(t, srv, elder, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code})
	mustStatus(t, c, b, http.StatusForbidden)
	// Family registers: list has no binding yet.
	_, b = call(t, srv, family, "GET", "/healthcare/v1/bindings", nil)
	var empty struct {
		Bindings []store.BindingView `json:"bindings"`
	}
	_ = json.Unmarshal(b, &empty)
	if len(empty.Bindings) != 0 {
		t.Fatalf("expected no bindings, got %d", len(empty.Bindings))
	}

	// Redeem.
	c, b = call(t, srv, family, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code})
	mustStatus(t, c, b, http.StatusCreated)
	redeem := decode[store.RedeemResult](t, b)
	if redeem.Status != "active" || redeem.ElderID != elder.ID || redeem.FamilyID != family.ID {
		t.Fatalf("unexpected redeem result: %+v", redeem)
	}
	// Same code second time -> used.
	c, b = call(t, srv, family2, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code})
	mustStatus(t, c, b, http.StatusGone)
	// Duplicate binding with a fresh code -> 409.
	code2 := createCode(t, srv, elder)
	c, b = call(t, srv, family, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code2})
	mustStatus(t, c, b, http.StatusConflict)
	// Invalid code -> 404.
	code3 := createCode(t, srv, elder)
	c, b = call(t, srv, family2, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": strings.Repeat("A", 32)})
	mustStatus(t, c, b, http.StatusNotFound)
	_ = code3

	// Family can pull snapshot.
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	mustStatus(t, c, b, 200)
	// Unbound family2 is forbidden.
	c, b = call(t, srv, family2, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	mustStatus(t, c, b, http.StatusForbidden)

	// Lists show counterpart names.
	c, b = call(t, srv, elder, "GET", "/healthcare/v1/bindings", nil)
	mustStatus(t, c, b, 200)
	list := decode[struct {
		Bindings []store.BindingView `json:"bindings"`
	}](t, b)
	if len(list.Bindings) != 1 || list.Bindings[0].Counterpart != "女儿的小米" {
		t.Fatalf("unexpected elder bindings: %+v", list.Bindings)
	}
	bindingID := list.Bindings[0].ID

	// Revoke by elder -> family forbidden.
	c, b = call(t, srv, elder, "DELETE", "/healthcare/v1/bindings/"+bindingID, nil)
	mustStatus(t, c, b, 200)
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	mustStatus(t, c, b, http.StatusForbidden)

	// Rebind with a new code works after revoke.
	code4 := createCode(t, srv, elder)
	c, b = call(t, srv, family2, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code4})
	mustStatus(t, c, b, http.StatusCreated)
	c, b = call(t, srv, family2, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	mustStatus(t, c, b, 200)
}

func TestRequireConfirmation(t *testing.T) {
	srv, _ := newTestServer(t)
	elder := register(t, srv, "elder", "长辈")
	family := register(t, srv, "family", "家属")

	c, b := call(t, srv, elder, "PUT", "/healthcare/v1/share-settings", map[string]bool{
		"share_meds": true, "share_followups": true, "share_stock": true,
		"share_profile": false, "share_diet": false, "require_confirm": true,
	})
	mustStatus(t, c, b, 200)
	code := createCode(t, srv, elder)
	c, b = call(t, srv, family, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code})
	mustStatus(t, c, b, http.StatusCreated)
	res := decode[store.RedeemResult](t, b)
	if res.Status != "pending" {
		t.Fatalf("want pending, got %s", res.Status)
	}
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	mustStatus(t, c, b, http.StatusForbidden)

	// Family cannot confirm.
	c, b = call(t, srv, family, "POST", "/healthcare/v1/bindings/"+res.BindingID+"/confirm", map[string]bool{"approve": true})
	mustStatus(t, c, b, http.StatusForbidden)
	// Elder confirms.
	c, b = call(t, srv, elder, "POST", "/healthcare/v1/bindings/"+res.BindingID+"/confirm", map[string]bool{"approve": true})
	mustStatus(t, c, b, 200)
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	mustStatus(t, c, b, 200)
	// Second confirm -> conflict.
	c, b = call(t, srv, elder, "POST", "/healthcare/v1/bindings/"+res.BindingID+"/confirm", map[string]bool{"approve": true})
	mustStatus(t, c, b, http.StatusConflict)
}

func TestSyncSharingAndIdempotency(t *testing.T) {
	srv, _ := newTestServer(t)
	elder := register(t, srv, "elder", "长辈")
	family := register(t, srv, "family", "家属")
	code := createCode(t, srv, elder)
	c, b := call(t, srv, family, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code})
	mustStatus(t, c, b, http.StatusCreated)

	push := func(changes []map[string]any) (int, []byte) {
		return call(t, srv, elder, "POST", "/healthcare/v1/sync/push", map[string]any{"changes": changes})
	}
	med := map[string]any{
		"entity": "medication", "entity_id": "med-1", "version": 1, "deleted": false,
		"payload": map[string]any{"name": "氨氯地平", "stock_qty": 5, "refill_threshold": 7},
	}
	profile := map[string]any{
		"entity": "profile", "entity_id": "me", "version": 1, "deleted": false,
		"payload": map[string]any{"nickname": "张阿姨"},
	}
	followup := map[string]any{
		"entity": "followup", "entity_id": "fu-1", "version": 1, "deleted": false,
		"payload": map[string]any{"title": "糖化血红蛋白"},
	}
	sched := map[string]any{
		"entity": "medication_schedule", "entity_id": "sch-1", "version": 1, "deleted": false,
		"payload": map[string]any{"time": "07:30"},
	}
	log := map[string]any{
		"entity": "medication_log", "entity_id": "log-1", "version": 1, "deleted": false,
		"payload": map[string]any{"status": "TAKEN"},
	}

	// Validation errors.
	c, b = push([]map[string]any{{"entity": "diet", "entity_id": "x", "version": 1, "deleted": false, "payload": map[string]any{}}})
	mustStatus(t, c, b, http.StatusBadRequest)
	c, b = push([]map[string]any{{"entity": "medication", "entity_id": "x", "version": 0, "deleted": false, "payload": map[string]any{}}})
	mustStatus(t, c, b, http.StatusBadRequest)
	c, b = push([]map[string]any{{"entity": "medication", "entity_id": "x", "version": 1, "deleted": false, "payload": "str"}})
	mustStatus(t, c, b, http.StatusBadRequest)
	c, b = push([]map[string]any{})
	mustStatus(t, c, b, http.StatusBadRequest)

	// Family role cannot push.
	c, b = call(t, srv, family, "POST", "/healthcare/v1/sync/push", map[string]any{"changes": []any{med}})
	mustStatus(t, c, b, http.StatusForbidden)

	c, b = push([]map[string]any{med, profile, followup, sched, log})
	mustStatus(t, c, b, 200)
	pr := decode[store.PushResult](t, b)
	if pr.Accepted != 5 || pr.Skipped != 0 || pr.LatestSeq == 0 {
		t.Fatalf("unexpected push result: %+v", pr)
	}
	// Replaying the exact same versions is idempotent.
	c, b = push([]map[string]any{med, profile, followup})
	mustStatus(t, c, b, 200)
	pr = decode[store.PushResult](t, b)
	if pr.Accepted != 0 || pr.Skipped != 3 {
		t.Fatalf("replay should skip: %+v", pr)
	}

	// Snapshot: profile hidden by default, others visible; stock present.
	_, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	snap := decode[struct {
		LatestSeq uint64                 `json:"latest_seq"`
		Shared    store.ShareSettings    `json:"shared"`
		Objects   []store.SnapshotObject `json:"objects"`
	}](t, b)
	entities := map[string]json.RawMessage{}
	for _, o := range snap.Objects {
		entities[o.Entity] = o.Payload
	}
	if _, ok := entities["profile"]; !ok {
		t.Fatal("minimal profile (name/avatar) must be visible for member grouping")
	}
	if strings.Contains(string(entities["profile"]), "张阿姨") || strings.Contains(string(entities["profile"]), "birth_year") {
		t.Fatalf("sensitive profile fields must be hidden by default: %s", entities["profile"])
	}
	if _, ok := entities["medication"]; !ok {
		t.Fatal("medication missing")
	}
	if !strings.Contains(string(entities["medication"]), "stock_qty") {
		t.Fatalf("stock expected: %s", entities["medication"])
	}

	// Changes since 0 returns all, seq increasing.
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/changes?since_seq=0", nil)
	mustStatus(t, c, b, 200)
	ch := decode[struct {
		Items   []map[string]any    `json:"items"`
		NextSeq uint64              `json:"next_seq"`
		HasMore bool                `json:"has_more"`
		Shared  store.ShareSettings `json:"shared"`
	}](t, b)
	if len(ch.Items) != 5 || ch.NextSeq == 0 || ch.HasMore {
		t.Fatalf("unexpected changes: %+v", ch)
	}

	// Update version 2 + a tombstone; old version ignored.
	med2 := map[string]any{
		"entity": "medication", "entity_id": "med-1", "version": 2, "deleted": false,
		"payload": map[string]any{"name": "氨氯地平", "stock_qty": 3},
	}
	old := map[string]any{
		"entity": "medication", "entity_id": "med-1", "version": 1, "deleted": true, "payload": map[string]any{},
	}
	del := map[string]any{
		"entity": "followup", "entity_id": "fu-1", "version": 2, "deleted": true, "payload": map[string]any{},
	}
	c, b = push([]map[string]any{med2, old, del})
	mustStatus(t, c, b, 200)
	pr = decode[store.PushResult](t, b)
	if pr.Accepted != 2 || pr.Skipped != 1 {
		t.Fatalf("unexpected version handling: %+v", pr)
	}

	c, b = call(t, srv, family, "GET", fmt.Sprintf("/healthcare/v1/elders/%s/changes?since_seq=%d", elder.ID, snap.LatestSeq), nil)
	mustStatus(t, c, b, 200)
	ch = decode[struct {
		Items   []map[string]any    `json:"items"`
		NextSeq uint64              `json:"next_seq"`
		HasMore bool                `json:"has_more"`
		Shared  store.ShareSettings `json:"shared"`
	}](t, b)
	if len(ch.Items) != 2 {
		t.Fatalf("expected 2 changes after cursor, got %d: %+v", len(ch.Items), ch.Items)
	}
	// Both the updated medication and the deleted followup tombstone arrive.
	seenUpdate, seenTombstone := false, false
	for _, it := range ch.Items {
		if it["entity"] == "medication" && it["deleted"] == false {
			seenUpdate = true
		}
		if it["entity"] == "followup" && it["deleted"] == true {
			seenTombstone = true
		}
	}
	if !seenUpdate || !seenTombstone {
		t.Fatalf("unexpected changes: %+v", ch.Items)
	}

	// Enable profile, disable meds, disable stock sharing semantics.
	c, b = call(t, srv, elder, "PUT", "/healthcare/v1/share-settings", map[string]bool{
		"share_meds": false, "share_followups": true, "share_stock": true,
		"share_profile": true, "share_diet": false, "require_confirm": false,
	})
	mustStatus(t, c, b, 200)
	_, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	snap = decode[struct {
		LatestSeq uint64                 `json:"latest_seq"`
		Shared    store.ShareSettings    `json:"shared"`
		Objects   []store.SnapshotObject `json:"objects"`
	}](t, b)
	found := map[string]bool{}
	for _, o := range snap.Objects {
		found[o.Entity] = true
	}
	if !found["profile"] || found["medication"] || found["medication_log"] {
		t.Fatalf("share filtering wrong: %v", found)
	}
	if !strings.Contains(string(b), "张阿姨") {
		t.Fatalf("profile fields should be visible when share_profile=true: %s", b)
	}
	if snap.Shared.ShareProfile != true || snap.Shared.ShareMeds != false {
		t.Fatalf("settings not reflected: %+v", snap.Shared)
	}

	// Re-enable meds but disable stock -> stripped.
	c, b = call(t, srv, elder, "PUT", "/healthcare/v1/share-settings", map[string]bool{
		"share_meds": true, "share_followups": true, "share_stock": false,
		"share_profile": true, "share_diet": false, "require_confirm": false,
	})
	mustStatus(t, c, b, 200)
	_, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	if strings.Contains(string(b), "stock_qty") {
		t.Fatalf("stock_qty leaked when share_stock=false: %s", b)
	}
	// Changes hide profile when disabled.
	c, b = call(t, srv, elder, "PUT", "/healthcare/v1/share-settings", map[string]bool{
		"share_meds": true, "share_followups": true, "share_stock": true,
		"share_profile": false, "share_diet": false, "require_confirm": false,
	})
	mustStatus(t, c, b, 200)
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/changes?since_seq=0", nil)
	mustStatus(t, c, b, 200)
	var raw struct {
		Items []struct {
			Entity string `json:"entity"`
		} `json:"items"`
	}
	_ = json.Unmarshal(b, &raw)
	if strings.Contains(string(b), "张阿姨") {
		t.Fatalf("sensitive profile fields leaked through changes when share_profile=false: %s", b)
	}
	_ = sched
	_ = log
}

func TestCursorCompactionAndDelete(t *testing.T) {
	srv, a := newTestServer(t)
	elder := register(t, srv, "elder", "长辈")
	family := register(t, srv, "family", "家属")
	code := createCode(t, srv, elder)
	c, b := call(t, srv, family, "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code})
	mustStatus(t, c, b, http.StatusCreated)

	c, b = call(t, srv, elder, "POST", "/healthcare/v1/sync/push", map[string]any{"changes": []any{map[string]any{
		"entity": "followup", "entity_id": "f1", "version": 1, "deleted": false, "payload": map[string]any{"title": "复查"},
	}}})
	mustStatus(t, c, b, 200)
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/changes?since_seq=0", nil)
	mustStatus(t, c, b, 200)
	first := decode[struct {
		NextSeq uint64 `json:"next_seq"`
	}](t, b)
	if first.NextSeq == 0 {
		t.Fatal("expected seq")
	}

	// Age the change rows then compact.
	if _, err := a.Store.DB.Exec("UPDATE sync_changes SET created_at = ?", time.Now().UTC().Add(-48*time.Hour)); err != nil {
		t.Fatal(err)
	}
	if _, err := a.Store.PurgeOldChanges(context.Background(), time.Now().UTC().Add(-24*time.Hour)); err != nil {
		t.Fatal(err)
	}
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/changes?since_seq=0", nil)
	mustStatus(t, c, b, http.StatusGone)
	// Current cursor still works.
	c, b = call(t, srv, family, "GET", fmt.Sprintf("/healthcare/v1/elders/%s/changes?since_seq=%d", elder.ID, first.NextSeq), nil)
	mustStatus(t, c, b, 200)
	// Snapshot still works.
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	mustStatus(t, c, b, 200)

	// Family cannot delete elder's cloud data.
	c, b = call(t, srv, family, "DELETE", "/healthcare/v1/elders/me/data", nil)
	mustStatus(t, c, b, http.StatusForbidden)

	// Elder deletes cloud data -> bindings revoked, rows removed.
	c, b = call(t, srv, elder, "DELETE", "/healthcare/v1/elders/me/data", nil)
	mustStatus(t, c, b, 200)
	c, b = call(t, srv, family, "GET", "/healthcare/v1/elders/"+elder.ID+"/snapshot", nil)
	mustStatus(t, c, b, http.StatusForbidden)
	var n int
	if err := a.Store.DB.QueryRow("SELECT COUNT(*) FROM sync_objects WHERE elder_id=?", elder.ID).Scan(&n); err != nil {
		t.Fatal(err)
	}
	if n != 0 {
		t.Fatalf("expected no objects after delete, got %d", n)
	}
}

func TestConcurrentRedeemSingleUse(t *testing.T) {
	srv, _ := newTestServer(t)
	elder := register(t, srv, "elder", "长辈")
	code := createCode(t, srv, elder)
	const n = 6
	families := make([]device, n)
	for i := range families {
		families[i] = register(t, srv, "family", fmt.Sprintf("家属%d", i))
	}
	var wg sync.WaitGroup
	results := make([]int, n)
	for i := 0; i < n; i++ {
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			results[i], _ = call(t, srv, families[i], "POST", "/healthcare/v1/bindings/redeem", map[string]string{"code": code})
		}(i)
	}
	wg.Wait()
	ok, gone := 0, 0
	for _, r := range results {
		switch r {
		case http.StatusCreated:
			ok++
		case http.StatusGone:
			gone++
		}
	}
	if ok != 1 || gone != n-1 {
		t.Fatalf("single-use violated: results=%v", results)
	}
}

func TestQRPayloadAndSettingsDefaults(t *testing.T) {
	srv, _ := newTestServer(t)
	elder := register(t, srv, "elder", "长辈")
	c, b := call(t, srv, elder, "POST", "/healthcare/v1/bind-codes", nil)
	mustStatus(t, c, b, http.StatusCreated)
	out := decode[struct {
		Code    string `json:"code"`
		QR      string `json:"qr_payload"`
		BaseURL string `json:"base_url"`
		TTL     int    `json:"ttl_seconds"`
	}](t, b)
	if out.TTL != 600 || !strings.HasPrefix(out.BaseURL, "http://") || !strings.HasSuffix(out.BaseURL, "/healthcare") {
		t.Fatalf("unexpected code response: %+v", out)
	}
	u, err := url.Parse(out.QR)
	if err != nil || u.Scheme != "healthcare" || u.Host != "bind" {
		t.Fatalf("unexpected qr: %s", out.QR)
	}
	q := u.Query()
	if q.Get("c") != out.Code || q.Get("s") != out.BaseURL || q.Get("v") != "1" {
		t.Fatalf("qr query mismatch: %s", out.QR)
	}
	c, b = call(t, srv, elder, "GET", "/healthcare/v1/share-settings", nil)
	mustStatus(t, c, b, 200)
	s := decode[store.ShareSettings](t, b)
	if !s.ShareMeds || !s.ShareFollowups || !s.ShareStock || s.ShareProfile || s.RequireConfirm {
		t.Fatalf("unexpected default settings: %+v", s)
	}
	// PUT missing fields rejected.
	c, b = call(t, srv, elder, "PUT", "/healthcare/v1/share-settings", map[string]bool{"share_meds": true})
	mustStatus(t, c, b, http.StatusBadRequest)
}

// callSignedFor sends the request to requestPath while signing the canonical
// string for signPath, simulating a reverse proxy that strips the base path.
func callSignedFor(t *testing.T, srv *httptest.Server, d device, method, requestPath, signPath string, body any) (int, []byte) {
	t.Helper()
	var raw []byte
	if body != nil {
		var err error
		raw, err = json.Marshal(body)
		if err != nil {
			t.Fatal(err)
		}
	}
	req, _ := http.NewRequest(method, srv.URL+requestPath, bytes.NewReader(raw))
	req.Header.Set("Content-Type", "application/json")
	ts := fmt.Sprintf("%d", time.Now().Unix())
	nonce := randomNonce(t)
	req.Header.Set(auth.HeaderDeviceID, d.ID)
	req.Header.Set(auth.HeaderTimestamp, ts)
	req.Header.Set(auth.HeaderNonce, nonce)
	msg := auth.RequestCanonical(method, signPath, raw, ts, nonce)
	req.Header.Set(auth.HeaderSignature, base64.StdEncoding.EncodeToString(ed25519.Sign(d.Priv, msg)))
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	out, _ := io.ReadAll(resp.Body)
	return resp.StatusCode, out
}

func TestProxyStrippedPrefix(t *testing.T) {
	srv, _ := newTestServerWith(t, func(c *config.Config) {
		c.AllowProxyStrippedPrefix = true
		c.PublicBaseURL = "https://s.galaxyrover.com"
	})
	elder := register(t, srv, "elder", "长辈手机")
	family := register(t, srv, "family", "家属手机")

	// Health endpoints work both with and without the prefix.
	for _, p := range []string{"/healthcare/healthz", "/healthz", "/healthcare/readyz", "/readyz"} {
		resp, err := http.Get(srv.URL + p)
		if err != nil {
			t.Fatal(err)
		}
		resp.Body.Close()
		if resp.StatusCode != 200 {
			t.Fatalf("%s status %d", p, resp.StatusCode)
		}
	}

	// Unsigned registration through the stripped path works.
	pub, priv, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	msg := auth.RegistrationCanonical("family", "android", "另一台家属手机", pub)
	raw, _ := json.Marshal(map[string]string{
		"role": "family", "platform": "android", "name": "另一台家属手机",
		"public_key": base64.StdEncoding.EncodeToString(pub),
		"signature":  base64.StdEncoding.EncodeToString(ed25519.Sign(priv, msg)),
	})
	resp, err := http.Post(srv.URL+"/v1/devices/register", "application/json", bytes.NewReader(raw))
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusCreated {
		t.Fatalf("stripped register status %d", resp.StatusCode)
	}

	// Signed request: URL is stripped, signature covers the public prefixed path.
	c, b := callSignedFor(t, srv, elder, "POST", "/v1/bind-codes", "/healthcare/v1/bind-codes", nil)
	mustStatus(t, c, b, http.StatusCreated)
	codeResp := decode[struct {
		Code    string `json:"code"`
		BaseURL string `json:"base_url"`
		QR      string `json:"qr_payload"`
	}](t, b)
	if codeResp.BaseURL != "https://s.galaxyrover.com/healthcare" {
		t.Fatalf("unexpected base_url %q", codeResp.BaseURL)
	}
	if !strings.Contains(codeResp.QR, "s=https%3A%2F%2Fs.galaxyrover.com%2Fhealthcare") {
		t.Fatalf("unexpected qr payload %q", codeResp.QR)
	}

	c, b = callSignedFor(t, srv, family, "POST", "/v1/bindings/redeem", "/healthcare/v1/bindings/redeem", map[string]string{"code": codeResp.Code})
	mustStatus(t, c, b, http.StatusCreated)
	redeem := decode[store.RedeemResult](t, b)

	// Snapshot through stripped path with signature on prefixed path.
	c, b = callSignedFor(t, srv, family, "GET", "/v1/elders/"+redeem.ElderID+"/snapshot", "/healthcare/v1/elders/"+redeem.ElderID+"/snapshot", nil)
	mustStatus(t, c, b, 200)

	// A signature made over the stripped path must NOT verify (prevents ambiguity).
	c, b = callSignedFor(t, srv, elder, "GET", "/v1/bindings", "/v1/bindings", nil)
	mustStatus(t, c, b, http.StatusUnauthorized)
}

func TestStrippedPrefixDisabledByDefault(t *testing.T) {
	srv, _ := newTestServer(t)
	resp, err := http.Get(srv.URL + "/healthz")
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != 404 {
		t.Fatalf("without flag /healthz should be 404, got %d", resp.StatusCode)
	}
}
