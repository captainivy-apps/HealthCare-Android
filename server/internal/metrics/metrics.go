// Package metrics exposes a few Prometheus text-format counters without
// pulling in the Prometheus client library.
package metrics

import (
	"fmt"
	"net/http"
	"sync/atomic"
)

type Metrics struct {
	Requests        atomic.Int64
	BindingsCreated atomic.Int64
	PushRequests    atomic.Int64
	PushChanges     atomic.Int64
	PullRequests    atomic.Int64
	AuthFailures    atomic.Int64
	RateLimited     atomic.Int64
	SyncErrors      atomic.Int64
}

func (m *Metrics) Handler() http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/plain; version=0.0.4; charset=utf-8")
		write := func(name, typ string, v int64) {
			fmt.Fprintf(w, "# TYPE %s %s\n%s %d\n", name, typ, name, v)
		}
		write("healthcare_http_requests_total", "counter", m.Requests.Load())
		write("healthcare_bindings_created_total", "counter", m.BindingsCreated.Load())
		write("healthcare_sync_push_requests_total", "counter", m.PushRequests.Load())
		write("healthcare_sync_push_changes_total", "counter", m.PushChanges.Load())
		write("healthcare_sync_pull_requests_total", "counter", m.PullRequests.Load())
		write("healthcare_auth_failures_total", "counter", m.AuthFailures.Load())
		write("healthcare_rate_limited_total", "counter", m.RateLimited.Load())
		write("healthcare_sync_errors_total", "counter", m.SyncErrors.Load())
	})
}
