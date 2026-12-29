package store

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"time"

	"github.com/google/uuid"
)

func newUUID() string { return uuid.NewString() }

// AllowedEntities is the sync whitelist. Anything else is rejected by the API.
var AllowedEntities = map[string]string{
	"profile":             "share_profile",
	"medication":          "share_meds",
	"medication_schedule": "share_meds",
	"medication_log":      "share_meds",
	"followup":            "share_followups",
}

// EntityShared reports whether an entity is visible under the given settings.
// Profile entities are always delivered because the family app needs the
// member display name/avatar to tell multiple elders (爸爸/妈妈) apart; when
// share_profile is off the sensitive profile fields are stripped instead.
func EntityShared(entity string, s ShareSettings) bool {
	switch entity {
	case "profile":
		return true
	case "medication", "medication_schedule", "medication_log":
		return s.ShareMeds
	case "followup":
		return s.ShareFollowups
	default:
		return false
	}
}

type PushChange struct {
	Entity   string          `json:"entity"`
	EntityID string          `json:"entity_id"`
	Version  int64           `json:"version"`
	Deleted  bool            `json:"deleted"`
	Payload  json.RawMessage `json:"payload"`
}

// PushChanges upserts a batch of changes from the elder device. The elder is
// the single writer of its data; changes with a version not greater than the
// stored version are skipped, which makes retries idempotent.
func (s *Store) PushChanges(ctx context.Context, elderID string, changes []PushChange) (*PushResult, error) {
	tx, err := s.DB.BeginTx(ctx, nil)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback()

	// Serialize pushes per elder and make sure the device still exists.
	var dummy string
	if err := tx.QueryRowContext(ctx, `SELECT id FROM devices WHERE id=? AND revoked_at IS NULL FOR UPDATE`, elderID).Scan(&dummy); err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			return nil, ErrForbidden
		}
		return nil, err
	}

	now := time.Now().UTC()
	res := &PushResult{ServerTime: now.Format(time.RFC3339)}
	for _, ch := range changes {
		var storedVersion int64
		err := tx.QueryRowContext(ctx, `SELECT version FROM sync_objects WHERE elder_id=? AND entity=? AND entity_id=? FOR UPDATE`,
			elderID, ch.Entity, ch.EntityID).Scan(&storedVersion)
		switch {
		case errors.Is(err, sql.ErrNoRows):
			storedVersion = 0
		case err != nil:
			return nil, err
		}
		if ch.Version <= storedVersion {
			res.Skipped++
			continue
		}
		payload := []byte(ch.Payload)
		if len(payload) == 0 {
			payload = []byte("{}")
		}
		ins, err := tx.ExecContext(ctx, `INSERT INTO sync_changes(elder_id, entity, entity_id, version, deleted, payload, created_at)
			VALUES (?, ?, ?, ?, ?, ?, ?)`, elderID, ch.Entity, ch.EntityID, ch.Version, ch.Deleted, payload, now)
		if err != nil {
			return nil, err
		}
		seq, err := ins.LastInsertId()
		if err != nil {
			return nil, err
		}
		if seq > int64(res.LatestSeq) {
			res.LatestSeq = uint64(seq)
		}
		_, err = tx.ExecContext(ctx, `INSERT INTO sync_objects(elder_id, entity, entity_id, version, deleted, payload, updated_at)
			VALUES (?, ?, ?, ?, ?, ?, ?)
			ON DUPLICATE KEY UPDATE version=VALUES(version), deleted=VALUES(deleted), payload=VALUES(payload), updated_at=VALUES(updated_at)`,
			elderID, ch.Entity, ch.EntityID, ch.Version, ch.Deleted, payload, now)
		if err != nil {
			return nil, err
		}
		res.Accepted++
	}
	if err := tx.Commit(); err != nil {
		return nil, err
	}
	return res, nil
}

func maxSeq(ctx context.Context, q interface {
	QueryRowContext(context.Context, string, ...any) *sql.Row
}, elderID string) (uint64, error) {
	var v sql.NullInt64
	if err := q.QueryRowContext(ctx, `SELECT MAX(seq) FROM sync_changes WHERE elder_id=?`, elderID).Scan(&v); err != nil {
		return 0, err
	}
	if !v.Valid {
		return 0, nil
	}
	return uint64(v.Int64), nil
}

