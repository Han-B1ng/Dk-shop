package com.hanb1ng.shop.auth;

import org.apache.ibatis.annotations.*;

@Mapper
interface Accounts {
  record Account(String username, String passwordHash, String role) {}

  @Select("select username,password_hash,role from users where username=lower(#{name})")
  Account find(String name);

  @Insert("insert into users(username,password_hash,role) values(#{name},#{hash},#{role})")
  void create(String name, String hash, String role);
}
