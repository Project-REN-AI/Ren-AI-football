-- SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
local interval = tonumber(ARGV[1])
local capacity = tonumber(ARGV[2]) * interval
local state = redis.call('HMGET', KEYS[1], 'credit', 'updated_at')
local credit = capacity
if state[1] then
  credit = math.min(capacity, tonumber(state[1]) + math.max(0, now - tonumber(state[2])))
end
local wait = 0
if ARGV[3] == 'drain' then
  credit = math.min(credit, interval - tonumber(ARGV[4]))
elseif credit >= interval then
  credit = credit - interval
else
  wait = interval - credit
end
redis.call('HSET', KEYS[1], 'credit', credit, 'updated_at', now)
redis.call('PEXPIRE', KEYS[1], math.max(1, capacity - credit))
return wait
