-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
if redis.call('GET', KEYS[1]) == ARGV[1] then
  return redis.call('DEL', KEYS[1])
end
return 0
