// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import static org.mockito.Mockito.spy; // See ADR-0012

class MockitoWithAdrPointer {
  Runnable task = spy(Runnable.class);
}
