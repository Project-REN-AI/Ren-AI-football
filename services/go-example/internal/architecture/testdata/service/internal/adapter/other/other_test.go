// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package other

import "net/http"

func fake(w http.ResponseWriter) {
	http.Error(w, "boom", http.StatusBadRequest)
}
