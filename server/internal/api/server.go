// Package api contains HTTP handlers and middleware for the Healthcare cloud.
package api

import (
	"context"
	"crypto/ed25519"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"

	"healthcare/server/internal/auth"
	"healthcare/server/internal/config"
	"healthcare/server/internal/metrics"
	"healthcare/server/internal/store"
)

type API struct {
	Store   *store.Store
	Cfg     config.Config
	Metrics *metrics.Metrics
	Logger  *slog.Logger

	limiter       *fixedWindowLimiter
	redeemLimiter *fixedWindowLimiter

	now func() time.Time
}

func New(st *store.Store, cfg config.Config, m *metrics.Metrics, logger *slog.Logger) *API {
	if logger == nil {
		logger = slog.Default()
	}
	return &API{
		Store:         st,
		Cfg:           cfg,
		Metrics:       m,
		Logger:        logger,
		limiter:       newFixedWindowLimiter(time.Minute, cfg.RateLimitPerMinute),
		redeemLimiter: newFixedWindowLimiter(time.Hour, cfg.RedeemPerHour),
		now:           func() time.Time { return time.Now().UTC() },
	}
}

// Router builds the full handler tree. The API is mounted under
// "/<SERVER_BASE_PATH>" (default "/healthcare"); when the base path is "/" the
// routes live at the site root.
func (a *API) Router() http.Handler {
	root := chi.NewRouter()
	root.Use(a.requestID, a.recoverer, a.logRequests)

	buildSub := func() http.Handler {
		sub := chi.NewRouter()
		sub.Get("/healthz", a.handleHealthz)
		sub.Get("/readyz", a.handleReadyz)
		sub.Get("/metrics", a.Metrics.Handler().ServeHTTP)
		sub.Post("/v1/devices/register", a.handleRegister)

		sub.Group(func(r chi.Router) {
			r.Use(a.authenticate)
			r.Post("/v1/bind-codes", a.handleCreateBindCode)
			r.Post("/v1/bindings/redeem", a.handleRedeem)
			r.Get("/v1/bindings", a.handleListBindings)
			r.Post("/v1/bindings/{id}/confirm", a.handleConfirmBinding)
			r.Delete("/v1/bindings/{id}", a.handleRevokeBinding)
			r.Get("/v1/share-settings", a.handleGetShareSettings)
			r.Put("/v1/share-settings", a.handlePutShareSettings)
			r.Delete("/v1/elders/me/data", a.handleDeleteElderData)
			r.Post("/v1/sync/push", a.handlePush)
			r.Get("/v1/elders/{id}/snapshot", a.handleSnapshot)
			r.Get("/v1/elders/{id}/changes", a.handleChanges)
		})
		return sub
	}

	if a.Cfg.ServerBasePath == "" {
		root.Mount("/", buildSub())
	} else {
		root.Mount("/"+a.Cfg.ServerBasePath, buildSub())
		if a.Cfg.AllowProxyStrippedPrefix {
			// Reverse proxy (tfproxy etc.) strips the Entry prefix before forwarding.
			root.Mount("/", buildSub())
		}
	}
	return root
}

// ---------- context helpers ----------

type ctxKey int

const (
	ctxDevice ctxKey = iota
	ctxBody
	ctxRequestID
)

func deviceFrom(ctx context.Context) *store.Device {
	d, _ := ctx.Value(ctxDevice).(*store.Device)
	return d
}

func requestIDFrom(ctx context.Context) string {
	s, _ := ctx.Value(ctxRequestID).(string)
	return s
}

// ---------- middleware ----------

func (a *API) requestID(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		id := uuid.NewString()
		w.Header().Set("X-Request-Id", id)
		next.ServeHTTP(w, r.WithContext(context.WithValue(r.Context(), ctxRequestID, id)))
	})
}

type statusWriter struct {
	http.ResponseWriter
	status int
}

func (s *statusWriter) WriteHeader(code int) {
	s.status = code
	s.ResponseWriter.WriteHeader(code)
}

