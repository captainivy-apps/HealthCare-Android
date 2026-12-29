package api

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/base32"
	"errors"
	"net/http"
	"net/url"
	"strings"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"

	"healthcare/server/internal/store"
)

const bindCodeEncoding = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

func generateBindCode() (string, error) {
	buf := make([]byte, 20) // 160 bits of entropy
	if _, err := rand.Read(buf); err != nil {
		return "", err
	}
	return base32.NewEncoding(bindCodeEncoding).WithPadding(base32.NoPadding).EncodeToString(buf), nil
}

func normalizeBindCode(code string) string {
	var b strings.Builder
	for _, r := range strings.ToUpper(strings.TrimSpace(code)) {
		if r == ' ' || r == '-' || r == '\n' || r == '\t' {
			continue
		}
		b.WriteRune(r)
	}
	return b.String()
}

func hashCode(code string) []byte {
	sum := sha256.Sum256([]byte(code))
	return sum[:]
}

func (a *API) scheme(r *http.Request) string {
	if p := r.Header.Get("X-Forwarded-Proto"); p != "" {
		return p
	}
	if r.TLS != nil {
		return "https"
	}
	return "http"
}

// handleCreateBindCode lets an elder device create a short lived, single-use
// binding code that is rendered as a QR code on the elder's screen.
func (a *API) handleCreateBindCode(w http.ResponseWriter, r *http.Request) {
	dev, ok := a.requireRole(w, r, "elder")
	if !ok {
		return
	}
	code, err := generateBindCode()
	if err != nil {
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	now := a.now()
	expires := now.Add(a.Cfg.BindCodeTTL)
	if err := a.Store.CreateBindCode(r.Context(), uuid.NewString(), hashCode(code), dev.ID, expires); err != nil {
		a.Logger.Error("create_bind_code_failed", "error", err)
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	apiBase := ""
	if a.Cfg.PublicBaseURL != "" {
		apiBase = a.Cfg.BaseURL()
	} else {
		apiBase = a.scheme(r) + "://" + r.Host
		if a.Cfg.ServerBasePath != "" {
			apiBase += "/" + a.Cfg.ServerBasePath
		}
	}
	qr := "healthcare://bind?v=1&s=" + url.QueryEscape(apiBase) + "&c=" + url.QueryEscape(code)
	writeJSON(w, http.StatusCreated, map[string]any{
		"code":        code,
		"base_url":    apiBase,
		"qr_payload":  qr,
		"expires_at":  expires,
		"ttl_seconds": int(a.Cfg.BindCodeTTL.Seconds()),
	})
}

type redeemRequest struct {
	Code string `json:"code"`
}

// handleRedeem binds a family device to an elder device using a QR code.
func (a *API) handleRedeem(w http.ResponseWriter, r *http.Request) {
	fam, ok := a.requireRole(w, r, "family")
	if !ok {
		return
	}
	if !a.redeemLimiter.Allow(clientIP(r)) {
		a.Metrics.RateLimited.Add(1)
		writeError(w, r, http.StatusTooManyRequests, "RATE_LIMITED", "尝试次数过多，请稍后再试")
		return
	}
	var req redeemRequest
	if !decodeJSON(w, r, &req) {
		return
	}
	code := normalizeBindCode(req.Code)
	if len(code) < 16 || len(code) > 64 {
		writeError(w, r, http.StatusBadRequest, "BIND_CODE_INVALID", "绑定码无效，请让长辈重新生成二维码")
		return
	}
	res, err := a.Store.RedeemBindCode(r.Context(), hashCode(code), fam.ID)
	switch {
	case errors.Is(err, store.ErrNotFound):
		writeError(w, r, http.StatusNotFound, "BIND_CODE_INVALID", "绑定码无效，请让长辈重新生成二维码")
	case errors.Is(err, store.ErrCodeUsed):
		writeError(w, r, http.StatusGone, "BIND_CODE_USED", "该绑定码已使用，请让长辈重新生成二维码")
	case errors.Is(err, store.ErrCodeExpired):
		writeError(w, r, http.StatusGone, "BIND_CODE_EXPIRED", "二维码已过期，请让长辈重新生成")
	case errors.Is(err, store.ErrAlreadyBound):
		writeError(w, r, http.StatusConflict, "ALREADY_BOUND", "您已经绑定过这位长辈")
	case err != nil:
		a.Logger.Error("redeem_failed", "error", err)
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
	default:
		a.Metrics.BindingsCreated.Add(1)
		writeJSON(w, http.StatusCreated, res)
	}
}

func (a *API) handleListBindings(w http.ResponseWriter, r *http.Request) {
	dev := deviceFrom(r.Context())
	list, err := a.Store.ListBindings(r.Context(), dev.ID, dev.Role)
	if err != nil {
		a.Logger.Error("list_bindings_failed", "error", err)
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"bindings": list, "server_time": a.now()})
}

type confirmRequest struct {
	Approve *bool `json:"approve"`
}

func (a *API) handleConfirmBinding(w http.ResponseWriter, r *http.Request) {
	dev, ok := a.requireRole(w, r, "elder")
	if !ok {
		return
	}
	var req confirmRequest
	if !decodeJSON(w, r, &req) {
		return
	}
	if req.Approve == nil {
		writeError(w, r, http.StatusBadRequest, "BAD_REQUEST", "缺少确认结果")
		return
	}
	id := chi.URLParam(r, "id")
	err := a.Store.ConfirmBinding(r.Context(), dev.ID, id, *req.Approve)
	switch {
	case errors.Is(err, store.ErrNotFound):
		writeError(w, r, http.StatusNotFound, "BINDING_NOT_FOUND", "绑定不存在")
	case errors.Is(err, store.ErrInvalidState):
		writeError(w, r, http.StatusConflict, "INVALID_STATE", "该绑定无需确认")
	case err != nil:
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
	default:
		writeJSON(w, http.StatusOK, map[string]any{"ok": true})
	}
}

func (a *API) handleRevokeBinding(w http.ResponseWriter, r *http.Request) {
	dev := deviceFrom(r.Context())
	id := chi.URLParam(r, "id")
	err := a.Store.RevokeBinding(r.Context(), dev.ID, id)
	switch {
	case errors.Is(err, store.ErrNotFound):
		writeError(w, r, http.StatusNotFound, "BINDING_NOT_FOUND", "绑定不存在")
	case err != nil:
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
	default:
		writeJSON(w, http.StatusOK, map[string]any{"ok": true})
	}
}

func (a *API) handleGetShareSettings(w http.ResponseWriter, r *http.Request) {
	dev, ok := a.requireRole(w, r, "elder")
	if !ok {
		return
	}
	s, err := a.Store.GetShareSettings(r.Context(), dev.ID)
	if err != nil {
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	writeJSON(w, http.StatusOK, s)
}

type shareSettingsRequest struct {
	ShareMeds      *bool `json:"share_meds"`
	ShareFollowups *bool `json:"share_followups"`
	ShareStock     *bool `json:"share_stock"`
	ShareProfile   *bool `json:"share_profile"`
	ShareDiet      *bool `json:"share_diet"`
	RequireConfirm *bool `json:"require_confirm"`
	// UpdatedAt is accepted (and ignored) so clients can round-trip the GET response.
	UpdatedAt *int64 `json:"updated_at,omitempty"`
}

func (a *API) handlePutShareSettings(w http.ResponseWriter, r *http.Request) {
	dev, ok := a.requireRole(w, r, "elder")
	if !ok {
		return
	}
	var req shareSettingsRequest
	if !decodeJSON(w, r, &req) {
		return
	}
	if req.ShareMeds == nil || req.ShareFollowups == nil || req.ShareStock == nil || req.ShareProfile == nil || req.RequireConfirm == nil {
		writeError(w, r, http.StatusBadRequest, "BAD_REQUEST", "缺少共享设置项")
		return
	}
	shareDiet := false
	if req.ShareDiet != nil {
		shareDiet = *req.ShareDiet
	}
	saved, err := a.Store.PutShareSettings(r.Context(), dev.ID, store.ShareSettings{
		ShareMeds:      *req.ShareMeds,
		ShareFollowups: *req.ShareFollowups,
		ShareStock:     *req.ShareStock,
		ShareProfile:   *req.ShareProfile,
		ShareDiet:      shareDiet,
		RequireConfirm: *req.RequireConfirm,
	})
	if err != nil {
		a.Logger.Error("put_share_settings_failed", "error", err)
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	writeJSON(w, http.StatusOK, saved)
}

func (a *API) handleDeleteElderData(w http.ResponseWriter, r *http.Request) {
	dev, ok := a.requireRole(w, r, "elder")
	if !ok {
		return
	}
	if err := a.Store.DeleteElderData(r.Context(), dev.ID); err != nil {
		a.Logger.Error("delete_elder_data_failed", "error", err)
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

var _ = time.Now
