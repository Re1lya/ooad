package com.cdwy.permission.vo.identity;

import java.util.List;

/**
 * 当前用户在该应用内可调用的全部后端 API 权限码；字段名沿用老师统一身份接口的契约。
 *
 * @param operationIds 后端权限码（课程系统 AuthorityCodes），去重
 */
public record ApiAuthorityListVO(List<String> operationIds) {}
