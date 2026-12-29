// Package store implements persistence on MySQL. It intentionally uses plain
// database/sql with hand written SQL so the service builds with very few deps.
package store

import (
	"context"
	"database/sql"
	"embed"
	"encoding/json"
	"errors"
	"fmt"
	"io/fs"
	"sort"
	"strings"
	"time"

	_ "github.com/go-sql-driver/mysql"
)

//go:embed migrations/*.sql
var migrationFS embed.FS

var (
	ErrNotFound      = errors.New("not found")
	ErrAlreadyBound  = errors.New("already bound")
	ErrCodeUsed      = errors.New("bind code already used")
	ErrCodeExpired   = errors.New("bind code expired")
	ErrCursorExpired = errors.New("cursor expired")
	ErrInvalidState  = errors.New("invalid state")
	ErrForbidden     = errors.New("forbidden")
)

type Store struct {
	DB *sql.DB
}

type Device struct {
	ID         string
	Role       string
	Name       string
	Platform   string
	Pubkey     []byte
	CreatedAt  time.Time
	LastSeenAt time.Time
	RevokedAt  sql.NullTime
}

type ShareSettings struct {
	ShareMeds      bool  `json:"share_meds"`
	ShareFollowups bool  `json:"share_followups"`
	ShareStock     bool  `json:"share_stock"`
	ShareProfile   bool  `json:"share_profile"`
	ShareDiet      bool  `json:"share_diet"`
	RequireConfirm bool  `json:"require_confirm"`
	UpdatedAt      int64 `json:"updated_at"`
}

func DefaultShareSettings() ShareSettings {
	return ShareSettings{ShareMeds: true, ShareFollowups: true, ShareStock: true}
}

type BindingView struct {
	ID            string    `json:"id"`
	ElderID       string    `json:"elder_id,omitempty"`
	FamilyID      string    `json:"family_id,omitempty"`
	CounterpartID string    `json:"counterpart_id"`
	Counterpart   string    `json:"counterpart_name"`
	Status        string    `json:"status"`
	CreatedAt     time.Time `json:"created_at"`
	LastSeenAt    time.Time `json:"counterpart_last_seen_at"`
	ElderLabel    string    `json:"elder_label,omitempty"`
}

type SyncChange struct {
	Seq       uint64          `json:"seq"`
	Entity    string          `json:"entity"`
	EntityID  string          `json:"entity_id"`
	Version   int64           `json:"version"`
	Deleted   bool            `json:"deleted"`
	Payload   json.RawMessage `json:"payload"`
	UpdatedAt time.Time       `json:"-"`
}

type PushResult struct {
	Accepted   int    `json:"accepted"`
	Skipped    int    `json:"skipped"`
	LatestSeq  uint64 `json:"latest_seq"`
	ServerTime string `json:"server_time"`
}

type SnapshotObject struct {
	Entity    string          `json:"entity"`
	EntityID  string          `json:"entity_id"`
	Version   int64           `json:"version"`
	Deleted   bool            `json:"deleted"`
	Payload   json.RawMessage `json:"payload"`
	UpdatedAt time.Time       `json:"updated_at"`
}

func Open(dsn string) (*sql.DB, error) {
	db, err := sql.Open("mysql", dsn)
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(25)
	db.SetMaxIdleConns(10)
	db.SetConnMaxLifetime(5 * time.Minute)
	return db, nil
}

// EnsureDatabase creates the target schema if it does not exist yet.
func EnsureDatabase(addrDSN, dbName string) error {
	if !validIdent(dbName) {
		return fmt.Errorf("invalid database name %q", dbName)
	}
	db, err := sql.Open("mysql", addrDSN)
	if err != nil {
		return err
	}
	defer db.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	_, err = db.ExecContext(ctx, "CREATE DATABASE IF NOT EXISTS `"+dbName+"` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci")
	return err
}

func validIdent(s string) bool {
	if s == "" || len(s) > 64 {
		return false
	}
	for _, r := range s {
		if !(r == '_' || r >= 'a' && r <= 'z' || r >= 'A' && r <= 'Z' || r >= '0' && r <= '9') {
			return false
		}
	}
	return true
}

