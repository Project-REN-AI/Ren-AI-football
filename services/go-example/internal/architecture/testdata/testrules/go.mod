module example.com/testrules

go 1.27.4

require (
	github.com/cucumber/godog v0.0.0
	github.com/golang/mock v0.0.0
	github.com/stretchr/testify v0.0.0
	github.com/testcontainers/testcontainers-go v0.0.0
	go.uber.org/mock v0.0.0
)

replace (
	github.com/cucumber/godog => ./stubs/godog
	github.com/golang/mock => ./stubs/golangmock
	github.com/stretchr/testify => ./stubs/testify
	github.com/testcontainers/testcontainers-go => ./stubs/testcontainers
	go.uber.org/mock => ./stubs/ubermock
)
