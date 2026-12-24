// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package domain

const wordBits = 64

type indexSet map[int]uint64

func (s indexSet) add(index int) bool {
	if s.has(index) {
		return false
	}

	s[index/wordBits] |= 1 << (index % wordBits)

	return true
}

func (s indexSet) has(index int) bool {
	return s[index/wordBits]&(1<<(index%wordBits)) != 0
}
