package api

import (
	"encoding/json"
	"errors"
	"net/http"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/go-chi/chi/v5"

	"healthcare/server/internal/store"
)

var entityIDPattern = regexp.MustCompile(`^[A-Za-z0-9_.:\-]{1,64}$`)

const maxPayloadBytes = 64 << 10

type pushRequest struct {
	Changes []store.PushChange `json:"changes"`
}

// handlePush receives a batch of health objects from the elder device.
func (a *API) handlePush(w http.ResponseWriter, r *http.Request) {
	dev, ok := a.requireRole(w, r, "elder")
	if !ok {
		return
	}
	a.Metrics.PushRequests.Add(1)
	var req pushRequest
	if !decodeJSON(w, r, &req) {
		return
	}
	if len(req.Changes) == 0 || len(req.Changes) > 200 {
		writeError(w, r, http.StatusBadRequest, "BAD_BATCH", "每次同步需包含 1~200 条变更")
		return
	}
	for i := range req.Changes {
		c := &req.Changes[i]
		if _, ok := store.AllowedEntities[c.Entity]; !ok {
			writeError(w, r, http.StatusBadRequest, "BAD_ENTITY", "不支持的数据类型")
			return
		}
		if !entityIDPattern.MatchString(c.EntityID) {
			writeError(w, r, http.StatusBadRequest, "BAD_ENTITY_ID", "数据标识无效")
			return
		}
		if c.Version < 1 {
			writeError(w, r, http.StatusBadRequest, "BAD_VERSION", "数据版本无效")
			return
		}
		if len(c.Payload) == 0 || len(c.Payload) > maxPayloadBytes || !json.Valid(c.Payload) {
			writeError(w, r, http.StatusBadRequest, "BAD_PAYLOAD", "数据内容无效")
			return
		}
		trimmed := strings.TrimSpace(string(c.Payload))
		if c.Deleted {
			if trimmed == "" || trimmed == "null" {
				c.Payload = json.RawMessage(`{}`)
			}
		} else if !strings.HasPrefix(trimmed, "{") {
			writeError(w, r, http.StatusBadRequest, "BAD_PAYLOAD", "数据内容必须是对象")
			return
		}
	}
	res, err := a.Store.PushChanges(r.Context(), dev.ID, req.Changes)
	if err != nil {
		a.Metrics.SyncErrors.Add(1)
		if errors.Is(err, store.ErrForbidden) {
			writeError(w, r, http.StatusForbidden, "ELDER_ONLY", "长辈设备无权执行此操作")
			return
		}
		a.Logger.Error("push_failed", "error", err)
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	a.Metrics.PushChanges.Add(int64(res.Accepted))
	writeJSON(w, http.StatusOK, res)
}

func (a *API) requireActiveFamily(w http.ResponseWriter, r *http.Request, elderID string) (*store.Device, bool) {
	dev, ok := a.requireRole(w, r, "family")
	if !ok {
		return nil, false
	}
	if _, err := a.Store.ActiveBinding(r.Context(), elderID, dev.ID); err != nil {
		if errors.Is(err, store.ErrForbidden) {
			writeError(w, r, http.StatusForbidden, "NOT_BOUND", "未绑定该长辈或绑定已解除")
			return nil, false
		}
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return nil, false
	}
	return dev, true
}

func (a *API) handleSnapshot(w http.ResponseWriter, r *http.Request) {
	a.Metrics.PullRequests.Add(1)
	elderID := chi.URLParam(r, "id")
	if !entityIDPattern.MatchString(elderID) {
		writeError(w, r, http.StatusBadRequest, "BAD_ELDER", "长辈标识无效")
		return
	}
	if _, ok := a.requireActiveFamily(w, r, elderID); !ok {
		return
	}
	objs, latest, settings, err := a.Store.Snapshot(r.Context(), elderID)
	if err != nil {
		a.Metrics.SyncErrors.Add(1)
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"elder_id":    elderID,
		"latest_seq":  latest,
		"shared":      settings,
		"objects":     objs,
		"server_time": a.now(),
	})
}

type changesItem struct {
	Seq      uint64          `json:"seq"`
	Entity   string          `json:"entity"`
	EntityID string          `json:"entity_id"`
	Version  int64           `json:"version"`
	Deleted  bool            `json:"deleted"`
	Payload  json.RawMessage `json:"payload"`
}

func (a *API) handleChanges(w http.ResponseWriter, r *http.Request) {
	a.Metrics.PullRequests.Add(1)
	elderID := chi.URLParam(r, "id")
	if !entityIDPattern.MatchString(elderID) {
		writeError(w, r, http.StatusBadRequest, "BAD_ELDER", "长辈标识无效")
		return
	}
	if _, ok := a.requireActiveFamily(w, r, elderID); !ok {
		return
	}
	var since uint64
	if raw := r.URL.Query().Get("since_seq"); raw != "" {
		v, err := strconv.ParseUint(raw, 10, 64)
		if err != nil {
			writeError(w, r, http.StatusBadRequest, "BAD_CURSOR", "同步游标无效")
			return
		}
		since = v
	}
	limit := 200
	if raw := r.URL.Query().Get("limit"); raw != "" {
		v, err := strconv.Atoi(raw)
		if err != nil || v < 1 || v > 500 {
			writeError(w, r, http.StatusBadRequest, "BAD_LIMIT", "分页大小无效")
			return
		}
		limit = v
	}
	settings, err := a.Store.GetShareSettings(r.Context(), elderID)
	if err != nil {
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	res, err := a.Store.Changes(r.Context(), elderID, since, limit)
	if err != nil {
		a.Metrics.SyncErrors.Add(1)
		if errors.Is(err, store.ErrCursorExpired) {
			writeError(w, r, http.StatusGone, "CURSOR_EXPIRED", "同步游标已过期，请重新拉取全量数据")
			return
		}
		writeError(w, r, http.StatusInternalServerError, "INTERNAL", "服务暂时不可用")
		return
	}
	items := make([]changesItem, 0, len(res.Items))
	for _, c := range res.Items {
		if !store.EntityShared(c.Entity, settings) {
			continue
		}
		items = append(items, changesItem{
			Seq: c.Seq, Entity: c.Entity, EntityID: c.EntityID, Version: c.Version, Deleted: c.Deleted,
			Payload: store.FilterPayload(c.Entity, c.Payload, settings),
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items":       items,
		"next_seq":    res.NextSeq,
		"has_more":    res.HasMore,
		"shared":      settings,
		"server_time": a.now(),
	})
}

var _ = time.Now
