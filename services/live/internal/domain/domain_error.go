// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

// ProblemCode identifies a kind of Problem the same way in any transport:
// <domain>.<kebab-case>, registered in contracts/problem/codes.yaml.
type ProblemCode string

// DomainError is a business rule violation detected by the domain. It
// carries only its ProblemCode and an English detail, nothing of transport.
type DomainError struct {
	code   ProblemCode
	detail string
}

// NewDomainError returns a DomainError with code and detail. The detail is
// meant for developers and may reach an HTTP client.
func NewDomainError(code ProblemCode, detail string) *DomainError {
	return &DomainError{code: code, detail: detail}
}

// Code returns the ProblemCode of the violated rule.
func (e *DomainError) Code() ProblemCode {
	return e.code
}

func (e *DomainError) Error() string {
	return e.detail
}
