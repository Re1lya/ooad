package com.cdwy.permission.infrastructure.integrity;

import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** 每次加密随机生成 96 位 IV；签名用长度前缀区分空值、空串及字段边界。 */
@Component
public class Protection {
  private final SecureRandom random = new SecureRandom();
  private final SecretKeySpec aes;
  private final SecretKeySpec hmac;

  public Protection(Environment env) {
    byte[] a = Base64.getDecoder().decode(env.getRequiredProperty("permission.aes.key"));
    byte[] h = Base64.getDecoder().decode(env.getRequiredProperty("permission.hmac.key"));
    if (a.length != 32 || h.length < 32 || Arrays.equals(a, h))
      throw new IllegalArgumentException("请配置独立的 AES 和 HMAC 密钥");
    aes = new SecretKeySpec(a, "AES");
    hmac = new SecretKeySpec(h, "HmacSHA256");
  }

  public String sign(Object... fields) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(hmac);
      for (Object field : fields) {
        byte[] bytes = field == null ? new byte[0] : field.toString().getBytes(UTF_8);
        mac.update(ByteBuffer.allocate(4).putInt(field == null ? -1 : bytes.length).array());
        mac.update(bytes);
      }
      return HexFormat.of().formatHex(mac.doFinal());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  public String encrypt(String value) {
    if (value == null) return null;
    try {
      byte[] iv = new byte[12];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, aes, new GCMParameterSpec(128, iv));
      byte[] data = cipher.doFinal(value.getBytes(UTF_8));
      return "v1:" + Base64.getEncoder().encodeToString(ByteBuffer.allocate(12 + data.length).put(iv).put(data).array());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  public String decrypt(String value) {
    if (value == null) return null;
    try {
      if (!value.startsWith("v1:")) return null;
      byte[] bytes = Base64.getDecoder().decode(value.substring(3));
      if (bytes.length < 28) return null;
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, aes, new GCMParameterSpec(128, bytes, 0, 12));
      return new String(cipher.doFinal(bytes, 12, bytes.length - 12), UTF_8);
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      return null;
    }
  }
}
