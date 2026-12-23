// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package other

import (
	"archive/tar"
	"io"
)

type block struct {
	written bool
}

func (b *block) WriteHeader() {
	b.written = true
}

func writeBlock(b *block) {
	b.WriteHeader()
}

func archive(w io.Writer, header *tar.Header) error {
	return tar.NewWriter(w).WriteHeader(header)
}

func headerWriter(w io.Writer) func(*tar.Header) error {
	return tar.NewWriter(w).WriteHeader
}
