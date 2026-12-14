package com.cdwy.permission.reactive.domain;

import com.cdwy.permission.reactive.domain.IdentityRepository.AccountRow;
import java.time.Clock;
import reactor.core.publisher.Mono;

/** 账号聚合按请求读取人员信息，自行校验完整性、到期与凭证版本。 */
public final class RichAccount {
  private final IdentityRepository repository;
  private final Integrity integrity;
  private final Clock clock;

  public RichAccount(IdentityRepository repository, Integrity integrity, Clock clock) {
    this.repository = repository;
    this.integrity = integrity;
    this.clock = clock;
  }

  /** 令牌通过签名验证后，读取当前账号并验证会话是否仍生效。 */
  public Mono<Principal> authenticate(long id, long version) {
    return repository.account(id)
        .filter(row -> row.enabled() && row.credentialVersion() == version)
        .filter(row -> row.expiresAt() == null || row.expiresAt().isAfter(clock.instant()))
        .flatMap(this::trustedPrincipal)
        .switchIfEmpty(Mono.error(IdentityFailure::unauthorized));
  }

  /** 与主工程的签名字段顺序和解密后的姓名保持一致。 */
  private Mono<Principal> trustedPrincipal(AccountRow row) {
    String name = integrity.decrypt(row.encryptedName());
    String phone = row.phone() == null ? null : integrity.decrypt(row.phone());
    if (name == null || (row.phone() != null && phone == null) || !integrity.valid(row.signature(), "sys_user", row.id(), row.username(),
        row.passwordHash(), name, phone, row.enabled(), row.administrator(),
        row.credentialVersion(), row.personType(), row.expiresAt(), row.departmentId(),
        row.companyName(), row.jobTitle(), row.sourceDepartment())) return Mono.empty();
    return Mono.just(new Principal(row.id(), row.username(), name));
  }

  /** 验证完成的请求身份，不保留凭证或密文。 */
  public record Principal(long id, String username, String name) {}
}
