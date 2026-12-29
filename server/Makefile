.PHONY: build run test test-integration docker-up docker-down docker-logs

build:
	go build -o bin/healthcare-server ./cmd/server

run:
	go run ./cmd/server

test:
	go test ./...

# Requires a reachable MySQL database; tests are skipped without it.
test-integration:
	TEST_MYSQL_DSN='root@tcp(127.0.0.1:3306)/healthcare_test?parseTime=true&multiStatements=true&charset=utf8mb4&loc=UTC' go test -count=1 ./...

docker-up:
	docker compose up -d --build

docker-down:
	docker compose down

docker-logs:
	docker compose logs -f
