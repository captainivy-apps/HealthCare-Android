// Package config loads all server configuration from environment variables.
// Every option has a safe default so the server can also run with an empty .env.
package config

import (
	"fmt"
	"net/url"
	"os"
	"strconv"
	"strings"
	"time"
)

type Config struct {
	Env  string
	Port string

	// ServerBasePath is the URL prefix all API routes are mounted under.
	// Defaults to "healthcare" so routes look like /healthcare/v1/...
	ServerBasePath string
	// PublicBaseURL is the externally reachable origin (scheme://host[:port]) used
	// when building QR payloads. When empty, it is derived from the incoming request.
	PublicBaseURL string
	// AllowProxyStrippedPrefix makes the API also reachable with the base path
	// stripped by a reverse proxy (e.g. tfproxy forwards /healthcare/healthz as
	// /healthz). Signature verification still uses the public /<base>/... path.
	AllowProxyStrippedPrefix bool

	MySQLHost     string
	MySQLPort     string
	MySQLUser     string
	MySQLPassword string
	MySQLDatabase string
	MySQLDSN      string

	BindCodeTTL        time.Duration
	SignMaxSkew        time.Duration
	NonceTTL           time.Duration
	RateLimitPerMinute int
	RedeemPerHour      int
	ChangesRetention   time.Duration
	MaxBodyBytes       int64
	ReadTimeout        time.Duration
	WriteTimeout       time.Duration
}

func Load() Config {
	c := Config{
		Env:                      get("APP_ENV", "production"),
		Port:                     get("HTTP_PORT", "8080"),
		ServerBasePath:           NormalizeBasePath(get("SERVER_BASE_PATH", "healthcare")),
		PublicBaseURL:            strings.TrimRight(get("PUBLIC_BASE_URL", ""), "/"),
		AllowProxyStrippedPrefix: getBool("ALLOW_PROXY_STRIPPED_PREFIX", false),
		MySQLHost:                get("MYSQL_HOST", "127.0.0.1"),
		MySQLPort:                get("MYSQL_PORT", "3306"),
		MySQLUser:                get("MYSQL_USER", "healthcare"),
		MySQLPassword:            get("MYSQL_PASSWORD", "healthcare"),
		MySQLDatabase:            get("MYSQL_DATABASE", "healthcare"),
		MySQLDSN:                 get("MYSQL_DSN", ""),
		BindCodeTTL:              getDuration("BIND_CODE_TTL", 10*time.Minute),
		SignMaxSkew:              getDuration("SIGN_MAX_SKEW", 5*time.Minute),
		NonceTTL:                 getDuration("NONCE_TTL", 10*time.Minute),
		RateLimitPerMinute:       getInt("RATE_LIMIT_PER_MINUTE", 120),
		RedeemPerHour:            getInt("BIND_REDEEM_PER_HOUR", 10),
		ChangesRetention:         getDuration("CHANGES_RETENTION", 90*24*time.Hour),
		MaxBodyBytes:             int64(getInt("MAX_BODY_BYTES", 1<<20)),
		ReadTimeout:              getDuration("HTTP_READ_TIMEOUT", 15*time.Second),
		WriteTimeout:             getDuration("HTTP_WRITE_TIMEOUT", 20*time.Second),
	}
	if c.MySQLDSN == "" {
		c.MySQLDSN = fmt.Sprintf(
			"%s:%s@tcp(%s:%s)/%s?parseTime=true&multiStatements=true&charset=utf8mb4&loc=UTC&timeout=5s",
			c.MySQLUser, c.MySQLPassword, c.MySQLHost, c.MySQLPort, c.MySQLDatabase,
		)
	}
	return c
}

// NormalizeBasePath trims spaces and slashes. "/" yields "" (routes at root).
func NormalizeBasePath(p string) string {
	p = strings.TrimSpace(p)
	p = strings.Trim(p, "/")
	return p
}

// BaseURL returns the URL prefix (no trailing slash) that clients use as API base.
func (c Config) BaseURL() string {
	if c.ServerBasePath == "" {
		return c.PublicBaseURL
	}
	if c.PublicBaseURL == "" {
		return "/" + c.ServerBasePath
	}
	return c.PublicBaseURL + "/" + c.ServerBasePath
}

// DSNForDatabase builds a DSN that targets another database (used to create it).
func (c Config) DSNForDatabase(name string) string {
	if c.MySQLDSN != "" {
		if u, err := url.Parse(c.MySQLDSN); err == nil {
			_ = u
		}
	}
	return fmt.Sprintf(
		"%s:%s@tcp(%s:%s)/%s?parseTime=true&multiStatements=true&charset=utf8mb4&loc=UTC&timeout=5s",
		c.MySQLUser, c.MySQLPassword, c.MySQLHost, c.MySQLPort, name,
	)
}

// DSNAddrOnly is used by the all-in-one entrypoint to wait for MySQL and create the schema.
func (c Config) DSNAddrOnly() string {
	return fmt.Sprintf("%s:%s@tcp(%s:%s)/?parseTime=true&multiStatements=true&charset=utf8mb4&loc=UTC&timeout=5s",
		c.MySQLUser, c.MySQLPassword, c.MySQLHost, c.MySQLPort)
}

func get(k, def string) string {
	if v, ok := os.LookupEnv(k); ok {
		return v
	}
	return def
}

func getBool(k string, def bool) bool {
	v, ok := os.LookupEnv(k)
	if !ok {
		return def
	}
	switch strings.ToLower(strings.TrimSpace(v)) {
	case "1", "true", "yes", "on":
		return true
	case "0", "false", "no", "off":
		return false
	}
	return def
}

func getInt(k string, def int) int {
	v, ok := os.LookupEnv(k)
	if !ok || strings.TrimSpace(v) == "" {
		return def
	}
	n, err := strconv.Atoi(strings.TrimSpace(v))
	if err != nil {
		return def
	}
	return n
}

func getDuration(k string, def time.Duration) time.Duration {
	v, ok := os.LookupEnv(k)
	if !ok || strings.TrimSpace(v) == "" {
		return def
	}
	v = strings.TrimSpace(v)
	if n, err := strconv.Atoi(v); err == nil {
		return time.Duration(n) * time.Second
	}
	if d, err := time.ParseDuration(v); err == nil {
		return d
	}
	return def
}
