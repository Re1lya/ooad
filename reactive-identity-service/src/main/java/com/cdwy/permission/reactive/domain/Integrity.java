package com.cdwy.permission.reactive.domain;

/** 完整性与密文读取能力，领域对象决定何时拒绝记录。 */
public interface Integrity {
  boolean valid(String signature, Object... fields);
  String decrypt(String ciphertext);
}
