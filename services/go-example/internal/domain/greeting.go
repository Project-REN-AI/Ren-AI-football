// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

import "strings"

const BlankNameCode ProblemCode = "example.blank-name"

var errBlankName = NewDomainError(BlankNameCode, "name is blank")

func Greet(name string) (string, error) {
	trimmed := strings.TrimSpace(name)
	if trimmed == "" {
		return "", errBlankName
	}

	return "Hello, " + trimmed + "!", nil
}
