-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
for i = 1, #KEYS, 2 do
  local entries = redis.call('SMEMBERS', KEYS[i])
  for first = 1, #entries, 1000 do
    redis.call('DEL', unpack(entries, first, math.min(first + 999, #entries)))
  end
  redis.call('DEL', KEYS[i])
  redis.call('INCR', KEYS[i + 1])
  redis.call('PEXPIRE', KEYS[i + 1], ARGV[1])
end
return #KEYS / 2