func (a *API) logRequests(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		start := time.Now()
		sw := &statusWriter{ResponseWriter: w, status: 200}
		a.Metrics.Requests.Add(1)
		next.ServeHTTP(sw, r)
		// Never log bodies or query strings: they may contain health data.
		a.Logger.Info("http_request",
			"request_id", requestIDFrom(r.Context()),
			"method", r.Method,
			"path", r.URL.Path,
			"status", sw.status,
			"duration_ms", time.Since(start).Milliseconds(),
		)
	})
}

func (a *API) recoverer(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		defer func() {
			if rec := recover(); rec != nil {
				a.Logger.Error("panic", "request_id", requestIDFrom(r.Context()), "panic", rec)
				writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
			}
		}()
		next.ServeHTTP(w, r)
	})
}

// authenticate verifies the device signature on every protected request.
func (a *API) authenticate(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		fail := func(code, msg string) {
			a.Metrics.AuthFailures.Add(1)
			writeError(w, r, http.StatusUnauthorized, code, msg)
		}
		deviceID := strings.TrimSpace(r.Header.Get(auth.HeaderDeviceID))
		tsRaw := strings.TrimSpace(r.Header.Get(auth.HeaderTimestamp))
		nonce := strings.TrimSpace(r.Header.Get(auth.HeaderNonce))
		sig := strings.TrimSpace(r.Header.Get(auth.HeaderSignature))
		if deviceID == "" || tsRaw == "" || nonce == "" || sig == "" {
			fail("UNAUTHORIZED", "缺少设备认证信息")
			return
		}
		if !auth.ValidateNonce(nonce) {
			fail("UNAUTHORIZED", "设备认证信息无效")
			return
		}
		dev, err := a.Store.DeviceByID(r.Context(), deviceID)
		if err != nil || dev.RevokedAt.Valid {
			fail("UNAUTHORIZED", "设备未注册")
			return
		}
		now := a.now()
		ts, err := auth.ParseTimestamp(tsRaw)
		if err != nil || !auth.WithinSkew(ts, now, a.Cfg.SignMaxSkew) {
			fail("TIMESTAMP_INVALID", "请求时间无效，请校准设备时间")
			return
		}
		body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, a.Cfg.MaxBodyBytes))
		if err != nil {
			writeError(w, r, http.StatusRequestEntityTooLarge, "BODY_TOO_LARGE", "请求内容过大")
			return
		}
		_ = r.Body.Close()
		r.Body = io.NopCloser(strings.NewReader(string(body)))

		msg := auth.RequestCanonical(r.Method, a.signingPath(r.URL.Path), body, tsRaw, nonce)
		if err := auth.Verify(ed25519.PublicKey(dev.Pubkey), msg, sig); err != nil {
			fail("BAD_SIGNATURE", "设备签名校验失败")
			return
		}
		if a.limiter != nil && !a.limiter.Allow(dev.ID) {
			a.Metrics.RateLimited.Add(1)
			writeError(w, r, http.StatusTooManyRequests, "RATE_LIMITED", "请求过于频繁，请稍后再试")
			return
		}
		fresh, err := a.Store.InsertNonce(r.Context(), dev.ID, []byte(nonce), now.Add(a.Cfg.NonceTTL))
		if err != nil {
			writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
			return
		}
		if !fresh {
			fail("REPLAY", "重复的请求，请重试")
			return
		}
		_ = a.Store.TouchDevice(r.Context(), dev.ID, now)
		ctx := context.WithValue(r.Context(), ctxDevice, dev)
		next.ServeHTTP(w, r.WithContext(ctx))
	})
}

// ---------- responses ----------

type errorBody struct {
	Code      string `json:"code"`
	Message   string `json:"message"`
	RequestID string `json:"request_id"`
}

func writeError(w http.ResponseWriter, r *http.Request, status int, code, msg string) {
	writeJSON(w, status, errorBody{Code: code, Message: msg, RequestID: requestIDFrom(r.Context())})
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	if v != nil {
		_ = json.NewEncoder(w).Encode(v)
	}
}

