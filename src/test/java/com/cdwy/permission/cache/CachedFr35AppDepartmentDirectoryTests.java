package com.cdwy.permission.cache;

import com.cdwy.permission.fr.Fr35AppDepartmentDirectoryTests;
import com.cdwy.permission.support.ReadCacheEnabled;

/** FR-35 部门目录查询：按线上配置打开 MongoDB 操作日志与 Redis 读缓存，结构化路线重跑同一组测试。 */
@ReadCacheEnabled
public class CachedFr35AppDepartmentDirectoryTests extends Fr35AppDepartmentDirectoryTests {}
