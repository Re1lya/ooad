package com.cdwy.permission.reactive.domain;

/** 已定义的身份接口业务错误。 */
public final class IdentityFailure extends RuntimeException {
  private final int status;
  private final String code;

  public IdentityFailure(int status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  public int status() {
    return status;
  }

  public String code() {
    return code;
  }

  /** 凭证失效的统一响应。 */
  public static IdentityFailure unauthorized() {
    return new IdentityFailure(401, "UNAUTHORIZED", "Token 无效或已过期，请重新登录");
  }

  /** 业务接口拒绝访问。 */
  public static IdentityFailure forbidden(String message) {
    return new IdentityFailure(403, "FORBIDDEN", message);
  }
}
