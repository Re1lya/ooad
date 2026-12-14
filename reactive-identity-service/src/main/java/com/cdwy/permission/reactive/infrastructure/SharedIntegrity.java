package com.cdwy.permission.reactive.infrastructure;

import com.cdwy.permission.reactive.domain.Integrity;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** 兼容 MVC 的长度前缀 HMAC 校验及 v1 AES-GCM 解密。 */
final class SharedIntegrity implements Integrity {
  private final SecretKeySpec aes;
  private final SecretKeySpec hmac;

  SharedIntegrity(String aesKey, String hmacKey) {
    byte[] a = Base64.getDecoder().decode(aesKey);
    byte[] h = Base64.getDecoder().decode(hmacKey);
    if (a.length != 32 || h.length < 32 || Arrays.equals(a, h)) {
      throw new IllegalArgumentException("请配置独立的 AES 和 HMAC 密钥");
    }
    aes = new SecretKeySpec(a, "AES");
    hmac = new SecretKeySpec(h, "HmacSHA256");
  }

  /** 签名不存在、格式有误或内容不符时拒绝该记录。 */
  @Override
  public boolean valid(String signature, Object... fields) {
    if (signature == null || signature.length() != 64) return false;
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(hmac);
      for (Object field : fields) {
        byte[] bytes = field == null ? new byte[0] : field.toString().getBytes(StandardCharsets.UTF_8);
        mac.update(ByteBuffer.allocate(Integer.BYTES).putInt(field == null ? -1 : bytes.length).array());
        mac.update(bytes);
      }
      byte[] expected = HexFormat.of().formatHex(mac.doFinal()).getBytes(StandardCharsets.US_ASCII);
      return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII));
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException(failure);
    }
  }

  /** 认证标签不匹配时不返回明文。 */
  @Override
  public String decrypt(String ciphertext) {
    if (ciphertext == null || !ciphertext.startsWith("v1:")) return null;
    try {
      byte[] bytes = Base64.getDecoder().decode(ciphertext.substring(3));
      if (bytes.length < 28) return null;
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, aes, new GCMParameterSpec(128, bytes, 0, 12));
      return new String(cipher.doFinal(bytes, 12, bytes.length - 12), StandardCharsets.UTF_8);
    } catch (GeneralSecurityException | IllegalArgumentException failure) {
      return null;
    }
  }
}
