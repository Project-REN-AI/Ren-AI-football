// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

// DependencyUnavailableCode is the ProblemCode of a dependency that does not
// answer.
const DependencyUnavailableCode ProblemCode = "common.dependency-unavailable"

// DependencyUnavailable returns the DomainError of a dependency that did not
// answer, or not as its contract says, because of cause.
func DependencyUnavailable(cause error) *DomainError {
	return NewDomainError(DependencyUnavailableCode, "A dependency of the service does not answer.").CausedBy(cause)
}