// Migrate applies embedded migrations that have not been applied yet.
func Migrate(ctx context.Context, db *sql.DB) error {
	entries, err := fs.ReadDir(migrationFS, "migrations")
	if err != nil {
		return err
	}
	names := make([]string, 0, len(entries))
	for _, e := range entries {
		if !e.IsDir() && strings.HasSuffix(e.Name(), ".sql") {
			names = append(names, e.Name())
		}
	}
	sort.Strings(names)
	if _, err := db.ExecContext(ctx, `CREATE TABLE IF NOT EXISTS schema_migrations (
		version VARCHAR(64) NOT NULL PRIMARY KEY, applied_at DATETIME(3) NOT NULL)`); err != nil {
		return err
	}
	for _, name := range names {
		var n int
		if err := db.QueryRowContext(ctx, `SELECT COUNT(*) FROM schema_migrations WHERE version=?`, name).Scan(&n); err != nil {
			return err
		}
		if n > 0 {
			continue
		}
		body, err := migrationFS.ReadFile("migrations/" + name)
		if err != nil {
			return err
		}
		if _, err := db.ExecContext(ctx, string(body)); err != nil {
			return fmt.Errorf("migration %s: %w", name, err)
		}
		if _, err := db.ExecContext(ctx, `INSERT INTO schema_migrations(version, applied_at) VALUES (?, ?)`, name, time.Now().UTC()); err != nil {
			return err
		}
	}
	return nil
}

func New(db *sql.DB) *Store { return &Store{DB: db} }

// ---------- devices ----------

func (s *Store) DeviceByPubkey(ctx context.Context, pubkey []byte) (*Device, error) {
	d := &Device{}
	err := s.DB.QueryRowContext(ctx, `SELECT id, role, name, platform, pubkey, created_at, last_seen_at, revoked_at
		FROM devices WHERE pubkey=?`, pubkey).Scan(&d.ID, &d.Role, &d.Name, &d.Platform, &d.Pubkey, &d.CreatedAt, &d.LastSeenAt, &d.RevokedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrNotFound
	}
	return d, err
}

func (s *Store) DeviceByID(ctx context.Context, id string) (*Device, error) {
	d := &Device{}
	err := s.DB.QueryRowContext(ctx, `SELECT id, role, name, platform, pubkey, created_at, last_seen_at, revoked_at
		FROM devices WHERE id=?`, id).Scan(&d.ID, &d.Role, &d.Name, &d.Platform, &d.Pubkey, &d.CreatedAt, &d.LastSeenAt, &d.RevokedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrNotFound
	}
	return d, err
}

func (s *Store) InsertDevice(ctx context.Context, id, role, name, platform string, pubkey []byte) error {
	now := time.Now().UTC()
	_, err := s.DB.ExecContext(ctx, `INSERT INTO devices(id, role, name, platform, pubkey, created_at, last_seen_at)
		VALUES (?, ?, ?, ?, ?, ?, ?)`, id, role, name, platform, pubkey, now, now)
	return err
}

func (s *Store) TouchDevice(ctx context.Context, id string, at time.Time) error {
	_, err := s.DB.ExecContext(ctx, `UPDATE devices SET last_seen_at=? WHERE id=?`, at.UTC(), id)
	return err
}

// InsertNonce returns false when the nonce was already used (replay).
func (s *Store) InsertNonce(ctx context.Context, deviceID string, nonce []byte, expiresAt time.Time) (bool, error) {
	_, err := s.DB.ExecContext(ctx, `INSERT INTO request_nonces(device_id, nonce, expires_at) VALUES (?, ?, ?)`, deviceID, nonce, expiresAt.UTC())
	if err != nil {
		if strings.Contains(err.Error(), "Duplicate entry") {
			return false, nil
		}
		return false, err
	}
	return true, nil
}

func (s *Store) DeleteExpiredNonces(ctx context.Context, now time.Time) (int64, error) {
	res, err := s.DB.ExecContext(ctx, `DELETE FROM request_nonces WHERE expires_at < ?`, now.UTC())
	if err != nil {
		return 0, err
	}
	return res.RowsAffected()
}

// ---------- bind codes & bindings ----------

func (s *Store) CreateBindCode(ctx context.Context, id string, codeHash []byte, elderID string, expiresAt time.Time) error {
	tx, err := s.DB.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	now := time.Now().UTC()
	// Invalidate any previous unused code of this elder.
	if _, err := tx.ExecContext(ctx, `UPDATE bind_codes SET used_at=? WHERE elder_device_id=? AND used_at IS NULL`, now, elderID); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `INSERT INTO bind_codes(id, code_hash, elder_device_id, expires_at, created_at)
		VALUES (?, ?, ?, ?, ?)`, id, codeHash, elderID, expiresAt.UTC(), now); err != nil {
		return err
	}
	return tx.Commit()
}