func decodeJSON(w http.ResponseWriter, r *http.Request, dst any) bool {
	dec := json.NewDecoder(r.Body)
	dec.DisallowUnknownFields()
	if err := dec.Decode(dst); err != nil {
		writeError(w, r, http.StatusBadRequest, "BAD_REQUEST", "请求格式错误")
		return false
	}
	return true
}

func (a *API) requireRole(w http.ResponseWriter, r *http.Request, role string) (*store.Device, bool) {
	dev := deviceFrom(r.Context())
	if dev == nil {
		writeError(w, r, http.StatusUnauthorized, "UNAUTHORIZED", "设备未认证")
		return nil, false
	}
	if dev.Role != role {
		code := "ELDER_ONLY"
		if role == "family" {
			code = "FAMILY_ONLY"
		}
		writeError(w, r, http.StatusForbidden, code, "当前设备无权执行此操作")
		return nil, false
	}
	return dev, true
}

func clientIP(r *http.Request) string {
	if xff := r.Header.Get("X-Forwarded-For"); xff != "" {
		if i := strings.IndexByte(xff, ','); i > 0 {
			return strings.TrimSpace(xff[:i])
		}
		return strings.TrimSpace(xff)
	}
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		return r.RemoteAddr
	}
	return host
}

// ---------- tiny in-memory rate limiter ----------

type windowEntry struct {
	start time.Time
	count int
}

type fixedWindowLimiter struct {
	mu      sync.Mutex
	window  time.Duration
	limit   int
	entries map[string]*windowEntry
}

func newFixedWindowLimiter(window time.Duration, limit int) *fixedWindowLimiter {
	return &fixedWindowLimiter{window: window, limit: limit, entries: map[string]*windowEntry{}}
}

func (l *fixedWindowLimiter) Allow(key string) bool {
	if l == nil || l.limit <= 0 {
		return true
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	now := time.Now()
	e, ok := l.entries[key]
	if !ok || now.Sub(e.start) >= l.window {
		if len(l.entries) > 10000 { // crude bound against unbounded growth
			l.entries = map[string]*windowEntry{}
		}
		l.entries[key] = &windowEntry{start: now, count: 1}
		return true
	}
	if e.count >= l.limit {
		return false
	}
	e.count++
	return true
}

// ---------- background maintenance ----------

// StartMaintenance launches periodic cleanup jobs (nonces and change log
// compaction). It returns when ctx is cancelled.
func (a *API) StartMaintenance(ctx context.Context) {
	go func() {
		ticker := time.NewTicker(5 * time.Minute)
		defer ticker.Stop()
		lastPurge := time.Time{}
		for {
			select {
			case <-ctx.Done():
				return
			case now := <-ticker.C:
				if _, err := a.Store.DeleteExpiredNonces(ctx, a.now()); err != nil && !errors.Is(err, context.Canceled) {
					a.Logger.Warn("cleanup_nonces_failed", "error", err)
				}
				if now.Sub(lastPurge) >= time.Hour {
					lastPurge = now
					cutoff := now.Add(-a.Cfg.ChangesRetention)
					if n, err := a.Store.PurgeOldChanges(ctx, cutoff); err != nil && !errors.Is(err, context.Canceled) {
						a.Logger.Warn("purge_changes_failed", "error", err)
					} else if n > 0 {
						a.Logger.Info("purged_changes", "rows", n)
					}
				}
			}
		}
	}()
}

// signingPath returns the public path used by clients when computing request
// signatures. When a reverse proxy strips the base path (ALLOW_PROXY_STRIPPED_PREFIX),
// restore it so that signatures made against the public URL still verify.
func (a *API) signingPath(path string) string {
	if !a.Cfg.AllowProxyStrippedPrefix || a.Cfg.ServerBasePath == "" {
		return path
	}
	base := "/" + a.Cfg.ServerBasePath
	if path == base || strings.HasPrefix(path, base+"/") {
		return path
	}
	if path == "" || path == "/" {
		return base + "/"
	}
	return base + path
}

func parseUint(s string) (uint64, bool) {
	v, err := strconv.ParseUint(s, 10, 64)
	return v, err == nil
}
