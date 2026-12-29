package api

import (
	"crypto/ed25519"
	"encoding/base64"
	"errors"
	"net/http"
	"strings"

	"github.com/google/uuid"

	"healthcare/server/internal/auth"
	"healthcare/server/internal/store"
)

func (a *API) handleHealthz(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, map[string]any{"ok": true, "service": "healthcare-server"})
}

func (a *API) handleReadyz(w http.ResponseWriter, r *http.Request) {
	if err := a.Store.DB.PingContext(r.Context()); err != nil {
		writeError(w, r, http.StatusServiceUnavailable, "DB_UNAVAILABLE", "数据库不可用")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

type registerRequest struct {
	Role      string `json:"role"`
	Platform  string `json:"platform"`
	Name      string `json:"name"`
	PublicKey string `json:"public_key"`
	Signature string `json:"signature"`
}

// handleRegister registers a device public key. No account, phone or password
// is involved; possession of the private key is the identity.
func (a *API) handleRegister(w http.ResponseWriter, r *http.Request) {
	r.Body = http.MaxBytesReader(w, r.Body, 8<<10)
	var req registerRequest
	if !decodeJSON(w, r, &req) {
		return
	}
	req.Role = strings.TrimSpace(req.Role)
	rawPlatform := strings.TrimSpace(req.Platform)
	rawName := strings.TrimSpace(req.Name)
	if rawName == "" {
		if req.Role == "elder" {
			rawName = "长辈设备"
		} else {
			rawName = "家属设备"
		}
	}
	req.Platform = truncate(rawPlatform, 32)
	req.Name = truncate(rawName, 64)
	if req.Role != "elder" && req.Role != "family" {
		writeError(w, r, http.StatusBadRequest, "BAD_ROLE", "设备角色无效")
		return
	}
	if req.Platform == "" {
		req.Platform = "android"
	}
	pub, err := auth.ParsePublicKey(req.PublicKey)
	if err != nil {
		writeError(w, r, http.StatusBadRequest, "BAD_PUBLIC_KEY", "设备公钥无效")
		return
	}
	if len(rawPlatform) > 32 || len([]rune(rawName)) > 64 {
		writeError(w, r, http.StatusBadRequest, "BAD_DEVICE_INFO", "设备名称过长")
		return
	}
	msg := auth.RegistrationCanonical(req.Role, rawPlatform, rawName, pub)
	if err := auth.Verify(pub, msg, req.Signature); err != nil {
		writeError(w, r, http.StatusUnauthorized, "BAD_SIGNATURE", "设备签名校验失败")
		return
	}

	if existing, err := a.Store.DeviceByPubkey(r.Context(), pub); err == nil {
		if existing.Role != req.Role {
			writeError(w, r, http.StatusConflict, "DEVICE_EXISTS", "该设备已注册为其他角色")
			return
		}
		writeJSON(w, http.StatusOK, map[string]any{"device_id": existing.ID, "role": existing.Role, "existing": true})
		return
	} else if !errors.Is(err, store.ErrNotFound) {
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}

	id := uuid.NewString()
	if err := a.Store.InsertDevice(r.Context(), id, req.Role, req.Name, req.Platform, pub); err != nil {
		// Concurrent registration of the same key: return the winner.
		if existing, e2 := a.Store.DeviceByPubkey(r.Context(), pub); e2 == nil && existing.Role == req.Role {
			writeJSON(w, http.StatusOK, map[string]any{"device_id": existing.ID, "role": existing.Role, "existing": true})
			return
		}
		a.Logger.Error("register_device_failed", "error", err)
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{"device_id": id, "role": req.Role})
}

func truncate(s string, max int) string {
	r := []rune(s)
	if len(r) <= max {
		return s
	}
	return string(r[:max])
}

// pubkeyBase64 is a small helper used by tests.
func pubkeyBase64(pub ed25519.PublicKey) string {
	return base64.StdEncoding.EncodeToString(pub)
}
