package com.cdwy.permission.cache;

import com.cdwy.permission.ddd.DddFr30HierarchyAuditTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-30 继承变更审计：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，DDD 路线重跑同一组测试。 */
@ReadCacheEnabled
public class DddCachedFr30HierarchyAuditTests extends DddFr30HierarchyAuditTests {}
