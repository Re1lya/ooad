package com.cdwy.permission.infrastructure.integrity;

/** 可校验的持久化记录。 */
public interface SignedRow {
  Long getId();
  String getSignature();
  void setSignature(String signature);
  boolean getTrusted();
  void setTrusted(boolean trusted);
  Object[] signedFields();
}
