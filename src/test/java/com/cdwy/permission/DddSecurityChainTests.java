package com.cdwy.permission;

import com.cdwy.permission.support.RequestTransactionBoundary;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** 过滤链中的认证与授权在 DDD 模式下重跑：令牌校验与授权用例换成领域实现，HTTP 行为不变。 */
@ActiveProfiles("test")
@Transactional
@Import(RequestTransactionBoundary.class)
@SpringBootTest(
    properties = {
      "permission.jwt.secret=" + SecurityChainTests.SIGNING_SECRET,
      "permission.cors.allowed-origins=" + SecurityChainTests.COURSE_ORIGIN,
      "app.backend-strategy=ddd"
    })
class DddSecurityChainTests extends SecurityChainTests {}