type RedeemResult struct {
	BindingID string        `json:"binding_id"`
	ElderID   string        `json:"elder_id"`
	FamilyID  string        `json:"family_id"`
	Status    string        `json:"status"`
	Settings  ShareSettings `json:"share_settings"`
}

func (s *Store) RedeemBindCode(ctx context.Context, codeHash []byte, familyID string) (*RedeemResult, error) {
	tx, err := s.DB.BeginTx(ctx, nil)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback()
	now := time.Now().UTC()
	var (
		codeID, elderID string
		expiresAt       time.Time
		usedAt          sql.NullTime
	)
	err = tx.QueryRowContext(ctx, `SELECT id, elder_device_id, expires_at, used_at FROM bind_codes WHERE code_hash=? FOR UPDATE`, codeHash).
		Scan(&codeID, &elderID, &expiresAt, &usedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrNotFound
	}
	if err != nil {
		return nil, err
	}
	if usedAt.Valid {
		return nil, ErrCodeUsed
	}
	if !now.Before(expiresAt) {
		return nil, ErrCodeExpired
	}
	var existing string
	err = tx.QueryRowContext(ctx, `SELECT id FROM bindings WHERE elder_device_id=? AND family_device_id=? AND status IN ('pending','active') LIMIT 1 FOR UPDATE`, elderID, familyID).Scan(&existing)
	if err == nil {
		return nil, ErrAlreadyBound
	}
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return nil, err
	}
	settings, err := shareSettingsTx(ctx, tx, elderID)
	if err != nil {
		return nil, err
	}
	status := "active"
	var confirmedAt any = now
	if settings.RequireConfirm {
		status = "pending"
		confirmedAt = nil
	}
	id := newUUID()
	if _, err := tx.ExecContext(ctx, `INSERT INTO bindings(id, elder_device_id, family_device_id, status, created_at, confirmed_at)
		VALUES (?, ?, ?, ?, ?, ?)`, id, elderID, familyID, status, now, confirmedAt); err != nil {
		return nil, err
	}
	if _, err := tx.ExecContext(ctx, `UPDATE bind_codes SET used_at=? WHERE id=?`, now, codeID); err != nil {
		return nil, err
	}
	if err := tx.Commit(); err != nil {
		return nil, err
	}
	return &RedeemResult{BindingID: id, ElderID: elderID, FamilyID: familyID, Status: status, Settings: settings}, nil
}

// ListBindings returns non-revoked bindings relevant to the caller, already
// oriented from the caller's point of view (counterpart fields are filled).
func (s *Store) ListBindings(ctx context.Context, deviceID, role string) ([]BindingView, error) {
	var q, arg string
	if role == "elder" {
		q = `SELECT b.id, b.elder_device_id, b.family_device_id, b.status, b.elder_label, b.created_at,
			d.name, d.last_seen_at
			FROM bindings b JOIN devices d ON d.id = b.family_device_id
			WHERE b.elder_device_id=? AND b.status IN ('pending','active') ORDER BY b.created_at DESC`
		arg = deviceID
	} else {
		q = `SELECT b.id, b.elder_device_id, b.family_device_id, b.status, b.elder_label, b.created_at,
			d.name, d.last_seen_at
			FROM bindings b JOIN devices d ON d.id = b.elder_device_id
			WHERE b.family_device_id=? AND b.status IN ('pending','active') ORDER BY b.created_at DESC`
		arg = deviceID
	}
	rows, err := s.DB.QueryContext(ctx, q, arg)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []BindingView{}
	for rows.Next() {
		var v BindingView
		if err := rows.Scan(&v.ID, &v.ElderID, &v.FamilyID, &v.Status, &v.ElderLabel, &v.CreatedAt, &v.Counterpart, &v.LastSeenAt); err != nil {
			return nil, err
		}
		if role == "elder" {
			v.CounterpartID = v.FamilyID
		} else {
			v.CounterpartID = v.ElderID
		}
		out = append(out, v)
	}
	return out, rows.Err()
}

