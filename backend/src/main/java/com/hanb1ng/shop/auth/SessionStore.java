package com.hanb1ng.shop.auth;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
interface SessionStore {
  record Device(String id, String device, Instant lastActiveAt, boolean current) {}

  @Insert("""
    insert into auth_sessions (id,user_id,auth_version,device,last_active_at)
    select #{id},id,auth_version,#{device},now() from users
    where id=#{userId} and auth_version=#{version} for update
    """)
  int create(String id, long userId, long version, String device);

  @Update("""
    update auth_sessions s set last_active_at=greatest(s.last_active_at,now())
    from users u where s.id=#{id} and s.user_id=u.id and u.username=#{username}
      and s.auth_version=u.auth_version and s.last_active_at > now() - interval '30 minutes'
    """)
  int touch(String id, String username);

  @Select("""
    select s.id,s.device,s.last_active_at,(s.id=#{currentId}) as "current"
    from auth_sessions s join users u on s.user_id=u.id and s.auth_version=u.auth_version
    where u.username=#{username} and s.last_active_at > now() - interval '30 minutes'
    order by "current" desc, s.last_active_at desc, s.id
    """)
  List<Device> list(String username, String currentId);

  @Delete("""
    delete from auth_sessions s using users u where s.id=#{id} and s.user_id=u.id and u.username=#{username}
    """)
  int revoke(String username, String id);

  @Delete("delete from auth_sessions where user_id=#{userId} and auth_version <= #{version}")
  void revokeAll(long userId, long version);

  @Delete("delete from auth_sessions where last_active_at <= now() - interval '30 minutes'")
  void clearExpired();
}
