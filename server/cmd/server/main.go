package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"healthcare/server/internal/api"
	"healthcare/server/internal/config"
	"healthcare/server/internal/metrics"
	"healthcare/server/internal/store"
)

func main() {
	logger := slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{Level: slog.LevelInfo}))
	cfg := config.Load()

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()

	// In the compose setup MySQL runs in its own container and its image has
	// already created the database and user. Try the target database first; only
	// fall back to CREATE DATABASE (local development) when the DB is missing.
	sqlDB, err := store.Open(cfg.MySQLDSN)
	if err != nil {
		logger.Error("open_db_failed", "error", err)
		os.Exit(1)
	}
	defer sqlDB.Close()
	pingCtx, cancelPing := context.WithTimeout(ctx, 60*time.Second)
	pingErr := retry(pingCtx, 30*time.Second, func() error { return sqlDB.PingContext(pingCtx) })
	cancelPing()
	if pingErr != nil && cfg.MySQLDSN == "" {
		if err := store.EnsureDatabase(cfg.DSNAddrOnly(), cfg.MySQLDatabase); err != nil {
			logger.Warn("ensure_database_failed", "error", err)
		} else if err := retry(ctx, 30*time.Second, func() error { return sqlDB.PingContext(ctx) }); err == nil {
			pingErr = nil
		}
	}
	if pingErr != nil {
		logger.Error("mysql_unreachable", "error", pingErr)
		os.Exit(1)
	}
	if err := store.Migrate(ctx, sqlDB); err != nil {
		logger.Error("migrate_failed", "error", err)
		os.Exit(1)
	}

	st := store.New(sqlDB)
	m := &metrics.Metrics{}
	a := api.New(st, cfg, m, logger)
	a.StartMaintenance(ctx)

	srv := &http.Server{
		Addr:         ":" + cfg.Port,
		Handler:      a.Router(),
		ReadTimeout:  cfg.ReadTimeout,
		WriteTimeout: cfg.WriteTimeout,
		IdleTimeout:  60 * time.Second,
	}

	go func() {
		logger.Info("server_started", "addr", srv.Addr, "base_path", "/"+cfg.ServerBasePath, "env", cfg.Env)
		if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			logger.Error("server_failed", "error", err)
			stop()
		}
	}()

	<-ctx.Done()
	shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	if err := srv.Shutdown(shutdownCtx); err != nil {
		logger.Error("shutdown_failed", "error", err)
	}
	logger.Info("server_stopped")
}

func retry(ctx context.Context, total time.Duration, fn func() error) error {
	deadline := time.Now().Add(total)
	var lastErr error
	for {
		if err := fn(); err == nil {
			return nil
		} else {
			lastErr = err
		}
		if time.Now().After(deadline) {
			return lastErr
		}
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(2 * time.Second):
		}
	}
}
