package com.cdwy.permission.infrastructure.integrity;

import jakarta.persistence.*;
import com.cdwy.permission.service.port.error.ConflictException;
import java.security.MessageDigest;
import static java.nio.charset.StandardCharsets.UTF_8;

/** IDENTITY 返回后签名；禁止普通编辑自动覆盖异常。 */
@org.springframework.stereotype.Component
@lombok.RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class SignatureListener {
  private final Protection crypto;

  /** 读取时拒绝无法解密的字段，再对有效的业务值进行常量时间验签。 */
  @PostLoad
  public void verify(SignedRow row) {
    Object[] fields = row.signedFields();
    boolean readable = !java.util.Arrays.asList(fields).contains(EncryptedText.BROKEN);
    row.setTrusted(readable && row.getSignature() != null && MessageDigest.isEqual(
        crypto.sign(fields).getBytes(UTF_8), row.getSignature().getBytes(UTF_8)));
    if (!row.getTrusted()) log.warn("完整性异常：{} #{}", row.getClass().getSimpleName(), row.getId());
  }

  @PostPersist
  @PreUpdate
  public void sign(SignedRow row) {
    if (!row.getTrusted() || java.util.Arrays.asList(row.signedFields()).contains(EncryptedText.BROKEN))
      throw new ConflictException("INTEGRITY_INVALID", "请先核实并恢复异常记录");
    row.setSignature(crypto.sign(row.signedFields()));
  }
}