func (s *Store) ConfirmBinding(ctx context.Context, elderID, bindingID string, approve bool) error {
	tx, err := s.DB.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	var status string
	err = tx.QueryRowContext(ctx, `SELECT status FROM bindings WHERE id=? AND elder_device_id=? FOR UPDATE`, bindingID, elderID).Scan(&status)
	if errors.Is(err, sql.ErrNoRows) {
		return ErrNotFound
	}
	if err != nil {
		return err
	}
	if status != "pending" {
		return ErrInvalidState
	}
	now := time.Now().UTC()
	if approve {
		_, err = tx.ExecContext(ctx, `UPDATE bindings SET status='active', confirmed_at=? WHERE id=?`, now, bindingID)
	} else {
		_, err = tx.ExecContext(ctx, `UPDATE bindings SET status='revoked', revoked_at=? WHERE id=?`, now, bindingID)
	}
	if err != nil {
		return err
	}
	return tx.Commit()
}

// RevokeBinding revokes a binding if the caller is either party. Revoking an
// already revoked binding is a no-op.
func (s *Store) RevokeBinding(ctx context.Context, deviceID, bindingID string) error {
	res, err := s.DB.ExecContext(ctx, `UPDATE bindings SET status='revoked', revoked_at=?
		WHERE id=? AND (elder_device_id=? OR family_device_id=?) AND status <> 'revoked'`,
		time.Now().UTC(), bindingID, deviceID, deviceID)
	if err != nil {
		return err
	}
	n, _ := res.RowsAffected()
	if n == 0 {
		var exists int
		if err := s.DB.QueryRowContext(ctx, `SELECT COUNT(*) FROM bindings WHERE id=? AND (elder_device_id=? OR family_device_id=?)`, bindingID, deviceID, deviceID).Scan(&exists); err != nil {
			return err
		}
		if exists == 0 {
			return ErrNotFound
		}
	}
	return nil
}

// ActiveBinding returns the binding when the family device has an active
// binding to the elder device.
func (s *Store) ActiveBinding(ctx context.Context, elderID, familyID string) (string, error) {
	var id string
	err := s.DB.QueryRowContext(ctx, `SELECT id FROM bindings WHERE elder_device_id=? AND family_device_id=? AND status='active' LIMIT 1`, elderID, familyID).Scan(&id)
	if errors.Is(err, sql.ErrNoRows) {
		return "", ErrForbidden
	}
	return id, err
}

// ---------- sharing settings ----------

const settingsCols = `share_meds, share_followups, share_stock, share_profile, share_diet, require_confirm, updated_at`

func scanSettings(s interface{ Scan(...any) error }) (ShareSettings, error) {
	var v ShareSettings
	var ts time.Time
	err := s.Scan(&v.ShareMeds, &v.ShareFollowups, &v.ShareStock, &v.ShareProfile, &v.ShareDiet, &v.RequireConfirm, &ts)
	if err != nil {
		return v, err
	}
	v.UpdatedAt = ts.UnixMilli()
	return v, nil
}

func (s *Store) GetShareSettings(ctx context.Context, elderID string) (ShareSettings, error) {
	v, err := scanSettings(s.DB.QueryRowContext(ctx, `SELECT `+settingsCols+` FROM share_settings WHERE elder_device_id=?`, elderID))
	if errors.Is(err, sql.ErrNoRows) {
		return DefaultShareSettings(), nil
	}
	return v, err
}

func shareSettingsTx(ctx context.Context, tx *sql.Tx, elderID string) (ShareSettings, error) {
	v, err := scanSettings(tx.QueryRowContext(ctx, `SELECT `+settingsCols+` FROM share_settings WHERE elder_device_id=?`, elderID))
	if errors.Is(err, sql.ErrNoRows) {
		return DefaultShareSettings(), nil
	}
	return v, err
}

func (s *Store) PutShareSettings(ctx context.Context, elderID string, v ShareSettings) (ShareSettings, error) {
	now := time.Now().UTC()
	_, err := s.DB.ExecContext(ctx, `INSERT INTO share_settings
		(elder_device_id, share_meds, share_followups, share_stock, share_profile, share_diet, require_confirm, updated_at)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?)
		ON DUPLICATE KEY UPDATE share_meds=VALUES(share_meds), share_followups=VALUES(share_followups),
		share_stock=VALUES(share_stock), share_profile=VALUES(share_profile), share_diet=VALUES(share_diet),
		require_confirm=VALUES(require_confirm), updated_at=VALUES(updated_at)`,
		elderID, v.ShareMeds, v.ShareFollowups, v.ShareStock, v.ShareProfile, v.ShareDiet, v.RequireConfirm, now)
	if err != nil {
		return v, err
	}
	v.UpdatedAt = now.UnixMilli()
	return v, nil
}
