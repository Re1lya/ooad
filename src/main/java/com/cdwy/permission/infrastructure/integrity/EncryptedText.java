package com.cdwy.permission.infrastructure.integrity;

import jakarta.persistence.*;

/** 密文损坏时保留异常标记，使单条异常不影响其他账号查询。 */
@Converter
@lombok.RequiredArgsConstructor
public class EncryptedText implements AttributeConverter<String, String> {
  public static final String BROKEN = "\u0000invalid-cipher";
  private final Protection crypto;
  public String convertToDatabaseColumn(String text) {
    return crypto.encrypt(text);
  }
  public String convertToEntityAttribute(String text) {
    String value = crypto.decrypt(text);
    return text != null && value == null ? BROKEN : value;
  }
}
