package com.hanb1ng.shop.auth;

import org.apache.ibatis.annotations.*;

@Mapper
interface Accounts {
  record Account(long id, String username, String passwordHash, String role, String email, long authVersion) {}

  @Select("""
    select id,username,password_hash,role,email,auth_version from users where username=lower(#{name})
    """)
  Account find(String name);

  @Select("""
    select id,username,password_hash,role,email,auth_version from users where email=#{email}
    """)
  Account findByEmail(String email);

  @Insert("""
    insert into users(username,password_hash,role,email) values(#{name},#{hash},#{role},#{email})
    on conflict (email) do nothing
    """)
  int create(String name, String hash, String role, String email);

  @Update("""
    update users set password_hash=#{hash}, auth_version=auth_version+1
    where id=#{id} and auth_version=#{version}
    """)
  int changePassword(long id, long version, String hash);
}
