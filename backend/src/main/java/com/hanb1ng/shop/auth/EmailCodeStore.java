package com.hanb1ng.shop.auth;

import org.apache.ibatis.annotations.*;

@Mapper
interface EmailCodeStore {
  record Challenge(byte[] digest, int failures) {}

  @Insert("""
    insert into auth_code_limits as limits (key, window_start, last_request, requests)
    values (#{key}, now(), now(), 1)
    on conflict (key) do update set
      window_start = case when limits.window_start <= now() - make_interval(secs => #{windowSeconds})
        then now() else limits.window_start end,
      last_request = greatest(limits.last_request, now()),
      requests = case when limits.window_start <= now() - make_interval(secs => #{windowSeconds})
        then 1 else limits.requests + 1 end
    where (#{cooldownSeconds} = 0 or limits.last_request <= now() - make_interval(secs => #{cooldownSeconds}))
      and (limits.requests < #{maximum}
        or limits.window_start <= now() - make_interval(secs => #{windowSeconds}))
    """)
  int allow(String key, int windowSeconds, int cooldownSeconds, int maximum);

  @Insert("""
    insert into auth_email_codes (email,purpose,digest,expires_at)
    values (#{email},#{purpose},#{digest},now() + interval '10 minutes')
    on conflict (email,purpose) do update set digest=excluded.digest,expires_at=excluded.expires_at,failures=0
    """)
  void replace(String email, EmailCodes.Purpose purpose, byte[] digest);

  @Select("""
    select digest,failures from auth_email_codes
    where email=#{email} and purpose=#{purpose} and expires_at > now()
    for update
    """)
  Challenge lock(String email, EmailCodes.Purpose purpose);

  @Update("""
    update auth_email_codes set failures=failures+1 where email=#{email} and purpose=#{purpose}
    """)
  void fail(String email, EmailCodes.Purpose purpose);

  @Delete("""
    delete from auth_email_codes where email=#{email} and purpose=#{purpose} and expires_at > clock_timestamp()
    """)
  int consume(String email, EmailCodes.Purpose purpose);

  @Delete("delete from auth_email_codes where expires_at <= now()")
  void clearExpired();

  @Delete("delete from auth_code_limits where last_request <= now() - interval '1 hour'")
  void clearOldLimits();
}
