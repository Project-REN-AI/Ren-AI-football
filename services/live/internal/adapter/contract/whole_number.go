// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package contract

import (
	"encoding/json/jsontext"
	"encoding/json/v2"
	"fmt"
	"math/big"
)

const precisionBits = 1 << 10

// WholeNumber is a JSON number of whole value, however it is written: JSON
// Schema takes 3, 3.0 and 3e0 as the same integer.
type WholeNumber int64

// UnmarshalJSONFrom reads one number, refusing one that is not whole or does
// not fit an int64.
func (n *WholeNumber) UnmarshalJSONFrom(decoder *jsontext.Decoder) error {
	var text jsontext.Value
	if err := json.UnmarshalDecode(decoder, &text); err != nil {
		return err
	}

	if text.Kind() != '0' {
		return fmt.Errorf("%s is not a number", text)
	}

	number, _, err := big.ParseFloat(string(text), 10, precisionBits, big.ToZero)
	if err != nil {
		return err
	}

	whole, accuracy := number.Int64()
	if accuracy != big.Exact {
		return fmt.Errorf("%s is not a whole number of 64 bits", text)
	}

	*n = WholeNumber(whole)

	return nil
}
