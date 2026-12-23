// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package problem

import "net/http"

func write(w http.ResponseWriter, status int) {
	w.WriteHeader(status)
	http.Error(w, "boom", http.StatusInternalServerError)
}