// Snapshot returns the latest visible objects for the elder for a family device.
func (s *Store) Snapshot(ctx context.Context, elderID string) ([]SnapshotObject, uint64, ShareSettings, error) {
	settings, err := s.GetShareSettings(ctx, elderID)
	if err != nil {
		return nil, 0, settings, err
	}
	latest, err := maxSeq(ctx, s.DB, elderID)
	if err != nil {
		return nil, 0, settings, err
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT entity, entity_id, version, deleted, payload, updated_at
		FROM sync_objects WHERE elder_id=? AND deleted=0 ORDER BY entity, entity_id`, elderID)
	if err != nil {
		return nil, 0, settings, err
	}
	defer rows.Close()
	out := []SnapshotObject{}
	for rows.Next() {
		var o SnapshotObject
		if err := rows.Scan(&o.Entity, &o.EntityID, &o.Version, &o.Deleted, &o.Payload, &o.UpdatedAt); err != nil {
			return nil, 0, settings, err
		}
		if !EntityShared(o.Entity, settings) {
			continue
		}
		o.Payload = FilterPayload(o.Entity, o.Payload, settings)
		out = append(out, o)
	}
	return out, latest, settings, rows.Err()
}

// FilterPayload removes fields that must not leave the server under the
// current sharing settings: stock fields when share_stock is off, and
// sensitive profile fields when share_profile is off (keeping the member
// display name/avatar and timezone so the family UI can still group data).
func FilterPayload(entity string, payload json.RawMessage, s ShareSettings) json.RawMessage {
	if entity == "medication" && !s.ShareStock {
		var m map[string]any
		if err := json.Unmarshal(payload, &m); err == nil {
			delete(m, "stock_qty")
			delete(m, "daily_use")
			delete(m, "refill_threshold")
			if b, err := json.Marshal(m); err == nil {
				return b
			}
		}
	}
	if entity == "profile" && !s.ShareProfile {
		var m map[string]any
		if err := json.Unmarshal(payload, &m); err == nil {
			keep := map[string]any{}
			for _, k := range []string{"name", "avatar", "avatar_color", "relation", "timezone"} {
				if v, ok := m[k]; ok {
					keep[k] = v
				}
			}
			if b, err := json.Marshal(keep); err == nil {
				return b
			}
		}
	}
	return payload
}

type ChangesResult struct {
	Items   []SyncChange `json:"items"`
	NextSeq uint64       `json:"next_seq"`
	HasMore bool         `json:"has_more"`
}

// Changes returns raw changes after sinceSeq. Sharing filtering is applied by
// the API layer; NextSeq advances over every scanned row so a client never
// gets stuck when all changes in a page were filtered out.
func (s *Store) Changes(ctx context.Context, elderID string, sinceSeq uint64, limit int) (*ChangesResult, error) {
	var compacted sql.NullInt64
	if err := s.DB.QueryRowContext(ctx, `SELECT compacted_seq FROM sync_cursors WHERE elder_id=?`, elderID).Scan(&compacted); err != nil && !errors.Is(err, sql.ErrNoRows) {
		return nil, err
	}
	if compacted.Valid && sinceSeq < uint64(compacted.Int64) {
		return nil, ErrCursorExpired
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT seq, entity, entity_id, version, deleted, payload, created_at
		FROM sync_changes WHERE elder_id=? AND seq > ? ORDER BY seq ASC LIMIT ?`, elderID, sinceSeq, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	res := &ChangesResult{Items: []SyncChange{}, NextSeq: sinceSeq}
	for rows.Next() {
		var c SyncChange
		if err := rows.Scan(&c.Seq, &c.Entity, &c.EntityID, &c.Version, &c.Deleted, &c.Payload, &c.UpdatedAt); err != nil {
			return nil, err
		}
		res.Items = append(res.Items, c)
		if c.Seq > res.NextSeq {
			res.NextSeq = c.Seq
		}
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	res.HasMore = len(res.Items) == limit
	return res, nil
}

// PurgeOldChanges compacts the change log; clients with older cursors must
// fall back to a snapshot.
func (s *Store) PurgeOldChanges(ctx context.Context, cutoff time.Time) (int64, error) {
	tx, err := s.DB.BeginTx(ctx, nil)
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	rows, err := tx.QueryContext(ctx, `SELECT elder_id, MAX(seq) FROM sync_changes WHERE created_at < ? GROUP BY elder_id`, cutoff.UTC())
	if err != nil {
		return 0, err
	}
	type pair struct {
		elder string
		seq   uint64
	}
	var pairs []pair
	for rows.Next() {
		var p pair
		var seq sql.NullInt64
		if err := rows.Scan(&p.elder, &seq); err != nil {
			rows.Close()
			return 0, err
		}
		if seq.Valid {
			p.seq = uint64(seq.Int64)
		}
		pairs = append(pairs, p)
	}
	rows.Close()
	now := time.Now().UTC()
	for _, p := range pairs {
		if _, err := tx.ExecContext(ctx, `INSERT INTO sync_cursors(elder_id, compacted_seq, updated_at) VALUES (?, ?, ?)
			ON DUPLICATE KEY UPDATE compacted_seq=GREATEST(compacted_seq, VALUES(compacted_seq)), updated_at=VALUES(updated_at)`, p.elder, p.seq, now); err != nil {
			return 0, err
		}
	}
	res, err := tx.ExecContext(ctx, `DELETE FROM sync_changes WHERE created_at < ?`, cutoff.UTC())
	if err != nil {
		return 0, err
	}
	n, _ := res.RowsAffected()
	if err := tx.Commit(); err != nil {
		return 0, err
	}
	return n, nil
}

// DeleteElderData physically removes all cloud data for the elder and revokes
// all bindings and unused bind codes.
func (s *Store) DeleteElderData(ctx context.Context, elderID string) error {
	tx, err := s.DB.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	now := time.Now().UTC()
	stmts := []struct {
		q    string
		args []any
	}{
		{`DELETE FROM sync_objects WHERE elder_id=?`, []any{elderID}},
		{`DELETE FROM sync_changes WHERE elder_id=?`, []any{elderID}},
		{`DELETE FROM sync_cursors WHERE elder_id=?`, []any{elderID}},
		{`UPDATE bind_codes SET used_at=? WHERE elder_device_id=? AND used_at IS NULL`, []any{now, elderID}},
		{`UPDATE bindings SET status='revoked', revoked_at=? WHERE elder_device_id=? AND status <> 'revoked'`, []any{now, elderID}},
	}
	for _, st := range stmts {
		if _, err := tx.ExecContext(ctx, st.q, st.args...); err != nil {
			return err
		}
	}
	return tx.Commit()
}
