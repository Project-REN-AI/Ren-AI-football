-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
ALTER TABLE live.replays ADD IF NOT EXISTS (has_freeze_frames boolean)
