// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package dotted

import . "net/http"

func dotError(w ResponseWriter) {
	Error(w, "boom", StatusBadRequest)
}
